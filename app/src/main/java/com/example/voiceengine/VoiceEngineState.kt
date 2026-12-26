package com.example.voiceengine

import com.example.settingsstore.VadSensitivity
import com.example.voiceprofiles.VoiceProfile
import com.example.voiceprofiles.VoiceProvider
import java.util.UUID

sealed interface VoiceCallState {
    data object Idle : VoiceCallState
    data object Connecting : VoiceCallState
    data object Listening : VoiceCallState
    data object Thinking : VoiceCallState
    data object Speaking : VoiceCallState
    data class Reconnecting(
        val attempt: Int,
        val maxAttempts: Int,
        val message: String
    ) : VoiceCallState
    data class Error(
        val message: String,
        val isAuthError: Boolean = false
    ) : VoiceCallState

    val isActive: Boolean
        get() = this is Connecting || this is Listening || this is Thinking ||
            this is Speaking || this is Reconnecting
}

enum class TranscriptRole {
    USER,
    ASSISTANT
}

data class TranscriptEntry(
    val id: String = UUID.randomUUID().toString(),
    val role: TranscriptRole,
    val text: String,
    val isPartial: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class VoiceEngineConfig(
    val provider: VoiceProvider,
    val model: String,
    val apiKey: String,
    val voice: VoiceProfile,
    val systemInstruction: String,
    val vadSensitivity: VadSensitivity,
    val bargeInEnabled: Boolean,
    val autoReconnect: Boolean
)

interface VoiceEngineCallbacks {
    fun onStateChanged(state: VoiceCallState)
    fun onUserTranscript(text: String, append: Boolean, isFinal: Boolean)
    fun onAssistantTranscript(text: String, append: Boolean, isFinal: Boolean)
    fun onInputAmplitude(level: Float)
    fun onOutputAmplitude(level: Float)
    fun onBargeIn()
}

/**
 * Provider-agnostic real-time Voice-to-Voice streaming contract.
 * New providers (ElevenLabs, Deepgram, Cartesia, custom backend proxy) implement this interface
 * without touching the UI, PersonaManager, or SettingsStore.
 */
interface VoiceEngine {
    val provider: VoiceProvider
    fun start(config: VoiceEngineConfig, callbacks: VoiceEngineCallbacks)
    fun setMuted(muted: Boolean)
    fun stop()
}
