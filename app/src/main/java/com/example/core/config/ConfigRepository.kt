package com.example.core.config

import android.content.Context
import com.example.core.personas.PersonaManager
import com.example.core.voices.VoiceRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray

class ConfigRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyStore = SecureKeyStore(appContext)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    private fun storeKeyFor(provider: VoiceProvider): String = when (provider) {
        VoiceProvider.GOOGLE_GEMINI -> SecureKeyStore.KEY_GEMINI_API
        VoiceProvider.OPENAI -> SecureKeyStore.KEY_OPENAI_API
        VoiceProvider.ANTHROPIC -> SecureKeyStore.KEY_ANTHROPIC_API
        VoiceProvider.OPENROUTER -> SecureKeyStore.KEY_OPENROUTER_API
    }

    private fun savedKeyProviders(): Set<String> = VoiceProvider.entries
        .filter { keyStore.hasSecret(storeKeyFor(it)) }
        .map { it.id }
        .toSet()

    private fun loadModelsMap(): Map<String, String> = VoiceProvider.entries.associate { p ->
        p.id to prefs.getString("$KEY_MODEL_PREFIX${p.id}", p.defaultModel).orEmpty().ifBlank { p.defaultModel }
    }

    private fun loadDetectedModels(provider: VoiceProvider): List<String> {
        val raw = prefs.getString("$KEY_DETECTED_PREFIX${provider.id}", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        } catch (_: Exception) {
            emptyList()
        }
    }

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
            selectedModelsByProvider = loadModelsMap(),
            detectedModels = loadDetectedModels(provider),
            selectedVoiceId = voiceId,
            selectedPersonaId = personaId,
            outputVolume = prefs.getFloat(KEY_OUTPUT_VOLUME, 1.0f).coerceIn(0f, 1f),
            speechSpeed = prefs.getFloat(KEY_SPEECH_SPEED, 1.0f).coerceIn(0.75f, 1.50f),
            savedKeyProviders = savedKeyProviders(),
            hasCustomKey = keyStore.hasSecret(SecureKeyStore.KEY_CUSTOM_API)
        )
    }

    fun getApiKey(provider: VoiceProvider, apiMode: ApiMode = _config.value.apiMode): String {
        if (apiMode == ApiMode.CUSTOM) {
            val custom = keyStore.readSecret(SecureKeyStore.KEY_CUSTOM_API)
            if (custom.isNotBlank()) return custom
        }
        return keyStore.readSecret(storeKeyFor(provider))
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
            .putString("$KEY_MODEL_PREFIX${provider.id}", cleanedModel)
            .putString(KEY_PERSONA_ID, validPersonaId)
            .apply()

        if (apiKey.isNotBlank()) {
            val vaultKey = if (apiMode == ApiMode.CUSTOM) SecureKeyStore.KEY_CUSTOM_API else storeKeyFor(provider)
            keyStore.saveSecret(vaultKey, apiKey)
        }

        _config.update {
            it.copy(
                apiMode = apiMode,
                provider = provider,
                customBaseUrl = cleanedUrl,
                selectedModelsByProvider = loadModelsMap(),
                detectedModels = loadDetectedModels(provider),
                selectedPersonaId = validPersonaId,
                savedKeyProviders = savedKeyProviders(),
                hasCustomKey = keyStore.hasSecret(SecureKeyStore.KEY_CUSTOM_API)
            )
        }
    }

    fun saveDetectedModels(provider: VoiceProvider, models: List<String>) {
        val arr = JSONArray()
        models.forEach { arr.put(it) }
        prefs.edit().putString("$KEY_DETECTED_PREFIX${provider.id}", arr.toString()).apply()
        if (_config.value.provider == provider) {
            _config.update { it.copy(detectedModels = models) }
        }
    }

    fun setSelectedVoice(voiceId: String) {
        val validId = VoiceRegistry.findById(voiceId).id
        prefs.edit().putString(KEY_VOICE_ID, validId).apply()
        _config.update { it.copy(selectedVoiceId = validId) }
    }

    fun setOutputVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        prefs.edit().putFloat(KEY_OUTPUT_VOLUME, clamped).apply()
        _config.update { it.copy(outputVolume = clamped) }
    }

    fun setSpeechSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 1.50f)
        prefs.edit().putFloat(KEY_SPEECH_SPEED, clamped).apply()
        _config.update { it.copy(speechSpeed = clamped) }
    }

    companion object {
        private const val PREFS_NAME = "vesper_config_v2"
        private const val KEY_API_MODE = "api_mode"
        private const val KEY_PROVIDER = "provider"
        private const val KEY_CUSTOM_BASE_URL = "custom_base_url"
        private const val KEY_MODEL_PREFIX = "model_"
        private const val KEY_DETECTED_PREFIX = "detected_models_"
        private const val KEY_VOICE_ID = "selected_voice_id"
        private const val KEY_PERSONA_ID = "selected_persona_id"
        private const val KEY_OUTPUT_VOLUME = "output_volume"
        private const val KEY_SPEECH_SPEED = "speech_speed"
    }
}
