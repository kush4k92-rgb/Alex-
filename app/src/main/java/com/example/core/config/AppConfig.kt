package com.example.core.config

import com.example.core.personas.PersonaManager
import com.example.core.voices.VoiceRegistry

enum class ApiMode(val id: String, val label: String) {
    DIRECT("direct", "Direct API"),
    CUSTOM("custom", "Custom API");

    companion object {
        fun fromId(id: String?): ApiMode =
            entries.firstOrNull { it.id == id } ?: DIRECT
    }
}

enum class VoiceProvider(
    val id: String,
    val displayName: String,
    val badgeLetter: String,
    val defaultModel: String,
    val defaultModels: List<String>,
    val keyPlaceholder: String
) {
    GOOGLE_GEMINI(
        id = "google_gemini",
        displayName = "Google Gemini",
        badgeLetter = "G",
        defaultModel = "gemini-live-1",
        defaultModels = listOf("gemini-live-1", "gemini-4-live"),
        keyPlaceholder = "Enter Google Gemini API key"
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        badgeLetter = "O",
        defaultModel = "gpt-realtime",
        defaultModels = listOf("gpt-realtime", "gpt-realtime-2", "gpt-4o-realtime-preview"),
        keyPlaceholder = "Enter OpenAI API key"
    );

    companion object {
        fun fromId(id: String?): VoiceProvider =
            entries.firstOrNull { it.id == id } ?: GOOGLE_GEMINI
    }
}

/**
 * Immutable persisted application configuration.
 * Automated engine tuning (VAD, instant barge-in, auto-reconnect, AEC) is always active.
 */
data class AppConfig(
    val apiMode: ApiMode = ApiMode.DIRECT,
    val provider: VoiceProvider = VoiceProvider.GOOGLE_GEMINI,
    val customBaseUrl: String = "",
    val geminiModel: String = VoiceProvider.GOOGLE_GEMINI.defaultModel,
    val openAiModel: String = VoiceProvider.OPENAI.defaultModel,
    val selectedVoiceId: String = VoiceRegistry.defaultVoice.id,
    val selectedPersonaId: String = PersonaManager.defaultPersona.id,
    val showLiveCaptions: Boolean = true,
    val detectedModels: List<String> = emptyList(),
    val hasGeminiKey: Boolean = false,
    val hasOpenAiKey: Boolean = false,
    val hasCustomKey: Boolean = false
) {
    val activeModel: String
        get() = when (provider) {
            VoiceProvider.GOOGLE_GEMINI -> geminiModel.ifBlank { provider.defaultModel }
            VoiceProvider.OPENAI -> openAiModel.ifBlank { provider.defaultModel }
        }

    val hasActiveApiKey: Boolean
        get() = when {
            apiMode == ApiMode.CUSTOM -> hasCustomKey || when (provider) {
                VoiceProvider.GOOGLE_GEMINI -> hasGeminiKey
                VoiceProvider.OPENAI -> hasOpenAiKey
            }
            provider == VoiceProvider.GOOGLE_GEMINI -> hasGeminiKey
            else -> hasOpenAiKey
        }

    val isConfigured: Boolean
        get() = hasActiveApiKey && (apiMode == ApiMode.DIRECT || customBaseUrl.isNotBlank())
}
