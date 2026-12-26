package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.config.ApiMode
import com.example.core.config.AppConfig
import com.example.core.config.ConfigRepository
import com.example.core.config.ModelDetectResult
import com.example.core.config.ModelDetector
import com.example.core.config.VoiceProvider
import com.example.core.personas.PersonaManager
import com.example.core.personas.PersonaProfile
import com.example.core.sessions.SessionRecord
import com.example.core.sessions.SessionRepository
import com.example.core.voice_engine.TranscriptEntry
import com.example.core.voice_engine.VoiceCallState
import com.example.core.voice_engine.VoiceSessionController
import com.example.core.voices.PreviewState
import com.example.core.voices.VoiceProfile
import com.example.core.voices.VoiceRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SettingsActionState {
    data object Idle : SettingsActionState
    data object DetectingModels : SettingsActionState
    data object Saving : SettingsActionState
    data class Success(val message: String) : SettingsActionState
    data class Error(val message: String) : SettingsActionState
}

class VesperViewModel(application: Application) : AndroidViewModel(application) {

    private val configRepository = ConfigRepository(application)
    private val sessionRepository = SessionRepository(application)
    private val sessionController = VoiceSessionController(
        context = application,
        configRepository = configRepository,
        sessionRepository = sessionRepository
    )

    val config: StateFlow<AppConfig> = configRepository.config
    val sessions: StateFlow<List<SessionRecord>> = sessionRepository.sessions

    val activeVoice: StateFlow<VoiceProfile> = config
        .map { VoiceRegistry.findById(it.selectedVoiceId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, VoiceRegistry.defaultVoice)

    val activePersona: StateFlow<PersonaProfile> = config
        .map { PersonaManager.findById(it.selectedPersonaId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, PersonaManager.defaultPersona)

    val callState: StateFlow<VoiceCallState> = sessionController.callState
    val inputAmplitude: StateFlow<Float> = sessionController.inputAmplitude
    val outputAmplitude: StateFlow<Float> = sessionController.outputAmplitude
    val isMuted: StateFlow<Boolean> = sessionController.isMuted
    val transcript: StateFlow<List<TranscriptEntry>> = sessionController.transcript
    val bargeInPulse: StateFlow<Long> = sessionController.bargeInPulse
    val previewState: StateFlow<PreviewState> = sessionController.previewPlayer.state

    private val _settingsAction = MutableStateFlow<SettingsActionState>(SettingsActionState.Idle)
    val settingsAction: StateFlow<SettingsActionState> = _settingsAction.asStateFlow()

    fun getSavedApiKey(provider: VoiceProvider, apiMode: ApiMode): String =
        configRepository.getApiKey(provider, apiMode)

    fun startVoiceSession() {
        sessionController.startSession(config.value)
    }

    fun endVoiceSession() {
        sessionController.endSession(saveToHistory = true)
    }

    fun toggleMute() {
        sessionController.toggleMute()
    }

    fun toggleCaptions() {
        configRepository.setShowLiveCaptions(!config.value.showLiveCaptions)
    }

    fun dismissCallError() {
        sessionController.dismissError()
    }

    fun selectVoice(voice: VoiceProfile) {
        val wasActive = callState.value.isActive
        configRepository.setSelectedVoice(voice.id)
        if (wasActive) {
            sessionController.startSession(config.value.copy(selectedVoiceId = voice.id))
        }
    }

    fun previewVoice(voice: VoiceProfile) {
        sessionController.previewVoice(voice)
    }

    fun stopPreview() {
        sessionController.stopPreview()
    }

    fun deleteSession(sessionId: String) {
        sessionRepository.deleteSession(sessionId)
    }

    fun detectModels(
        apiMode: ApiMode,
        provider: VoiceProvider,
        customBaseUrl: String,
        draftApiKey: String
    ) {
        val keyToUse = draftApiKey.trim().ifEmpty { configRepository.getApiKey(provider, apiMode) }
        viewModelScope.launch {
            _settingsAction.value = SettingsActionState.DetectingModels
            when (val result = ModelDetector.detectModels(apiMode, provider, customBaseUrl, keyToUse)) {
                is ModelDetectResult.Success -> {
                    configRepository.saveDetectedModels(provider, result.models)
                    _settingsAction.value = SettingsActionState.Success(
                        "${result.models.size} models detected (${result.latencyMs}ms)"
                    )
                }
                is ModelDetectResult.Failure -> {
                    _settingsAction.value = SettingsActionState.Error(result.message)
                }
            }
        }
    }

    fun saveAndConnect(
        apiMode: ApiMode,
        provider: VoiceProvider,
        customBaseUrl: String,
        draftApiKey: String,
        selectedModel: String,
        personaId: String
    ) {
        val keyToUse = draftApiKey.trim().ifEmpty { configRepository.getApiKey(provider, apiMode) }
        if (keyToUse.isEmpty()) {
            _settingsAction.value = SettingsActionState.Error("Enter an API key first.")
            return
        }
        if (apiMode == ApiMode.CUSTOM && !customBaseUrl.trim().startsWith("https://")) {
            _settingsAction.value = SettingsActionState.Error("Enter a valid https:// Base URL.")
            return
        }

        viewModelScope.launch {
            _settingsAction.value = SettingsActionState.Saving
            when (val result = ModelDetector.detectModels(apiMode, provider, customBaseUrl, keyToUse)) {
                is ModelDetectResult.Success -> {
                    configRepository.saveDetectedModels(provider, result.models)
                    val resolvedModel = selectedModel.trim().ifEmpty { result.models.firstOrNull() ?: provider.defaultModel }
                    configRepository.saveConnectionConfig(
                        apiMode = apiMode,
                        provider = provider,
                        customBaseUrl = customBaseUrl,
                        apiKey = keyToUse,
                        model = resolvedModel,
                        personaId = personaId
                    )
                    _settingsAction.value = SettingsActionState.Success("Connected & saved (${result.latencyMs}ms)")
                }
                is ModelDetectResult.Failure -> {
                    _settingsAction.value = SettingsActionState.Error(result.message)
                }
            }
        }
    }

    fun clearSettingsAction() {
        _settingsAction.value = SettingsActionState.Idle
    }

    override fun onCleared() {
        sessionController.release()
        super.onCleared()
    }
}
