package com.example.settingsstore

import android.content.Context
import com.example.personamanager.PersonaManager
import com.example.voiceprofiles.VoiceProvider
import com.example.voiceprofiles.VoiceRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Single source of truth for user preferences and encrypted API keys.
 * Persists cleanly across app sessions without exposing secrets in plaintext.
 */
class SettingsRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyStore = SecureKeyStore(appContext)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun loadSettings(): AppSettings {
        val provider = VoiceProvider.fromId(prefs.getString(KEY_PROVIDER, null))
        val voiceId = prefs.getString(KEY_VOICE_ID, null)
            ?.takeIf { id -> VoiceRegistry.voices.any { it.id == id } }
            ?: VoiceRegistry.defaultVoice.id
        val personaId = prefs.getString(KEY_PERSONA_ID, null)
            ?.takeIf { id -> PersonaManager.personas.any { it.id == id } }
            ?: PersonaManager.defaultPersona.id

        return AppSettings(
            provider = provider,
            geminiModel = prefs.getString(KEY_GEMINI_MODEL, VoiceProvider.GEMINI_LIVE.defaultModel)
                .orEmpty().ifBlank { VoiceProvider.GEMINI_LIVE.defaultModel },
            openAiModel = prefs.getString(KEY_OPENAI_MODEL, VoiceProvider.OPENAI_REALTIME.defaultModel)
                .orEmpty().ifBlank { VoiceProvider.OPENAI_REALTIME.defaultModel },
            selectedVoiceId = voiceId,
            selectedPersonaId = personaId,
            customContext = prefs.getString(KEY_CUSTOM_CONTEXT, "").orEmpty(),
            showLiveTranscript = prefs.getBoolean(KEY_SHOW_TRANSCRIPT, true),
            bargeInEnabled = prefs.getBoolean(KEY_BARGE_IN, true),
            autoReconnect = prefs.getBoolean(KEY_AUTO_RECONNECT, true),
            vadSensitivity = VadSensitivity.fromId(prefs.getString(KEY_VAD_SENSITIVITY, null)),
            hasGeminiKey = keyStore.hasSecret(SecureKeyStore.KEY_GEMINI_API),
            hasOpenAiKey = keyStore.hasSecret(SecureKeyStore.KEY_OPENAI_API)
        )
    }

    fun getApiKey(provider: VoiceProvider): String = when (provider) {
        VoiceProvider.GEMINI_LIVE -> keyStore.readSecret(SecureKeyStore.KEY_GEMINI_API)
        VoiceProvider.OPENAI_REALTIME -> keyStore.readSecret(SecureKeyStore.KEY_OPENAI_API)
    }

    fun getMaskedApiKey(provider: VoiceProvider): String {
        val raw = getApiKey(provider)
        if (raw.isBlank()) return ""
        return if (raw.length <= 8) "••••••••" else "${raw.take(4)}••••••••${raw.takeLast(4)}"
    }

    fun saveApiKey(provider: VoiceProvider, apiKey: String) {
        val storeKey = when (provider) {
            VoiceProvider.GEMINI_LIVE -> SecureKeyStore.KEY_GEMINI_API
            VoiceProvider.OPENAI_REALTIME -> SecureKeyStore.KEY_OPENAI_API
        }
        keyStore.saveSecret(storeKey, apiKey)
        _settings.update {
            it.copy(
                hasGeminiKey = keyStore.hasSecret(SecureKeyStore.KEY_GEMINI_API),
                hasOpenAiKey = keyStore.hasSecret(SecureKeyStore.KEY_OPENAI_API)
            )
        }
    }

    fun clearApiKey(provider: VoiceProvider) {
        val storeKey = when (provider) {
            VoiceProvider.GEMINI_LIVE -> SecureKeyStore.KEY_GEMINI_API
            VoiceProvider.OPENAI_REALTIME -> SecureKeyStore.KEY_OPENAI_API
        }
        keyStore.removeSecret(storeKey)
        _settings.update {
            it.copy(
                hasGeminiKey = keyStore.hasSecret(SecureKeyStore.KEY_GEMINI_API),
                hasOpenAiKey = keyStore.hasSecret(SecureKeyStore.KEY_OPENAI_API)
            )
        }
    }

    fun setProvider(provider: VoiceProvider) {
        prefs.edit().putString(KEY_PROVIDER, provider.id).apply()
        _settings.update { it.copy(provider = provider) }
    }

    fun setModel(provider: VoiceProvider, model: String) {
        val cleaned = model.trim().ifBlank { provider.defaultModel }
        when (provider) {
            VoiceProvider.GEMINI_LIVE -> {
                prefs.edit().putString(KEY_GEMINI_MODEL, cleaned).apply()
                _settings.update { it.copy(geminiModel = cleaned) }
            }
            VoiceProvider.OPENAI_REALTIME -> {
                prefs.edit().putString(KEY_OPENAI_MODEL, cleaned).apply()
                _settings.update { it.copy(openAiModel = cleaned) }
            }
        }
    }

    fun setSelectedVoice(voiceId: String) {
        val validId = VoiceRegistry.findById(voiceId).id
        prefs.edit().putString(KEY_VOICE_ID, validId).apply()
        _settings.update { it.copy(selectedVoiceId = validId) }
    }

    fun setSelectedPersona(personaId: String) {
        val validId = PersonaManager.findById(personaId).id
        prefs.edit().putString(KEY_PERSONA_ID, validId).apply()
        _settings.update { it.copy(selectedPersonaId = validId) }
    }

    fun setCustomContext(contextText: String) {
        val trimmed = contextText.take(1500)
        prefs.edit().putString(KEY_CUSTOM_CONTEXT, trimmed).apply()
        _settings.update { it.copy(customContext = trimmed) }
    }

    fun setShowLiveTranscript(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_TRANSCRIPT, enabled).apply()
        _settings.update { it.copy(showLiveTranscript = enabled) }
    }

    fun setBargeInEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BARGE_IN, enabled).apply()
        _settings.update { it.copy(bargeInEnabled = enabled) }
    }

    fun setAutoReconnect(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_RECONNECT, enabled).apply()
        _settings.update { it.copy(autoReconnect = enabled) }
    }

    fun setVadSensitivity(sensitivity: VadSensitivity) {
        prefs.edit().putString(KEY_VAD_SENSITIVITY, sensitivity.id).apply()
        _settings.update { it.copy(vadSensitivity = sensitivity) }
    }

    companion object {
        private const val PREFS_NAME = "vesper_preferences"
        private const val KEY_PROVIDER = "provider"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_OPENAI_MODEL = "openai_model"
        private const val KEY_VOICE_ID = "selected_voice_id"
        private const val KEY_PERSONA_ID = "selected_persona_id"
        private const val KEY_CUSTOM_CONTEXT = "custom_context"
        private const val KEY_SHOW_TRANSCRIPT = "show_live_transcript"
        private const val KEY_BARGE_IN = "barge_in_enabled"
        private const val KEY_AUTO_RECONNECT = "auto_reconnect"
        private const val KEY_VAD_SENSITIVITY = "vad_sensitivity"
    }
}
