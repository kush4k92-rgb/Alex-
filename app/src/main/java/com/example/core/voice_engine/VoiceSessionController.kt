package com.example.core.voice_engine

import android.content.Context
import com.example.core.config.ApiMode
import com.example.core.config.AppConfig
import com.example.core.config.ConfigRepository
import com.example.core.config.CustomApiProtocol
import com.example.core.config.VoiceProvider
import com.example.core.personas.PersonaManager
import com.example.core.voices.VoicePreviewPlayer
import com.example.core.voices.VoiceProfile
import com.example.core.voices.VoiceRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Coordinates live streaming voice sessions and studio voice previews.
 * Guarantees strict mutual exclusion so live calls and preview audio never overlap.
 * Applies real-time output volume and speech speed changes to the active engine.
 */
class VoiceSessionController(
    context: Context,
    private val configRepository: ConfigRepository
) {
    private val appContext = context.applicationContext
    private var activeEngine: VoiceEngine? = null
    val previewPlayer = VoicePreviewPlayer()

    private val _callState = MutableStateFlow<VoiceCallState>(VoiceCallState.Idle)
    val callState: StateFlow<VoiceCallState> = _callState.asStateFlow()

    private val _inputAmplitude = MutableStateFlow(0f)
    val inputAmplitude: StateFlow<Float> = _inputAmplitude.asStateFlow()

    private val _outputAmplitude = MutableStateFlow(0f)
    val outputAmplitude: StateFlow<Float> = _outputAmplitude.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _transcript = MutableStateFlow<List<TranscriptEntry>>(emptyList())
    val transcript: StateFlow<List<TranscriptEntry>> = _transcript.asStateFlow()

    private val _bargeInPulse = MutableStateFlow(0L)
    val bargeInPulse: StateFlow<Long> = _bargeInPulse.asStateFlow()

    var sessionStartedAtMs: Long = 0L
        private set

    fun startSession(
        config: AppConfig = configRepository.config.value,
        conversationContext: String = ""
    ): Boolean {
        previewPlayer.stop()
        val apiKey = configRepository.getApiKey(config.provider, config.apiMode)
        if (config.apiMode == ApiMode.DIRECT) {
            if (!config.provider.supportsLiveVoice) {
                _callState.value = VoiceCallState.Error(
                    message = "Select Google Gemini or OpenAI in AI Provider for live voice.",
                    isAuthError = true
                )
                return false
            }
            if (apiKey.isBlank()) {
                _callState.value = VoiceCallState.Error(
                    message = "Add your ${config.provider.displayName} API key in AI Provider.",
                    isAuthError = true
                )
                return false
            }
        } else {
            if (config.customBaseUrl.isBlank()) {
                _callState.value = VoiceCallState.Error(
                    message = "Configure a Base URL in AI Provider (Custom API).",
                    isAuthError = true
                )
                return false
            }
        }

        stopEngineOnly()

        val voice = VoiceRegistry.findById(config.selectedVoiceId)
        val persona = PersonaManager.findById(config.selectedPersonaId)
        val instruction = PersonaManager.buildSystemInstruction(
            persona = persona,
            voice = voice,
            isVoiceMode = true,
            customContext = conversationContext
        )

        sessionStartedAtMs = System.currentTimeMillis()
        _isMuted.value = false
        _transcript.value = emptyList()

        val engine: VoiceEngine = if (config.apiMode == ApiMode.CUSTOM) {
            val isRealtimeWs = CustomApiProtocol.isRealtimeWebSocketUrl(config.customBaseUrl, config.customModelId)
            val isGeminiLiveProxy = config.effectiveCustomProtocol == CustomApiProtocol.GOOGLE_GEMINI &&
                config.customBaseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true) &&
                AppConfig.isVoiceOnlyModel(VoiceProvider.GOOGLE_GEMINI, config.customModelId)
            when {
                isRealtimeWs -> OpenAiRealtimeEngine(appContext)
                isGeminiLiveProxy -> GeminiLiveEngine(appContext)
                else -> ThirdPartyVoiceEngine(appContext)
            }
        } else {
            when (config.provider) {
                VoiceProvider.GOOGLE_GEMINI -> GeminiLiveEngine(appContext)
                VoiceProvider.OPENAI -> OpenAiRealtimeEngine(appContext)
                VoiceProvider.ANTHROPIC, VoiceProvider.OPENROUTER -> return false
            }
        }
        activeEngine = engine

        engine.start(
            config = VoiceEngineConfig(
                apiMode = config.apiMode,
                provider = config.provider,
                customBaseUrl = config.customBaseUrl,
                model = config.activeVoiceModel,
                apiKey = apiKey,
                voice = voice,
                systemInstruction = instruction,
                outputVolume = config.outputVolume,
                speechSpeed = config.speechSpeed,
                customProtocol = config.customProtocol,
                customHeaders = config.customHeaders,
                timeoutSeconds = config.customTimeoutSeconds,
                voiceEndpointOverride = config.customVoiceEndpointOverride,
                fallbackOpenAiKey = configRepository.getDirectApiKey(VoiceProvider.OPENAI),
                fallbackGeminiKey = configRepository.getDirectApiKey(VoiceProvider.GOOGLE_GEMINI)
            ),
            callbacks = object : VoiceEngineCallbacks {
                override fun onStateChanged(state: VoiceCallState) {
                    _callState.value = state
                }

                override fun onUserTranscript(text: String, append: Boolean, isFinal: Boolean) {
                    updateTranscript(TranscriptRole.USER, text, append, isFinal)
                }

                override fun onAssistantTranscript(text: String, append: Boolean, isFinal: Boolean) {
                    updateTranscript(TranscriptRole.ASSISTANT, text, append, isFinal)
                }

                override fun onInputAmplitude(level: Float) {
                    _inputAmplitude.value = level
                }

                override fun onOutputAmplitude(level: Float) {
                    _outputAmplitude.value = level
                }

                override fun onBargeIn() {
                    _bargeInPulse.value = System.currentTimeMillis()
                    finalizePartial(TranscriptRole.ASSISTANT)
                }
            }
        )
        return true
    }

    /**
     * Stops the active voice engine and returns finalized transcript entries plus duration.
     */
    fun endSession(): Pair<List<TranscriptEntry>, Long> {
        val currentTranscript = _transcript.value
            .map { it.copy(text = it.text.trim(), isPartial = false) }
            .filter { it.text.isNotBlank() }
        val durationSec = if (sessionStartedAtMs > 0L) {
            ((System.currentTimeMillis() - sessionStartedAtMs) / 1000L).coerceAtLeast(1L)
        } else 0L

        stopEngineOnly()
        sessionStartedAtMs = 0L
        _transcript.value = emptyList()
        return currentTranscript to durationSec
    }

    private fun stopEngineOnly() {
        val engine = activeEngine
        activeEngine = null
        when (engine) {
            is GeminiLiveEngine -> engine.release()
            is OpenAiRealtimeEngine -> engine.release()
            is ThirdPartyVoiceEngine -> engine.release()
            else -> engine?.stop()
        }
        _inputAmplitude.value = 0f
        _outputAmplitude.value = 0f
        _isMuted.value = false
        _callState.value = VoiceCallState.Idle
    }

    fun toggleMute() {
        val next = !_isMuted.value
        _isMuted.value = next
        activeEngine?.setMuted(next)
        if (next) _inputAmplitude.value = 0f
    }

    fun setOutputVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        configRepository.setOutputVolume(clamped)
        activeEngine?.setOutputVolume(clamped)
    }

    fun setSpeechSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 1.50f)
        configRepository.setSpeechSpeed(clamped)
        activeEngine?.setSpeechSpeed(clamped)
    }

    fun previewVoice(voice: VoiceProfile) {
        if (_callState.value.isActive) endSession()
        val cfg = configRepository.config.value
        val apiKey = configRepository.getApiKey(cfg.provider, cfg.apiMode)
        previewPlayer.preview(
            voice = voice,
            apiMode = cfg.apiMode,
            provider = cfg.provider,
            customBaseUrl = cfg.customBaseUrl,
            apiKey = apiKey
        )
    }

    fun stopPreview() {
        previewPlayer.stop()
    }

    fun dismissError() {
        if (_callState.value is VoiceCallState.Error) {
            _callState.value = VoiceCallState.Idle
        }
    }

    private fun updateTranscript(role: TranscriptRole, text: String, append: Boolean, isFinal: Boolean) {
        _transcript.update { current ->
            val last = current.lastOrNull()
            when {
                text.isEmpty() && isFinal -> {
                    if (last != null && last.role == role && last.isPartial) {
                        current.dropLast(1) + last.copy(isPartial = false)
                    } else current
                }
                last != null && last.role == role && (last.isPartial || append) -> {
                    val merged = mergeTurnText(last.text, text, isAppend = append)
                    current.dropLast(1) + last.copy(text = merged, isPartial = !isFinal)
                }
                text.isNotBlank() -> {
                    (current + TranscriptEntry(
                        role = role,
                        text = text.trimStart(),
                        isPartial = !isFinal
                    )).takeLast(80)
                }
                else -> current
            }
        }
    }

    private fun mergeTurnText(existing: String, incoming: String, isAppend: Boolean): String {
        if (!isAppend) return incoming.trim()
        if (existing.isEmpty()) return incoming.trimStart()
        if (incoming.isEmpty()) return existing
        val needsSpace = !existing.last().isWhitespace() &&
            !incoming.first().isWhitespace() &&
            incoming.first() !in listOf('.', ',', '!', '?', ';', ':', '\'', '"', ')')
        return if (needsSpace && !existing.endsWith("-") && incoming.length > 1) {
            // Avoid splitting streaming sub-word tokens from Gemini/OpenAI; only insert space if previous ends sentence or looks like a new word after punctuation
            if (existing.last() in listOf('.', '!', '?', ';', ':')) "$existing $incoming"
            else existing + incoming
        } else {
            existing + incoming
        }
    }

    private fun finalizePartial(role: TranscriptRole) {
        _transcript.update { current ->
            val last = current.lastOrNull()
            if (last != null && last.role == role && last.isPartial) {
                current.dropLast(1) + last.copy(isPartial = false)
            } else current
        }
    }

    fun release() {
        stopEngineOnly()
        previewPlayer.release()
    }
}
