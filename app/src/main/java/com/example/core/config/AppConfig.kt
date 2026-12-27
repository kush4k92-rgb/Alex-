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
    val defaultVoiceModel: String,
    val defaultChatModel: String,
    val defaultModels: List<String>,
    val keyPlaceholder: String,
    val supportsLiveVoice: Boolean
) {
    GOOGLE_GEMINI(
        id = "google_gemini",
        displayName = "Google Gemini",
        badgeLetter = "G",
        defaultVoiceModel = "gemini-live-1",
        defaultChatModel = "gemini-4-hydrogen",
        defaultModels = listOf("gemini-live-1", "gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-4-live"),
        keyPlaceholder = "Enter Google Gemini API key",
        supportsLiveVoice = true
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        badgeLetter = "O",
        defaultVoiceModel = "gpt-realtime",
        defaultChatModel = "gpt-4.1-mini",
        defaultModels = listOf("gpt-realtime", "gpt-realtime-2", "gpt-4.1-mini", "gpt-4o"),
        keyPlaceholder = "Enter OpenAI API key",
        supportsLiveVoice = true
    ),
    ANTHROPIC(
        id = "anthropic",
        displayName = "Anthropic",
        badgeLetter = "A",
        defaultVoiceModel = "",
        defaultChatModel = "claude-sonnet-4-5",
        defaultModels = listOf("claude-sonnet-4-5", "claude-haiku-4-5", "claude-opus-4-1"),
        keyPlaceholder = "Enter Anthropic API key",
        supportsLiveVoice = false
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        badgeLetter = "R",
        defaultVoiceModel = "",
        defaultChatModel = "google/gemini-2.5-flash",
        defaultModels = listOf("openai/gpt-4.1-mini", "anthropic/claude-sonnet-4.5"),
        keyPlaceholder = "Enter OpenRouter API key",
        supportsLiveVoice = false
    );

    val defaultModel: String
        get() = if (supportsLiveVoice) defaultVoiceModel else defaultChatModel

    companion object {
        fun fromId(id: String?): VoiceProvider =
            entries.firstOrNull { it.id == id } ?: GOOGLE_GEMINI
    }
}

/**
 * Immutable persisted app configuration.
 * VAD, instant barge-in, auto-reconnect, and AEC are always automated in the background.
 */
data class AppConfig(
    val apiMode: ApiMode = ApiMode.DIRECT,
    val provider: VoiceProvider = VoiceProvider.GOOGLE_GEMINI,
    val customBaseUrl: String = "",
    val selectedModelsByProvider: Map<String, String> = emptyMap(),
    val detectedModels: List<String> = emptyList(),
    val selectedVoiceId: String = VoiceRegistry.defaultVoice.id,
    val selectedPersonaId: String = PersonaManager.defaultPersona.id,
    val outputVolume: Float = 1.0f,
    val speechSpeed: Float = 1.0f,
    val savedKeyProviders: Set<String> = emptySet(),
    val hasCustomKey: Boolean = false
) {
    val activeModel: String
        get() = selectedModelsByProvider[provider.id]?.takeIf { it.isNotBlank() }
            ?: provider.defaultModel

    val activeChatModel: String
        get() {
            val selected = activeModel
            if (provider == VoiceProvider.GOOGLE_GEMINI && selected.contains("live", ignoreCase = true)) {
                return provider.defaultChatModel
            }
            if (provider == VoiceProvider.OPENAI && selected.contains("realtime", ignoreCase = true)) {
                return provider.defaultChatModel
            }
            return selected
        }

    val activeVoiceModel: String
        get() {
            val selected = activeModel
            if (provider == VoiceProvider.GOOGLE_GEMINI && !selected.contains("live", ignoreCase = true)) {
                return provider.defaultVoiceModel
            }
            if (provider == VoiceProvider.OPENAI && !selected.contains("realtime", ignoreCase = true)) {
                return provider.defaultVoiceModel
            }
            return selected
        }

    val hasActiveApiKey: Boolean
        get() = if (apiMode == ApiMode.CUSTOM) {
            hasCustomKey || provider.id in savedKeyProviders
        } else {
            provider.id in savedKeyProviders
        }

    val isConfigured: Boolean
        get() = hasActiveApiKey && (apiMode == ApiMode.DIRECT || customBaseUrl.isNotBlank())
}
