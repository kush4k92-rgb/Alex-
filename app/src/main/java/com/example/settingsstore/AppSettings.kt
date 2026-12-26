package com.example.settingsstore

import com.example.personamanager.PersonaManager
import com.example.voiceprofiles.VoiceProvider
import com.example.voiceprofiles.VoiceRegistry

enum class VadSensitivity(
    val id: String,
    val label: String,
    val rmsThreshold: Float,
    val bargeInFrames: Int,
    val openAiThreshold: Double,
    val silenceDurationMs: Int
) {
    LOW(
        id = "low",
        label = "Calm",
        rmsThreshold = 0.085f,
        bargeInFrames = 6,
        openAiThreshold = 0.65,
        silenceDurationMs = 700
    ),
    BALANCED(
        id = "balanced",
        label = "Balanced",
        rmsThreshold = 0.055f,
        bargeInFrames = 4,
        openAiThreshold = 0.50,
        silenceDurationMs = 520
    ),
    HIGH(
        id = "high",
        label = "Sensitive",
        rmsThreshold = 0.035f,
        bargeInFrames = 3,
        openAiThreshold = 0.35,
        silenceDurationMs = 420
    );

    companion object {
        fun fromId(id: String?): VadSensitivity =
            entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

data class AppSettings(
    val provider: VoiceProvider = VoiceProvider.GEMINI_LIVE,
    val geminiModel: String = VoiceProvider.GEMINI_LIVE.defaultModel,
    val openAiModel: String = VoiceProvider.OPENAI_REALTIME.defaultModel,
    val selectedVoiceId: String = VoiceRegistry.defaultVoice.id,
    val selectedPersonaId: String = PersonaManager.defaultPersona.id,
    val customContext: String = "",
    val showLiveTranscript: Boolean = true,
    val bargeInEnabled: Boolean = true,
    val autoReconnect: Boolean = true,
    val vadSensitivity: VadSensitivity = VadSensitivity.BALANCED,
    val hasGeminiKey: Boolean = false,
    val hasOpenAiKey: Boolean = false
) {
    val activeModel: String
        get() = when (provider) {
            VoiceProvider.GEMINI_LIVE -> geminiModel.ifBlank { provider.defaultModel }
            VoiceProvider.OPENAI_REALTIME -> openAiModel.ifBlank { provider.defaultModel }
        }

    val hasActiveApiKey: Boolean
        get() = when (provider) {
            VoiceProvider.GEMINI_LIVE -> hasGeminiKey
            VoiceProvider.OPENAI_REALTIME -> hasOpenAiKey
        }
}
