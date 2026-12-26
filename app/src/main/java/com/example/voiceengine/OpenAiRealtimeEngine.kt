package com.example.voiceengine

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.voiceprofiles.VoiceProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Native WebSocket implementation of the OpenAI Realtime API (24kHz full-duplex PCM16).
 * Handles both GA (`gpt-realtime`, `gpt-realtime-2`) and legacy preview (`gpt-4o-realtime-preview`)
 * session update schemas seamlessly with server_vad barge-in and exponential-backoff reconnect.
 */
class OpenAiRealtimeEngine(
    private val context: Context
) : VoiceEngine {

    override val provider: VoiceProvider = VoiceProvider.OPENAI_REALTIME

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var webSocket: WebSocket? = null
    private var audioPipeline: AudioPipeline? = null
    private var activeConfig: VoiceEngineConfig? = null
    private var callbacks: VoiceEngineCallbacks? = null
    private var reconnectJob: Job? = null

    private val isStopped = AtomicBoolean(true)
    private val isSessionReady = AtomicBoolean(false)
    private val isAssistantSpeaking = AtomicBoolean(false)
    private val isMuted = AtomicBoolean(false)
    private val reconnectAttempts = AtomicInteger(0)

    override fun start(config: VoiceEngineConfig, callbacks: VoiceEngineCallbacks) {
        stop()
        this.activeConfig = config
        this.callbacks = callbacks
        this.isStopped.set(false)
        this.isSessionReady.set(false)
        this.isAssistantSpeaking.set(false)
        this.reconnectAttempts.set(0)

        callbacks.onStateChanged(VoiceCallState.Connecting)
        connectWebSocket(config)
    }

    private fun connectWebSocket(config: VoiceEngineConfig) {
        if (isStopped.get()) return
        val encodedModel = URLEncoder.encode(config.model.trim(), "UTF-8")
        val url = "wss://api.openai.com/v1/realtime?model=$encodedModel"
        val isLegacyPreview = config.model.contains("preview", ignoreCase = true)

        val requestBuilder = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${config.apiKey.trim()}")
        if (isLegacyPreview) {
            requestBuilder.addHeader("OpenAI-Beta", "realtime=v1")
        }

        webSocket = client.newWebSocket(requestBuilder.build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (isStopped.get()) {
                    webSocket.close(1000, "Stopped")
                    return
                }
                reconnectAttempts.set(0)
                sendSessionUpdate(webSocket, config, isLegacyPreview)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerEvent(webSocket, text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (isStopped.get()) return
                Log.w(TAG, "OpenAI WS closed code=$code reason=$reason")
                scheduleReconnect(reason.ifBlank { "Connection closed" })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (isStopped.get()) return
                val httpCode = response?.code
                Log.e(TAG, "OpenAI WS failure http=$httpCode msg=${t.message}", t)
                if (httpCode == 401 || httpCode == 403 || httpCode == 404) {
                    val msg = when (httpCode) {
                        401, 403 -> "Your OpenAI API key was rejected or lacks Realtime access."
                        else -> "Realtime model '${config.model}' is unavailable for this key."
                    }
                    stopInternal(emitIdle = false)
                    callbacks?.onStateChanged(VoiceCallState.Error(msg, isAuthError = true))
                } else {
                    scheduleReconnect(t.localizedMessage ?: "Network interrupted")
                }
            }
        })
    }

    private fun sendSessionUpdate(ws: WebSocket, config: VoiceEngineConfig, isLegacyPreview: Boolean) {
        val turnDetection = JSONObject().apply {
            put("type", "server_vad")
            put("threshold", config.vadSensitivity.openAiThreshold)
            put("prefix_padding_ms", 280)
            put("silence_duration_ms", config.vadSensitivity.silenceDurationMs)
            put("interrupt_response", config.bargeInEnabled)
            put("create_response", true)
        }

        val sessionObj = JSONObject().apply {
            if (!isLegacyPreview) {
                put("type", "realtime")
            }
            put("modalities", JSONArray().put("audio").put("text"))
            put("instructions", config.systemInstruction)
            put("voice", config.voice.openAiVoiceId)
            put("input_audio_format", "pcm16")
            put("output_audio_format", "pcm16")
            put("input_audio_transcription", JSONObject().put("model", "whisper-1"))
            put("turn_detection", turnDetection)
            put("temperature", 0.75)
        }

        val event = JSONObject().apply {
            put("type", "session.update")
            put("session", sessionObj)
        }
        ws.send(event.toString())
    }

    private fun handleServerEvent(ws: WebSocket, rawJson: String) {
        if (isStopped.get()) return
        val event = try {
            JSONObject(rawJson)
        } catch (e: Exception) {
            Log.w(TAG, "Malformed OpenAI event", e)
            return
        }

        when (event.optString("type")) {
            "session.created", "session.updated" -> {
                if (isSessionReady.compareAndSet(false, true)) {
                    startAudioPipelineIfNeeded()
                    callbacks?.onStateChanged(VoiceCallState.Listening)
                }
            }

            "input_audio_buffer.speech_started" -> {
                val cfg = activeConfig
                if (cfg?.bargeInEnabled == true && isAssistantSpeaking.get()) {
                    isAssistantSpeaking.set(false)
                    audioPipeline?.flushPlayback()
                    ws.send(JSONObject().put("type", "response.cancel").toString())
                    callbacks?.onBargeIn()
                }
                callbacks?.onStateChanged(VoiceCallState.Listening)
            }

            "input_audio_buffer.speech_stopped" -> {
                if (!isAssistantSpeaking.get()) {
                    callbacks?.onStateChanged(VoiceCallState.Thinking)
                }
            }

            "conversation.item.input_audio_transcription.completed" -> {
                val text = event.optString("transcript").trim()
                if (text.isNotEmpty()) {
                    callbacks?.onUserTranscript(text, append = false, isFinal = true)
                }
            }

            "response.audio.delta", "response.output_audio.delta" -> {
                val delta = event.optString("delta")
                if (delta.isNotEmpty()) {
                    val pcmBytes = Base64.decode(delta, Base64.DEFAULT)
                    if (isAssistantSpeaking.compareAndSet(false, true)) {
                        callbacks?.onStateChanged(VoiceCallState.Speaking)
                    }
                    audioPipeline?.enqueuePlayback(pcmBytes)
                }
            }

            "response.audio_transcript.delta", "response.output_audio_transcript.delta" -> {
                val delta = event.optString("delta")
                if (delta.isNotEmpty()) {
                    callbacks?.onAssistantTranscript(delta, append = true, isFinal = false)
                }
            }

            "response.audio_transcript.done", "response.output_audio_transcript.done" -> {
                callbacks?.onAssistantTranscript("", append = false, isFinal = true)
            }

            "response.done" -> {
                isAssistantSpeaking.set(false)
                callbacks?.onStateChanged(VoiceCallState.Listening)
            }

            "error" -> {
                val errObj = event.optJSONObject("error")
                val code = errObj?.optString("code").orEmpty()
                val msg = errObj?.optString("message").orEmpty()
                    .ifBlank { "OpenAI Realtime API returned an error." }
                Log.e(TAG, "OpenAI Realtime error code=$code msg=$msg")
                // Ignore harmless cancellation race when user interrupts right as turn ends
                if (code == "response_cancel_not_active") return
                if (code == "invalid_api_key" || code == "insufficient_quota") {
                    stopInternal(emitIdle = false)
                    callbacks?.onStateChanged(VoiceCallState.Error(msg, isAuthError = true))
                } else {
                    callbacks?.onStateChanged(VoiceCallState.Error(msg))
                }
            }
        }
    }

    private fun startAudioPipelineIfNeeded() {
        if (audioPipeline != null) return
        val pipeline = AudioPipeline(
            context = context,
            inputSampleRate = 24000,
            outputSampleRate = 24000,
            onMicChunk = { pcmBytes, rms ->
                callbacks?.onInputAmplitude(rms)
                if (pcmBytes.isNotEmpty() && isSessionReady.get() && !isStopped.get()) {
                    val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
                    val msg = JSONObject().apply {
                        put("type", "input_audio_buffer.append")
                        put("audio", b64)
                    }
                    webSocket?.send(msg.toString())
                }
            },
            onOutputAmplitude = { rms ->
                callbacks?.onOutputAmplitude(rms)
            }
        )
        pipeline.setMuted(isMuted.get())
        if (!pipeline.start()) {
            stopInternal(emitIdle = false)
            callbacks?.onStateChanged(
                VoiceCallState.Error("Could not start microphone audio stream. Check mic permissions.")
            )
            return
        }
        audioPipeline = pipeline
    }

    private fun scheduleReconnect(reason: String) {
        val cfg = activeConfig ?: return
        if (!cfg.autoReconnect || isStopped.get()) {
            stopInternal(emitIdle = false)
            callbacks?.onStateChanged(VoiceCallState.Error(reason))
            return
        }
        val attempt = reconnectAttempts.incrementAndGet()
        if (attempt > MAX_RECONNECT_ATTEMPTS) {
            stopInternal(emitIdle = false)
            callbacks?.onStateChanged(
                VoiceCallState.Error("Connection lost after $MAX_RECONNECT_ATTEMPTS attempts. Tap Start to retry.")
            )
            return
        }
        isSessionReady.set(false)
        isAssistantSpeaking.set(false)
        audioPipeline?.flushPlayback()
        callbacks?.onStateChanged(
            VoiceCallState.Reconnecting(
                attempt = attempt,
                maxAttempts = MAX_RECONNECT_ATTEMPTS,
                message = "Reconnecting ($attempt/$MAX_RECONNECT_ATTEMPTS)…"
            )
        )
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(1200L * (1 shl (attempt - 1)))
            if (!isStopped.get()) {
                connectWebSocket(cfg)
            }
        }
    }

    override fun setMuted(muted: Boolean) {
        isMuted.set(muted)
        audioPipeline?.setMuted(muted)
    }

    override fun stop() {
        stopInternal(emitIdle = true)
    }

    private fun stopInternal(emitIdle: Boolean) {
        if (isStopped.getAndSet(true)) return
        reconnectJob?.cancel()
        reconnectJob = null
        isSessionReady.set(false)
        isAssistantSpeaking.set(false)
        try {
            webSocket?.close(1000, "User ended session")
        } catch (_: Exception) {}
        webSocket = null
        audioPipeline?.release()
        audioPipeline = null
        callbacks?.onInputAmplitude(0f)
        callbacks?.onOutputAmplitude(0f)
        if (emitIdle) {
            callbacks?.onStateChanged(VoiceCallState.Idle)
        }
    }

    fun release() {
        stop()
        scope.cancel()
    }

    companion object {
        private const val TAG = "OpenAiRealtimeEngine"
        private const val MAX_RECONNECT_ATTEMPTS = 3
    }
}
