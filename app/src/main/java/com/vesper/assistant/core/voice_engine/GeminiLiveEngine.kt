package com.vesper.assistant.core.voice_engine

import android.content.Context
import android.util.Base64
import android.util.Log
import com.vesper.assistant.core.config.ApiMode
import com.vesper.assistant.core.config.VoiceProvider
import com.vesper.assistant.core.phone_control.ToolCallRequest
import com.vesper.assistant.core.phone_control.VesperToolRegistry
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
 * Gemini Live API bidirectional WebSocket engine with automated VAD,
 * instant barge-in interruption, background automation pause/resume, and automatic reconnect.
 */
class GeminiLiveEngine(
    private val context: Context
) : VoiceEngine {

    override val provider: VoiceProvider = VoiceProvider.GOOGLE_GEMINI

    private val client = com.vesper.assistant.core.config.VesperHttpClient.shared.newBuilder()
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
    private val isAutomationPaused = AtomicBoolean(false)
    private val isPhoneCallPaused = AtomicBoolean(false)
    private val isMediaEchoGuard = AtomicBoolean(false)
    @Volatile private var outputVolume: Float = 1.0f
    @Volatile private var speechSpeed: Float = 1.0f
    private val bargeInFrames = AtomicInteger(0)
    private val reconnectAttempts = AtomicInteger(0)
    private val repliedToolCallIds = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    override fun start(config: VoiceEngineConfig, callbacks: VoiceEngineCallbacks) {
        stop()
        this.activeConfig = config
        this.callbacks = callbacks
        this.isStopped.set(false)
        this.isSetupComplete.set(false)
        this.isAssistantSpeaking.set(false)
        this.isAutomationPaused.set(false)
        this.bargeInFrames.set(0)
        this.reconnectAttempts.set(0)
        this.outputVolume = config.outputVolume.coerceIn(0f, 1f)
        this.speechSpeed = config.speechSpeed.coerceIn(0.75f, 1.50f)

        callbacks.onStateChanged(VoiceCallState.Connecting)
        connectWebSocket(config)
    }

    private fun buildWebSocketUrl(config: VoiceEngineConfig): String {
        val encodedKey = URLEncoder.encode(config.apiKey.trim(), "UTF-8")
        if (config.apiMode == ApiMode.CUSTOM && config.customBaseUrl.isNotBlank()) {
            val wsBase = config.customBaseUrl
                .trim()
                .trimEnd('/')
                .replaceFirst(Regex("^https://"), "wss://")
                .replaceFirst(Regex("^http://"), "ws://")
            return "$wsBase/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$encodedKey"
        }
        return "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$encodedKey"
    }

    private fun connectWebSocket(config: VoiceEngineConfig) {
        if (isStopped.get()) return
        val request = Request.Builder().url(buildWebSocketUrl(config)).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {

            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (isStopped.get()) {
                    webSocket.close(1000, "Stopped")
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
                val setupFailed = !isSetupComplete.get()
                val fatalCloseCode = code == 1002 || code == 1003 || code == 1007 || code == 1008
                val isConfigReason = reason.contains("key", ignoreCase = true) ||
                    reason.contains("permission", ignoreCase = true) ||
                    reason.contains("model", ignoreCase = true) ||
                    reason.contains("not found", ignoreCase = true) ||
                    reason.contains("unsupported", ignoreCase = true) ||
                    reason.contains("invalid", ignoreCase = true) ||
                    reason.contains("quota", ignoreCase = true) ||
                    reason.contains("policy", ignoreCase = true)
                when {
                    fatalCloseCode || isConfigReason -> {
                        stopInternal(emitIdle = false)
                        val msg = when {
                            code == 1008 || reason.contains("key", ignoreCase = true) ||
                                reason.contains("permission", ignoreCase = true) ->
                                "Your API key was rejected or lacks Live Voice access. Update it in AI Provider."
                            code == 1007 || reason.contains("model", ignoreCase = true) ||
                                reason.contains("not found", ignoreCase = true) ->
                                "Selected voice model isn't supported for live calls. Choose a Live model in AI Provider."
                            code == 1002 || code == 1003 ->
                                "This endpoint doesn't support live voice streaming. Switch to Direct API in AI Provider."
                            else -> "Voice session couldn't start. Check your AI Provider settings."
                        }
                        callbacks?.onStateChanged(VoiceCallState.Error(msg, isAuthError = true))
                    }
                    setupFailed && config.apiMode == ApiMode.CUSTOM -> {
                        stopInternal(emitIdle = false)
                        callbacks?.onStateChanged(
                            VoiceCallState.Error(
                                "This Custom API doesn't appear to support live WebSocket voice. Switch to Direct API in AI Provider.",
                                isAuthError = true
                            )
                        )
                    }
                    setupFailed && reconnectAttempts.get() >= 1 -> {
                        stopInternal(emitIdle = false)
                        callbacks?.onStateChanged(
                            VoiceCallState.Error(
                                "Couldn't establish a live voice session. Check your API key or model in AI Provider.",
                                isAuthError = true
                            )
                        )
                    }
                    else -> scheduleReconnect()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (isStopped.get()) return
                val code = response?.code
                Log.e(TAG, "Gemini WS failure code=$code msg=${t.message}", t)
                when (code) {
                    400, 401, 403, 404, 405, 426, 501 -> {
                        val message = when (code) {
                            401, 403 -> "Your API key was rejected. Update it in AI Provider."
                            404 -> "Live voice model '${config.model}' wasn't found. Pick a Live model in AI Provider."
                            405, 426, 501 -> "This endpoint doesn't support live voice streaming. Switch to Direct API in AI Provider."
                            else -> "Voice setup wasn't accepted. Check your AI Provider settings."
                        }
                        stopInternal(emitIdle = false)
                        callbacks?.onStateChanged(VoiceCallState.Error(message, isAuthError = true))
                    }
                    else -> {
                        if (config.apiMode == ApiMode.CUSTOM && !isSetupComplete.get()) {
                            stopInternal(emitIdle = false)
                            callbacks?.onStateChanged(
                                VoiceCallState.Error(
                                    "This Custom API doesn't support live WebSocket voice. Switch to Direct API in AI Provider.",
                                    isAuthError = true
                                )
                            )
                        } else {
                            scheduleReconnect()
                        }
                    }
                }
            }
        })
    }

    private fun sendSetupPayload(ws: WebSocket, config: VoiceEngineConfig) {
        val modelPath = if (config.model.startsWith("models/")) config.model else "models/${config.model}"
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
                    put("parts", JSONArray().put(JSONObject().put("text", config.systemInstruction)))
                })
                put("inputAudioTranscription", JSONObject())
                put("outputAudioTranscription", JSONObject())
                put("realtimeInputConfig", JSONObject().apply {
                    put("automaticActivityDetection", JSONObject().apply {
                        put("disabled", false)
                        put("silenceDurationMs", VAD_SILENCE_DURATION_MS)
                        put("prefixPaddingMs", 280)
                    })
                })
                put("tools", VesperToolRegistry.toGeminiToolsArray())
            })
        }
        ws.send(setupJson.toString())
    }

    private fun handleServerMessage(rawJson: String) {
        if (isStopped.get()) return
        val root = try { JSONObject(rawJson) } catch (_: Exception) { return }

        if (root.has("error")) {
            val err = root.optJSONObject("error")
            val code = err?.optInt("code", 0) ?: 0
            val msg = err?.optString("message").orEmpty().ifBlank { "Voice API error." }
            if (code == 429 || code == 503) {
                scheduleReconnect()
            } else {
                stopInternal(emitIdle = false)
                callbacks?.onStateChanged(VoiceCallState.Error(msg, isAuthError = code in listOf(400, 401, 403)))
            }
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
            scheduleReconnect()
            return
        }

        // Native Gemini Live toolCall handling (keep WebSocket alive during execution)
        root.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            handleGeminiToolCalls(calls)
            return
        }

        val serverContent = root.optJSONObject("serverContent") ?: return

        if (serverContent.optBoolean("interrupted", false)) {
            isAssistantSpeaking.set(false)
            bargeInFrames.set(0)
            audioPipeline?.flushPlayback()
            callbacks?.onBargeIn()
            callbacks?.onStateChanged(VoiceCallState.Listening)
            return
        }

        serverContent.optJSONObject("inputTranscription")
            ?.optString("text")
            ?.takeIf { it.isNotEmpty() }
            ?.let { callbacks?.onUserTranscript(it, append = true, isFinal = false) }

        serverContent.optJSONObject("outputTranscription")
            ?.optString("text")
            ?.takeIf { it.isNotEmpty() }
            ?.let { callbacks?.onAssistantTranscript(it, append = true, isFinal = false) }

        val parts = serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val inlineData = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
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

        if (serverContent.optBoolean("turnComplete", false)) {
            callbacks?.onUserTranscript("", append = false, isFinal = true)
            callbacks?.onAssistantTranscript("", append = false, isFinal = true)
            isAssistantSpeaking.set(false)
            bargeInFrames.set(0)
            callbacks?.onStateChanged(VoiceCallState.Listening)
        }
    }

    private fun handleGeminiToolCalls(calls: JSONArray) {
        val cb = callbacks ?: return
        for (i in 0 until calls.length()) {
            val fn = calls.optJSONObject(i) ?: continue
            val callId = fn.optString("id").ifBlank { "gemini_call_$i" }
            val name = fn.optString("name").trim()
            val argsJson = fn.optJSONObject("args")?.toString() ?: "{}"
            if (name.isEmpty()) continue
            val request = ToolCallRequest(callId = callId, name = name, argumentsJson = argsJson)
            if (name == "automate_app_task") {
                // Strictly send ONE toolResponse for this toolCall.id to prevent Gemini Live 1007 errors.
                val ackJson = buildInProgressToolPayloadJson()
                sendToolResponseOnce(callId = callId, name = name, resultText = ackJson)
                // When async automation finishes, inject a BRAND-NEW clientContent turn (never reusing callId).
                cb.onToolCall(request) { finalRes ->
                    val statusJson = com.vesper.assistant.core.phone_control.PhoneControlOrchestrator
                        .buildVerifiedToolPayloadJson(
                            status = if (finalRes.success) "completed" else "failed",
                            verified = finalRes.success,
                            summary = finalRes.resultText,
                            reason = if (!finalRes.success) finalRes.resultText else ""
                        )
                    injectSystemTaskResult(statusJson)
                }
            } else {
                cb.onToolCall(request) { res ->
                    val statusJson = com.vesper.assistant.core.phone_control.PhoneControlOrchestrator
                        .buildVerifiedToolPayloadJson(
                            status = if (res.success) "completed" else "failed",
                            verified = res.success,
                            summary = res.resultText,
                            reason = if (!res.success) res.resultText else ""
                        )
                    sendToolResponseOnce(res.callId, res.name, statusJson)
                }
            }
        }
    }

    private fun sendToolResponseOnce(callId: String, name: String, resultText: String) {
        // Mathematical guarantee: NEVER send two toolResponse frames for the same toolCall.id
        if (repliedToolCallIds.putIfAbsent(callId, true) != null) return
        val ws = webSocket ?: return
        val responsePayload = buildToolResponseJson(callId, name, resultText)
        try {
            ws.send(responsePayload.toString())
        } catch (_: Exception) {
        }
    }

    private fun injectSystemTaskResult(verifiedJson: String) {
        if (isStopped.get() || !isSetupComplete.get()) return
        val ws = webSocket ?: return
        val payload = buildSystemTaskResultJson(verifiedJson)
        try {
            ws.send(payload.toString())
        } catch (_: Exception) {
        }
    }

    private fun startAudioPipelineIfNeeded() {
        if (audioPipeline != null) return
        val pipeline = AudioPipeline(
            context = context,
            inputSampleRate = 16000,
            outputSampleRate = 24000,
            onMicChunk = { pcmBytes, rms ->
                if (isAutomationPaused.get()) {
                    bargeInFrames.set(0)
                    callbacks?.onInputAmplitude(0f)
                    return@AudioPipeline
                }

                callbacks?.onInputAmplitude(rms)
                if (pcmBytes.isEmpty()) {
                    bargeInFrames.set(0)
                    return@AudioPipeline
                }

                // Always-on automated VAD barge-in calibration
                if (isAssistantSpeaking.get() && !isMuted.get()) {
                    if (rms >= BARGE_IN_RMS_THRESHOLD) {
                        if (bargeInFrames.incrementAndGet() >= BARGE_IN_FRAMES_REQUIRED) {
                            bargeInFrames.set(0)
                            isAssistantSpeaking.set(false)
                            audioPipeline?.flushPlayback()
                            callbacks?.onBargeIn()
                            callbacks?.onStateChanged(VoiceCallState.Listening)
                        }
                    } else {
                        bargeInFrames.set(0)
                    }
                } else {
                    bargeInFrames.set(0)
                }

                if (isSetupComplete.get() && !isStopped.get()) {
                    sendPcmChunk(pcmBytes)
                }
            },
            onOutputAmplitude = { rms -> callbacks?.onOutputAmplitude(rms) }
        )
        pipeline.setMuted(isMuted.get())
        pipeline.setCallPaused(isPhoneCallPaused.get())
        pipeline.setMediaEchoGuard(isMediaEchoGuard.get())
        pipeline.setOutputVolume(outputVolume)
        pipeline.setSpeechSpeed(speechSpeed)
        if (!pipeline.start()) {
            stopInternal(emitIdle = false)
            callbacks?.onStateChanged(VoiceCallState.Error("Microphone unavailable. Check permission."))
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
                    JSONObject()
                        .put("mimeType", "audio/pcm;rate=16000")
                        .put("data", b64)
                ))
            })
        }
        ws.send(msg.toString())
    }

    override fun setAutomationPaused(paused: Boolean) {
        isAutomationPaused.set(paused)
        bargeInFrames.set(0)
        if (paused) {
            isAssistantSpeaking.set(false)
            audioPipeline?.flushPlayback()
            callbacks?.onInputAmplitude(0f)
        } else if (!isStopped.get() && isSetupComplete.get() && !isAssistantSpeaking.get() && !isPhoneCallPaused.get()) {
            callbacks?.onStateChanged(VoiceCallState.Listening)
        }
    }

    override fun setPhoneCallPaused(paused: Boolean) {
        isPhoneCallPaused.set(paused)
        audioPipeline?.setCallPaused(paused)
        if (paused) {
            isAssistantSpeaking.set(false)
            callbacks?.onInputAmplitude(0f)
        } else if (!isStopped.get() && isSetupComplete.get() && !isAutomationPaused.get()) {
            callbacks?.onStateChanged(VoiceCallState.Listening)
        }
    }

    override fun setMediaEchoGuardActive(active: Boolean) {
        isMediaEchoGuard.set(active)
        audioPipeline?.setMediaEchoGuard(active)
    }

    override fun speakText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || isStopped.get() || !isSetupComplete.get()) return
        val ws = webSocket ?: return
        val msg = JSONObject().apply {
            put("clientContent", JSONObject().apply {
                put("turns", JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(
                            JSONObject().put("text", "Confirm this action result briefly and naturally to the user: $clean")
                        ))
                ))
                put("turnComplete", true)
            })
        }
        ws.send(msg.toString())
    }

    private fun scheduleReconnect() {
        val cfg = activeConfig ?: return
        if (isStopped.get()) return
        val maxAttempts = if (isAutomationPaused.get()) MAX_PAUSED_RECONNECT_ATTEMPTS else MAX_RECONNECT_ATTEMPTS
        val attempt = reconnectAttempts.incrementAndGet()
        if (attempt > maxAttempts) {
            stopInternal(emitIdle = false)
            callbacks?.onStateChanged(VoiceCallState.Error("Connection lost. Tap to reconnect."))
            return
        }
        isSetupComplete.set(false)
        isAssistantSpeaking.set(false)
        audioPipeline?.flushPlayback()
        callbacks?.onStateChanged(VoiceCallState.Reconnecting(attempt, maxAttempts))
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay((1200L * (1 shl (attempt - 1).coerceAtMost(4))).coerceAtMost(10_000L))
            if (!isStopped.get()) connectWebSocket(cfg)
        }
    }

    override fun setMuted(muted: Boolean) {
        isMuted.set(muted)
        audioPipeline?.setMuted(muted)
    }

    override fun setOutputVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        outputVolume = clamped
        audioPipeline?.setOutputVolume(clamped)
    }

    override fun setSpeechSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 1.50f)
        speechSpeed = clamped
        audioPipeline?.setSpeechSpeed(clamped)
    }

    override fun stop() = stopInternal(emitIdle = true)

    private fun stopInternal(emitIdle: Boolean) {
        if (isStopped.getAndSet(true)) return
        reconnectJob?.cancel()
        reconnectJob = null
        isSetupComplete.set(false)
        isAssistantSpeaking.set(false)
        isAutomationPaused.set(false)
        bargeInFrames.set(0)
        repliedToolCallIds.clear()
        try { webSocket?.close(1000, "Session ended") } catch (_: Exception) {}
        webSocket = null
        audioPipeline?.release()
        audioPipeline = null
        callbacks?.onInputAmplitude(0f)
        callbacks?.onOutputAmplitude(0f)
        if (emitIdle) callbacks?.onStateChanged(VoiceCallState.Idle)
    }

    fun release() {
        stop()
        scope.cancel()
    }

    companion object {
        private const val TAG = "GeminiLiveEngine"
        private const val MAX_RECONNECT_ATTEMPTS = 3
        private const val MAX_PAUSED_RECONNECT_ATTEMPTS = 8
        private const val VAD_SILENCE_DURATION_MS = 800
        private const val BARGE_IN_RMS_THRESHOLD = 0.055f
        private const val BARGE_IN_FRAMES_REQUIRED = 4

        fun buildToolResponseJson(callId: String, name: String, resultText: String): JSONObject =
            JSONObject().put(
                "toolResponse",
                JSONObject().put(
                    "functionResponses",
                    JSONArray().put(
                        JSONObject()
                            .put("id", callId)
                            .put("name", name)
                            .put("response", JSONObject().put("result", resultText))
                    )
                )
            )

        fun buildInProgressToolPayloadJson(): String = JSONObject().apply {
            put("status", "in_progress")
            put("verified", false)
            put("instruction", "Briefly tell the user you are starting this task right now. Do NOT claim it is completed yet.")
        }.toString()

        fun buildSystemTaskResultJson(verifiedResultJson: String): JSONObject = JSONObject().apply {
            put("clientContent", JSONObject().apply {
                put("turns", JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(
                            JSONObject().put("text", "[SYSTEM_TASK_RESULT] $verifiedResultJson")
                        ))
                ))
                put("turnComplete", true)
            })
        }
    }
}
