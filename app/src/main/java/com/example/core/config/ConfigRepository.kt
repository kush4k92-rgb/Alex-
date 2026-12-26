package com.example.core.config

import android.content.Context
import com.example.core.personas.PersonaManager
import com.example.core.voices.VoiceRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray

/**
 * Persistent configuration store combining SharedPreferences with SecureKeyStore.
 */
class ConfigRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyStore = SecureKeyStore(appContext)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    private fun loadConfig(): AppConfig {
        val apiMode = ApiMode.fromId(prefs.getString(KEY_API_MODE, null))
        val provider = VoiceProvider.fromId(prefs.getString(KEY_PROVIDER, null))
        val voiceId = prefs.getString(KEY_VOICE_ID, null)
            ?.takeIf { id -> VoiceRegistry.voices.any { it.id == id } }
            ?: VoiceRegistry.defaultVoice.id
        val personaId = prefs.getString(KEY_PERSONA_ID, null)
            ?.takeIf { id -> PersonaManager.personas.any { it.id == id } }
            ?: PersonaManager.defaultPersona.id

        return AppConfig(
            apiMode = apiMode,
            provider = provider,
            customBaseUrl = prefs.getString(KEY_CUSTOM_BASE_URL, "").orEmpty(),
            geminiModel = prefs.getString(KEY_GEMINI_MODEL, VoiceProvider.GOOGLE_GEMINI.defaultModel)
                .orEmpty().ifBlank { VoiceProvider.GOOGLE_GEMINI.defaultModel },
            openAiModel = prefs.getString(KEY_OPENAI_MODEL, VoiceProvider.OPENAI.defaultModel)
                .orEmpty().ifBlank { VoiceProvider.OPENAI.defaultModel },
            selectedVoiceId = voiceId,
            selectedPersonaId = personaId,
            showLiveCaptions = prefs.getBoolean(KEY_SHOW_CAPTIONS, true),
            detectedModels = loadDetectedModels(provider),
            hasGeminiKey = keyStore.hasSecret(SecureKeyStore.KEY_GEMINI_API),
            hasOpenAiKey = keyStore.hasSecret(SecureKeyStore.KEY_OPENAI_API),
            hasCustomKey = keyStore.hasSecret(SecureKeyStore.KEY_CUSTOM_API)
        )
    }

    private fun loadDetectedModels(provider: VoiceProvider): List<String> {
        val raw = prefs.getString("${KEY_DETECTED_MODELS_PREFIX}${provider.id}", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getApiKey(provider: VoiceProvider, apiMode: ApiMode = _config.value.apiMode): String {
        if (apiMode == ApiMode.CUSTOM) {
            val custom = keyStore.readSecret(SecureKeyStore.KEY_CUSTOM_API)
            if (custom.isNotBlank()) return custom
        }
        return when (provider) {
            VoiceProvider.GOOGLE_GEMINI -> keyStore.readSecret(SecureKeyStore.KEY_GEMINI_API)
            VoiceProvider.OPENAI -> keyStore.readSecret(SecureKeyStore.KEY_OPENAI_API)
        }
    }

    fun saveConnectionConfig(
        apiMode: ApiMode,
        provider: VoiceProvider,
        customBaseUrl: String,
        apiKey: String,
        model: String,
        personaId: String
    ) {
        val cleanedUrl = customBaseUrl.trim().trimEnd('/')
        val cleanedModel = model.trim().ifBlank { provider.defaultModel }
        val validPersonaId = PersonaManager.findById(personaId).id

        prefs.edit()
            .putString(KEY_API_MODE, apiMode.id)
            .putString(KEY_PROVIDER, provider.id)
            .putString(KEY_CUSTOM_BASE_URL, cleanedUrl)
            .putString(
                if (provider == VoiceProvider.GOOGLE_GEMINI) KEY_GEMINI_MODEL else KEY_OPENAI_MODEL,
                cleanedModel
            )
            .putString(KEY_PERSONA_ID, validPersonaId)
            .apply()

        if (apiKey.isNotBlank()) {
            val storeKey = when {
                apiMode == ApiMode.CUSTOM -> SecureKeyStore.KEY_CUSTOM_API
                provider == VoiceProvider.GOOGLE_GEMINI -> SecureKeyStore.KEY_GEMINI_API
                else -> SecureKeyStore.KEY_OPENAI_API
            }
            keyStore.saveSecret(storeKey, apiKey)
        }

        _config.update {
            it.copy(
                apiMode = apiMode,
                provider = provider,
                customBaseUrl = cleanedUrl,
                geminiModel = if (provider == VoiceProvider.GOOGLE_GEMINI) cleanedModel else it.geminiModel,
                openAiModel = if (provider == VoiceProvider.OPENAI) cleanedModel else it.openAiModel,
                selectedPersonaId = validPersonaId,
                detectedModels = loadDetectedModels(provider),
                hasGeminiKey = keyStore.hasSecret(SecureKeyStore.KEY_GEMINI_API),
                hasOpenAiKey = keyStore.hasSecret(SecureKeyStore.KEY_OPENAI_API),
                hasCustomKey = keyStore.hasSecret(SecureKeyStore.KEY_CUSTOM_API)
            )
        }
    }

    fun saveDetectedModels(provider: VoiceProvider, models: List<String>) {
        val arr = JSONArray()
        models.forEach { arr.put(it) }
        prefs.edit().putString("${KEY_DETECTED_MODELS_PREFIX}${provider.id}", arr.toString()).apply()
        if (_config.value.provider == provider) {
            _config.update { it.copy(detectedModels = models) }
        }
    }

    fun setProvider(provider: VoiceProvider) {
        prefs.edit().putString(KEY_PROVIDER, provider.id).apply()
        _config.update { it.copy(provider = provider, detectedModels = loadDetectedModels(provider)) }
    }

    fun setSelectedVoice(voiceId: String) {
        val validId = VoiceRegistry.findById(voiceId).id
        prefs.edit().putString(KEY_VOICE_ID, validId).apply()
        _config.update { it.copy(selectedVoiceId = validId) }
    }

    fun setSelectedPersona(personaId: String) {
        val validId = PersonaManager.findById(personaId).id
        prefs.edit().putString(KEY_PERSONA_ID, validId).apply()
        _config.update { it.copy(selectedPersonaId = validId) }
    }

    fun setShowLiveCaptions(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_CAPTIONS, enabled).apply()
        _config.update { it.copy(showLiveCaptions = enabled) }
    }

    companion object {
        private const val PREFS_NAME = "vesper_config_v1"
        private const val KEY_API_MODE = "api_mode"
        private const val KEY_PROVIDER = "provider"
        private const val KEY_CUSTOM_BASE_URL = "custom_base_url"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_OPENAI_MODEL = "openai_model"
        private const val KEY_VOICE_ID = "selected_voice_id"
        private const val KEY_PERSONA_ID = "selected_persona_id"
        private const val KEY_SHOW_CAPTIONS = "show_live_captions"
        private const val KEY_DETECTED_MODELS_PREFIX = "detected_models_"
    }
}
