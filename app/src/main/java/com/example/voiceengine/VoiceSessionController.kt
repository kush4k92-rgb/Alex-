package com.example.voiceengine

import android.content.Context
import com.example.personamanager.PersonaManager
import com.example.settingsstore.AppSettings
import com.example.settingsstore.SettingsRepository
import com.example.voiceprofiles.VoiceProfile
import com.example.voiceprofiles.VoiceProvider
import com.example.voiceprofiles.VoiceRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Orchestrates the active VoiceEngine, VoicePreviewPlayer, live transcript state,
 * and strict mutual exclusion between live call audio and studio voice previews (zero overlap).
 */
class VoiceSessionController(
    context: Context,
    private val settingsRepository: SettingsRepository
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

    fun startSession(settings: AppSettings = settingsRepository.settings.value) {
        // Never allow preview audio to overlap a live voice call
        previewPlayer.stop()

        val apiKey = settingsRepository.getApiKey(settings.provider)
        if (apiKey.isBlank()) {
            _callState.value = VoiceCallState.Error(
                message = "Add your ${settings.provider.shortName} API key in Settings to start a live voice call.",
                isAuthError = true
            )
            return
        }

        endSession()

        val voice = VoiceRegistry.findById(settings.selectedVoiceId)
        val persona = PersonaManager.findById(settings.selectedPersonaId)
        val instruction = PersonaManager.buildSystemInstruction(
            persona = persona,
            voice = voice,
            customContext = settings.customContext
        )

        val engine = createEngine(settings.provider)
        activeEngine = engine
        _isMuted.value = false
        _transcript.value = emptyList()

        engine.start(
            config = VoiceEngineConfig(
                provider = settings.provider,
                model = settings.activeModel,
                apiKey = apiKey,
                voice = voice,
                systemInstruction = instruction,
                vadSensitivity = settings.vadSensitivity,
                bargeInEnabled = settings.bargeInEnabled,
                autoReconnect = settings.autoReconnect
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

    fun endSession() {
        val engine = activeEngine
        activeEngine = null
        when (engine) {
            is GeminiLiveEngine -> engine.release()
            is OpenAiRealtimeEngine -> engine.release()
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

    fun previewVoice(voice: VoiceProfile) {
        val settings = settingsRepository.settings.value
        // If user previews inside Studio during a call, end call first to prevent audio overlap
        if (_callState.value.isActive) {
            endSession()
        }
        val apiKey = settingsRepository.getApiKey(settings.provider)
        previewPlayer.preview(voice = voice, provider = settings.provider, apiKey = apiKey)
    }

    fun stopPreview() {
        previewPlayer.stop()
    }

    fun clearTranscript() {
        _transcript.value = emptyList()
    }

    fun dismissError() {
        if (_callState.value is VoiceCallState.Error) {
            _callState.value = VoiceCallState.Idle
        }
    }

    private fun createEngine(provider: VoiceProvider): VoiceEngine = when (provider) {
        VoiceProvider.GEMINI_LIVE -> GeminiLiveEngine(appContext)
        VoiceProvider.OPENAI_REALTIME -> OpenAiRealtimeEngine(appContext)
    }

    private fun updateTranscript(
        role: TranscriptRole,
        text: String,
        append: Boolean,
        isFinal: Boolean
    ) {
        _transcript.update { current ->
            val last = current.lastOrNull()
            if (text.isEmpty() && isFinal) {
                if (last != null && last.role == role && last.isPartial) {
                    current.dropLast(1) + last.copy(isPartial = false)
                } else {
                    current
                }
            } else if (last != null && last.role == role && last.isPartial && append) {
                current.dropLast(1) + last.copy(text = last.text + text, isPartial = !isFinal)
            } else if (text.isNotBlank()) {
                val cleaned = current.dropLastWhile { it.role == role && it.isPartial && !append }
                (cleaned + TranscriptEntry(
                    role = role,
                    text = text.trimStart(),
                    isPartial = !isFinal
                )).takeLast(40)
            } else {
                current
            }
        }
    }

    private fun finalizePartial(role: TranscriptRole) {
        _transcript.update { current ->
            val last = current.lastOrNull()
            if (last != null && last.role == role && last.isPartial) {
                current.dropLast(1) + last.copy(isPartial = false)
            } else {
                current
            }
        }
    }

    fun release() {
        endSession()
        previewPlayer.release()
    }
}
