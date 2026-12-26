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
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Native WebSocket implementation of the Gemini Live API (BidiGenerateContent).
 * - Streams 16kHz PCM16 up and plays 24kHz PCM16 down in real time
 * - Enables input & output live audio transcriptions
 * - Supports server + client-side VAD barge-in interruption
 * - Automatic exponential-backoff reconnect for transient drops
 */
class GeminiLiveEngine(
    private val context: Context
) : VoiceEngine {

    override val provider: VoiceProvider = VoiceProvider.GEMINI_LIVE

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
    private val isSetupComplete = AtomicBoolean(false)
    private val isAssistantSpeaking = AtomicBoolean(false)
    private val isMuted = AtomicBoolean(false)
    private val bargeInFrameCounter = AtomicInteger(0)
    private val reconnectAttempts = AtomicInteger(0)

    override fun start(config: VoiceEngineConfig, callbacks: VoiceEngineCallbacks) {
        stop()
        this.activeConfig = config
        this.callbacks = callbacks
        this.isStopped.set(false)
        this.reconnectAttempts.set(0)
        this.isSetupComplete.set(false)
        this.isAssistantSpeaking.set(false)
        this.bargeInFrameCounter.set(0)

        callbacks.onStateChanged(VoiceCallState.Connecting)
        connectWebSocket(config)
    }

    private fun connectWebSocket(config: VoiceEngineConfig) {
        if (isStopped.get()) return
        val encodedKey = URLEncoder.encode(config.apiKey.trim(), "UTF-8")
        val url = "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$encodedKey"

        val request = Request.Builder().url(url).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {

            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (isStopped.get()) {
                    webSocket.close(1000, "Session stopped")
                    return
                }
                reconnectAttempts.set(0)
                sendSetupPayload(webSocket, config)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleServerMessage(bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (isStopped.get()) return
                Log.w(TAG, "Gemini WS closed code=$code reason=$reason")
                val isAuthOrConfigError = code == 1007 || code == 1008 ||
                    reason.contains("key", ignoreCase = true) ||
                    reason.contains("permission", ignoreCase = true) ||
                    reason.contains("model", ignoreCase = true)
                if (isAuthOrConfigError) {
                    val friendly = reason.ifBlank { "Invalid API key, model, or voice configuration." }
                    stopInternal(emitIdle = false)
                    callbacks?.onStateChanged(VoiceCallState.Error(friendly, isAuthError = true))
                } else {
                    scheduleReconnect(reason.ifBlank { "Connection interrupted" })
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (isStopped.get()) return
                val httpCode = response?.code
                Log.e(TAG, "Gemini WS failure http=$httpCode msg=${t.message}", t)
                if (httpCode == 400 || httpCode == 401 || httpCode == 403 || httpCode == 404) {
                    val message = when (httpCode) {
                        401, 403 -> "Your Gemini API key was rejected. Check your key in Settings."
                        404 -> "Selected model '${config.model}' was not found. Switch models in Settings."
                        else -> "Gemini rejected the live session request (HTTP $httpCode)."
                    }
                    stopInternal(emitIdle = false)
                    callbacks?.onStateChanged(VoiceCallState.Error(message, isAuthError = true))
                } else {
                    scheduleReconnect(t.localizedMessage ?: "Network interrupted")
                }
            }
        })
    }

    private fun sendSetupPayload(ws: WebSocket, config: VoiceEngineConfig) {
        val modelPath = if (config.model.startsWith("models/")) {
            config.model
        } else {
            "models/${config.model}"
        }

        val setupJson = JSONObject().apply {
            put("setup", JSONObject().apply {
                put("model", modelPath)
                put("generationConfig", JSONObject().apply {
                    put("responseModalities", JSONArray().put("AUDIO"))
                    put("temperature", 0.75)
                    put("speechConfig", JSONObject().apply {
                        put("voiceConfig", JSONObject().apply {
                            put("prebuiltVoiceConfig", JSONObject().apply {
                                put("voiceName", config.voice.geminiVoiceId)
                            })
                        })
                    })
                })
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(
                        JSONObject().put("text", config.systemInstruction)
                    ))
                })
                put("inputAudioTranscription", JSONObject())
                put("outputAudioTranscription", JSONObject())
            })
        }
        ws.send(setupJson.toString())
    }

    private fun handleServerMessage(rawJson: String) {
        if (isStopped.get()) return
        val root = try {
            JSONObject(rawJson)
        } catch (e: Exception) {
            Log.w(TAG, "Malformed Gemini WS payload", e)
            return
        }

        if (root.has("error")) {
            val errObj = root.optJSONObject("error")
            val msg = errObj?.optString("message").orEmpty()
                .ifBlank { "Gemini Live API returned an error." }
            val code = errObj?.optInt("code", 0) ?: 0
            val isAuth = code == 401 || code == 403 || code == 400
            stopInternal(emitIdle = false)
            callbacks?.onStateChanged(VoiceCallState.Error(msg, isAuthError = isAuth))
            return
        }

        if (root.has("setupComplete")) {
            if (isSetupComplete.compareAndSet(false, true)) {
                startAudioPipelineIfNeeded()
                callbacks?.onStateChanged(VoiceCallState.Listening)
            }
            return
        }

        if (root.has("goAway")) {
            scheduleReconnect("Refreshing live session")
            return
        }

        val serverContent = root.optJSONObject("serverContent") ?: return

        if (serverContent.optBoolean("interrupted", false)) {
            isAssistantSpeaking.set(false)
            bargeInFrameCounter.set(0)
            audioPipeline?.flushPlayback()
            callbacks?.onBargeIn()
            callbacks?.onStateChanged(VoiceCallState.Listening)
            return
        }

        serverContent.optJSONObject("inputTranscription")
            ?.optString("text")
            ?.takeIf { it.isNotEmpty() }
            ?.let { text ->
                callbacks?.onUserTranscript(text, append = true, isFinal = false)
            }

        serverContent.optJSONObject("outputTranscription")
            ?.optString("text")
            ?.takeIf { it.isNotEmpty() }
            ?.let { text ->
                callbacks?.onAssistantTranscript(text, append = true, isFinal = false)
            }

        val modelTurn = serverContent.optJSONObject("modelTurn")
        val parts = modelTurn?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inlineData = part.optJSONObject("inlineData")
                if (inlineData != null) {
                    val mime = inlineData.optString("mimeType")
                    val b64 = inlineData.optString("data")
                    if (mime.startsWith("audio/pcm") && b64.isNotEmpty()) {
                        val pcmBytes = Base64.decode(b64, Base64.DEFAULT)
                        if (isAssistantSpeaking.compareAndSet(false, true)) {
                            callbacks?.onStateChanged(VoiceCallState.Speaking)
                        }
                        audioPipeline?.enqueuePlayback(pcmBytes)
                    }
                }
            }
        }

        if (serverContent.optBoolean("turnComplete", false)) {
            callbacks?.onUserTranscript("", append = false, isFinal = true)
            callbacks?.onAssistantTranscript("", append = false, isFinal = true)
            isAssistantSpeaking.set(false)
            bargeInFrameCounter.set(0)
            callbacks?.onStateChanged(VoiceCallState.Listening)
        }
    }

    private fun startAudioPipelineIfNeeded() {
        if (audioPipeline != null) return
        val cfg = activeConfig ?: return
        val pipeline = AudioPipeline(
            context = context,
            inputSampleRate = 16000,
            outputSampleRate = 24000,
            onMicChunk = { pcmBytes, rms ->
                callbacks?.onInputAmplitude(rms)
                if (pcmBytes.isEmpty()) {
                    bargeInFrameCounter.set(0)
                    return@AudioPipeline
                }

                // Client-side zero-latency VAD barge-in detection
                if (cfg.bargeInEnabled && isAssistantSpeaking.get() && !isMuted.get()) {
                    if (rms >= cfg.vadSensitivity.rmsThreshold) {
                        if (bargeInFrameCounter.incrementAndGet() >= cfg.vadSensitivity.bargeInFrames) {
                            bargeInFrameCounter.set(0)
                            isAssistantSpeaking.set(false)
                            audioPipeline?.flushPlayback()
                            callbacks?.onBargeIn()
                            callbacks?.onStateChanged(VoiceCallState.Listening)
                        }
                    } else {
                        bargeInFrameCounter.set(0)
                    }
                } else {
                    bargeInFrameCounter.set(0)
                }

                if (isSetupComplete.get() && !isStopped.get()) {
                    sendPcmChunk(pcmBytes)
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

    private fun sendPcmChunk(pcm16Bytes: ByteArray) {
        val ws = webSocket ?: return
        val b64 = Base64.encodeToString(pcm16Bytes, Base64.NO_WRAP)
        val msg = JSONObject().apply {
            put("realtimeInput", JSONObject().apply {
                put("mediaChunks", JSONArray().put(
                    JSONObject().apply {
                        put("mimeType", "audio/pcm;rate=16000")
                        put("data", b64)
                    }
                ))
            })
        }
        ws.send(msg.toString())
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
        isSetupComplete.set(false)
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
        isSetupComplete.set(false)
        isAssistantSpeaking.set(false)
        bargeInFrameCounter.set(0)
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
        private const val TAG = "GeminiLiveEngine"
        private const val MAX_RECONNECT_ATTEMPTS = 3
    }
}
