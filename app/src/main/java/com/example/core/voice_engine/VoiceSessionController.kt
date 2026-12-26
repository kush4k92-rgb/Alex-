package com.example.core.voice_engine

import android.content.Context
import com.example.core.config.AppConfig
import com.example.core.config.ConfigRepository
import com.example.core.config.VoiceProvider
import com.example.core.personas.PersonaManager
import com.example.core.sessions.SessionMessage
import com.example.core.sessions.SessionRecord
import com.example.core.sessions.SessionRepository
import com.example.core.voices.VoicePreviewPlayer
import com.example.core.voices.VoiceProfile
import com.example.core.voices.VoiceRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Coordinates live streaming voice calls, studio voice previews, and automatic session saving.
 * Guarantees strict mutual exclusion so live calls and preview audio never overlap.
 */
class VoiceSessionController(
    context: Context,
    private val configRepository: ConfigRepository,
    private val sessionRepository: SessionRepository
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

    private var sessionStartedAtMs: Long = 0L
    private var sessionVoiceName: String = VoiceRegistry.defaultVoice.name
    private var sessionPersonaTitle: String = PersonaManager.defaultPersona.title

    fun startSession(config: AppConfig = configRepository.config.value) {
        previewPlayer.stop()
        val apiKey = configRepository.getApiKey(config.provider, config.apiMode)
        if (apiKey.isBlank()) {
            _callState.value = VoiceCallState.Error(
                message = "Add your ${config.provider.displayName} API key in Settings.",
                isAuthError = true
            )
            return
        }

        endSession(saveToHistory = false)

        val voice = VoiceRegistry.findById(config.selectedVoiceId)
        val persona = PersonaManager.findById(config.selectedPersonaId)
        val instruction = PersonaManager.buildSystemInstruction(persona = persona, voice = voice)

        sessionStartedAtMs = System.currentTimeMillis()
        sessionVoiceName = voice.name
        sessionPersonaTitle = persona.title
        _isMuted.value = false
        _transcript.value = emptyList()

        val engine = when (config.provider) {
            VoiceProvider.GOOGLE_GEMINI -> GeminiLiveEngine(appContext)
            VoiceProvider.OPENAI -> OpenAiRealtimeEngine(appContext)
        }
        activeEngine = engine

        engine.start(
            config = VoiceEngineConfig(
                apiMode = config.apiMode,
                provider = config.provider,
                customBaseUrl = config.customBaseUrl,
                model = config.activeModel,
                apiKey = apiKey,
                voice = voice,
                systemInstruction = instruction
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
    }

    fun endSession(saveToHistory: Boolean = true) {
        val currentTranscript = _transcript.value.filter { it.text.isNotBlank() }
        val durationSec = if (sessionStartedAtMs > 0L) {
            ((System.currentTimeMillis() - sessionStartedAtMs) / 1000L).coerceAtLeast(1L)
        } else 0L

        if (saveToHistory && sessionStartedAtMs > 0L && (currentTranscript.isNotEmpty() || durationSec >= 5L)) {
            val firstUser = currentTranscript.firstOrNull { it.role == TranscriptRole.USER }?.text
            val record = SessionRecord(
                title = SessionRecord.deriveTitle(firstUser, sessionPersonaTitle),
                timestampMs = sessionStartedAtMs,
                durationSeconds = durationSec,
                voiceName = sessionVoiceName,
                personaTitle = sessionPersonaTitle,
                messages = currentTranscript.map {
                    SessionMessage(
                        role = if (it.role == TranscriptRole.USER) "user" else "assistant",
                        text = it.text.trim()
                    )
                }
            )
            sessionRepository.saveSession(record)
        }

        val engine = activeEngine
        activeEngine = null
        when (engine) {
            is GeminiLiveEngine -> engine.release()
            is OpenAiRealtimeEngine -> engine.release()
            else -> engine?.stop()
        }
        sessionStartedAtMs = 0L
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

    fun previewVoice(voice: VoiceProfile) {
        if (_callState.value.isActive) endSession(saveToHistory = true)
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
                last != null && last.role == role && last.isPartial && append -> {
                    current.dropLast(1) + last.copy(text = last.text + text, isPartial = !isFinal)
                }
                text.isNotBlank() -> {
                    val cleaned = current.dropLastWhile { it.role == role && it.isPartial && !append }
                    (cleaned + TranscriptEntry(
                        role = role,
                        text = text.trimStart(),
                        isPartial = !isFinal
                    )).takeLast(60)
                }
                else -> current
            }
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
        endSession(saveToHistory = true)
        previewPlayer.release()
    }
}
