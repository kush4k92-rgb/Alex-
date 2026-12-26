package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.personamanager.PersonaManager
import com.example.personamanager.PersonaProfile
import com.example.settingsstore.AppSettings
import com.example.settingsstore.SettingsRepository
import com.example.settingsstore.VadSensitivity
import com.example.voiceengine.ConnectionTestResult
import com.example.voiceengine.ConnectionTester
import com.example.voiceengine.PreviewState
import com.example.voiceengine.TranscriptEntry
import com.example.voiceengine.VoiceCallState
import com.example.voiceengine.VoiceSessionController
import com.example.voiceprofiles.VoiceProfile
import com.example.voiceprofiles.VoiceProvider
import com.example.voiceprofiles.VoiceRegistry
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VesperViewModel(application: Application) : AndroidViewModel(application) {

    val settingsRepository = SettingsRepository(application)
    private val sessionController = VoiceSessionController(application, settingsRepository)

    val settings: StateFlow<AppSettings> = settingsRepository.settings

    val activeVoice: StateFlow<VoiceProfile> = settings
        .map { VoiceRegistry.findById(it.selectedVoiceId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, VoiceRegistry.defaultVoice)

    val activePersona: StateFlow<PersonaProfile> = settings
        .map { PersonaManager.findById(it.selectedPersonaId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, PersonaManager.defaultPersona)

    val callState: StateFlow<VoiceCallState> = sessionController.callState
    val inputAmplitude: StateFlow<Float> = sessionController.inputAmplitude
    val outputAmplitude: StateFlow<Float> = sessionController.outputAmplitude
    val isMuted: StateFlow<Boolean> = sessionController.isMuted
    val transcript: StateFlow<List<TranscriptEntry>> = sessionController.transcript
    val bargeInPulse: StateFlow<Long> = sessionController.bargeInPulse
    val previewState: StateFlow<PreviewState> = sessionController.previewPlayer.state

    private val _sessionSeconds = MutableStateFlow(0L)
    val sessionSeconds: StateFlow<Long> = _sessionSeconds.asStateFlow()

    private val _connectionTestResult = MutableStateFlow<ConnectionTestResult>(ConnectionTestResult.Idle)
    val connectionTestResult: StateFlow<ConnectionTestResult> = _connectionTestResult.asStateFlow()

    private val _settingsFeedback = MutableStateFlow<String?>(null)
    val settingsFeedback: StateFlow<String?> = _settingsFeedback.asStateFlow()

    private var timerJob: Job? = null

    init {
        viewModelScope.launch {
            callState.collect { state ->
                if (state.isActive) {
                    startTimerIfNeeded()
                } else {
                    stopTimer()
                }
            }
        }
    }

    private fun startTimerIfNeeded() {
        if (timerJob != null) return
        _sessionSeconds.value = 0L
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                _sessionSeconds.value += 1L
            }
        }
    }

    private fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
        _sessionSeconds.value = 0L
    }

    fun startVoiceSession() {
        sessionController.startSession(settings.value)
    }

    fun endVoiceSession() {
        sessionController.endSession()
    }

    fun toggleMute() {
        sessionController.toggleMute()
    }

    fun dismissCallError() {
        sessionController.dismissError()
    }

    fun toggleTranscript() {
        settingsRepository.setShowLiveTranscript(!settings.value.showLiveTranscript)
    }

    fun setShowLiveTranscript(enabled: Boolean) {
        settingsRepository.setShowLiveTranscript(enabled)
    }

    fun clearTranscript() {
        sessionController.clearTranscript()
    }

    fun selectVoice(voice: VoiceProfile) {
        val wasActive = callState.value.isActive
        settingsRepository.setSelectedVoice(voice.id)
        if (wasActive) {
            // Seamlessly restart live session with new API voice
            sessionController.startSession(settings.value.copy(selectedVoiceId = voice.id))
        }
    }

    fun previewVoice(voice: VoiceProfile) {
        sessionController.previewVoice(voice)
    }

    fun stopPreview() {
        sessionController.stopPreview()
    }

    fun setProvider(provider: VoiceProvider) {
        if (callState.value.isActive) {
            sessionController.endSession()
        }
        sessionController.stopPreview()
        settingsRepository.setProvider(provider)
        _connectionTestResult.value = ConnectionTestResult.Idle
    }

    fun setModel(provider: VoiceProvider, model: String) {
        settingsRepository.setModel(provider, model)
        _connectionTestResult.value = ConnectionTestResult.Idle
    }

    fun saveApiKey(provider: VoiceProvider, apiKey: String) {
        try {
            settingsRepository.saveApiKey(provider, apiKey)
            _connectionTestResult.value = ConnectionTestResult.Idle
            _settingsFeedback.value = if (apiKey.isBlank()) {
                "${provider.shortName} key removed from vault"
            } else {
                "${provider.shortName} key encrypted & saved"
            }
        } catch (e: Exception) {
            _settingsFeedback.value = e.message ?: "Failed to save key securely"
        }
    }

    fun clearApiKey(provider: VoiceProvider) {
        settingsRepository.clearApiKey(provider)
        _connectionTestResult.value = ConnectionTestResult.Idle
        _settingsFeedback.value = "${provider.shortName} key cleared"
    }

    fun getMaskedApiKey(provider: VoiceProvider): String =
        settingsRepository.getMaskedApiKey(provider)

    fun testConnection(provider: VoiceProvider, model: String, draftKey: String?) {
        val keyToTest = draftKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: settingsRepository.getApiKey(provider)
        viewModelScope.launch {
            _connectionTestResult.value = ConnectionTestResult.Testing
            val result = ConnectionTester.test(
                provider = provider,
                model = model,
                apiKey = keyToTest
            )
            _connectionTestResult.value = result
        }
    }

    fun clearConnectionTestResult() {
        _connectionTestResult.value = ConnectionTestResult.Idle
    }

    fun selectPersona(persona: PersonaProfile) {
        settingsRepository.setSelectedPersona(persona.id)
    }

    fun setCustomContext(contextText: String) {
        settingsRepository.setCustomContext(contextText)
    }

    fun setBargeInEnabled(enabled: Boolean) {
        settingsRepository.setBargeInEnabled(enabled)
    }

    fun setAutoReconnect(enabled: Boolean) {
        settingsRepository.setAutoReconnect(enabled)
    }

    fun setVadSensitivity(sensitivity: VadSensitivity) {
        settingsRepository.setVadSensitivity(sensitivity)
    }

    fun clearSettingsFeedback() {
        _settingsFeedback.value = null
    }

    override fun onCleared() {
        stopTimer()
        sessionController.release()
        super.onCleared()
    }
}
