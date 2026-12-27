package com.example.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.chat_engine.ChatAttachment
import com.example.core.chat_engine.ChatEngine
import com.example.core.chat_engine.ChatMessage
import com.example.core.chat_engine.ChatRole
import com.example.core.config.ApiMode
import com.example.core.config.AppConfig
import com.example.core.config.ConfigRepository
import com.example.core.config.ConnectionTestResult
import com.example.core.config.CustomApiProtocol
import com.example.core.config.CustomHeader
import com.example.core.config.ModelDetectResult
import com.example.core.config.ModelDetector
import com.example.core.config.VoiceProvider
import com.example.core.personas.PersonaManager
import com.example.core.sessions.SessionMessage
import com.example.core.sessions.SessionRecord
import com.example.core.sessions.SessionRepository
import com.example.core.voice_engine.TranscriptRole
import com.example.core.voice_engine.VoiceCallState
import com.example.core.voice_engine.VoiceSessionController
import com.example.core.voices.PreviewState
import com.example.core.voices.VoiceProfile
import com.example.core.voices.VoiceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.UUID

sealed interface VesperScreen {
    data object Home : VesperScreen
    data object Chat : VesperScreen
    data object ActiveVoice : VesperScreen
    data object AiHub : VesperScreen
    data object AiProvider : VesperScreen
    data object VoiceStudio : VesperScreen
}

class VesperViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    val configRepository = ConfigRepository(appContext)
    val sessionRepository = SessionRepository(appContext)
    private val chatEngine = ChatEngine()
    val voiceController = VoiceSessionController(
        context = appContext,
        configRepository = configRepository
    )

    val config: StateFlow<AppConfig> = configRepository.config
    val sessions: StateFlow<List<SessionRecord>> = sessionRepository.sessions
    val callState: StateFlow<VoiceCallState> = voiceController.callState
    val inputAmplitude: StateFlow<Float> = voiceController.inputAmplitude
    val outputAmplitude: StateFlow<Float> = voiceController.outputAmplitude
    val isMuted: StateFlow<Boolean> = voiceController.isMuted
    val bargeInPulse: StateFlow<Long> = voiceController.bargeInPulse
    val previewState: StateFlow<PreviewState> = voiceController.previewPlayer.state

    private val _currentScreen = MutableStateFlow<VesperScreen>(VesperScreen.Home)
    val currentScreen: StateFlow<VesperScreen> = _currentScreen.asStateFlow()

    private var returnScreenBeforeVoice: VesperScreen = VesperScreen.Home
    private var returnScreenBeforeAiHub: VesperScreen = VesperScreen.Home

    private val _isMenuOpen = MutableStateFlow(false)
    val isMenuOpen: StateFlow<Boolean> = _isMenuOpen.asStateFlow()

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()
    private var activeSessionStartedMs: Long = 0L

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _pendingAttachment = MutableStateFlow<ChatAttachment?>(null)
    val pendingAttachment: StateFlow<ChatAttachment?> = _pendingAttachment.asStateFlow()

    private val _isChatStreaming = MutableStateFlow(false)
    val isChatStreaming: StateFlow<Boolean> = _isChatStreaming.asStateFlow()

    private val _isDetectingModels = MutableStateFlow(false)
    val isDetectingModels: StateFlow<Boolean> = _isDetectingModels.asStateFlow()

    private val _isTestingConnection = MutableStateFlow(false)
    val isTestingConnection: StateFlow<Boolean> = _isTestingConnection.asStateFlow()

    private val _providerStatusMessage = MutableStateFlow<String?>(null)
    val providerStatusMessage: StateFlow<String?> = _providerStatusMessage.asStateFlow()

    private val _providerStatusIsError = MutableStateFlow(false)
    val providerStatusIsError: StateFlow<Boolean> = _providerStatusIsError.asStateFlow()

    private var chatJob: Job? = null
    private var lastSentAttachment: ChatAttachment? = null

    fun setMenuOpen(open: Boolean) {
        _isMenuOpen.value = open
    }

    fun updateInputText(text: String) {
        _inputText.value = text
    }

    fun clearAttachment() {
        _pendingAttachment.value = null
    }

    fun attachDocument(uri: Uri) {
        viewModelScope.launch {
            val attachment = withContext(Dispatchers.IO) { readAttachment(uri) }
            if (attachment != null) {
                _pendingAttachment.value = attachment
            }
        }
    }

    private fun readAttachment(uri: Uri): ChatAttachment? = try {
        val resolver = appContext.contentResolver
        val mimeType = resolver.getType(uri) ?: "application/octet-stream"
        var displayName = "Attachment"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
            }
        }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val cappedBytes = if (bytes.size > MAX_ATTACHMENT_BYTES) bytes.copyOf(MAX_ATTACHMENT_BYTES) else bytes
        val isText = mimeType.startsWith("text/", ignoreCase = true) ||
            mimeType.contains("json", ignoreCase = true) ||
            mimeType.contains("xml", ignoreCase = true) ||
            mimeType.contains("csv", ignoreCase = true)
        ChatAttachment(
            uriString = uri.toString(),
            displayName = displayName,
            mimeType = mimeType,
            base64Data = if (!isText) Base64.encodeToString(cappedBytes, Base64.NO_WRAP) else null,
            textContent = if (isText) cappedBytes.toString(Charsets.UTF_8).take(12_000) else null
        )
    } catch (_: Exception) {
        null
    }

    fun openAiHub() {
        _isMenuOpen.value = false
        val current = _currentScreen.value
        if (current != VesperScreen.AiHub &&
            current != VesperScreen.AiProvider &&
            current != VesperScreen.VoiceStudio
        ) {
            returnScreenBeforeAiHub = current
        }
        _providerStatusMessage.value = null
        _currentScreen.value = VesperScreen.AiHub
    }

    fun openAiProvider() {
        _providerStatusMessage.value = null
        _currentScreen.value = VesperScreen.AiProvider
    }

    fun openVoiceStudio() {
        _currentScreen.value = VesperScreen.VoiceStudio
    }

    fun navigateBack() {
        when (_currentScreen.value) {
            VesperScreen.AiProvider, VesperScreen.VoiceStudio -> {
                voiceController.stopPreview()
                _currentScreen.value = VesperScreen.AiHub
            }
            VesperScreen.AiHub -> {
                _currentScreen.value = returnScreenBeforeAiHub
            }
            VesperScreen.ActiveVoice -> {
                endActiveVoiceSession()
            }
            VesperScreen.Chat -> {
                if (_isMenuOpen.value) _isMenuOpen.value = false
            }
            VesperScreen.Home -> {
                if (_isMenuOpen.value) _isMenuOpen.value = false
            }
        }
    }

    fun newChat() {
        cancelChatStreaming()
        _isMenuOpen.value = false
        _activeSessionId.value = null
        activeSessionStartedMs = 0L
        _messages.value = emptyList()
        _inputText.value = ""
        _pendingAttachment.value = null
        _currentScreen.value = VesperScreen.Home
    }

    fun openSession(record: SessionRecord) {
        cancelChatStreaming()
        _isMenuOpen.value = false
        _activeSessionId.value = record.id
        activeSessionStartedMs = record.timestampMs
        _messages.value = record.messages.map {
            ChatMessage(
                role = if (it.role == "user") ChatRole.USER else ChatRole.ASSISTANT,
                text = it.text,
                attachmentName = it.attachmentName
            )
        }
        _inputText.value = ""
        _pendingAttachment.value = null
        _currentScreen.value = VesperScreen.Chat
    }

    fun deleteSession(sessionId: String) {
        sessionRepository.deleteSession(sessionId)
        if (_activeSessionId.value == sessionId) {
            newChat()
        }
    }

    fun retryLastMessage() {
        if (_isChatStreaming.value) return
        val current = _messages.value
        val lastErrorIdx = current.indexOfLast { it.isError }
        if (lastErrorIdx == -1) return
        val lastUser = current.take(lastErrorIdx).lastOrNull { it.role == ChatRole.USER } ?: return
        val attachmentToReuse = if (lastUser.attachmentName != null &&
            lastSentAttachment?.displayName == lastUser.attachmentName
        ) lastSentAttachment else null

        val cleaned = current.toMutableList().apply {
            removeAt(lastErrorIdx)
            val userIdx = indexOfLast { it.id == lastUser.id }
            if (userIdx >= 0) removeAt(userIdx)
        }
        _messages.value = cleaned
        sendChatInternal(text = lastUser.text, attachment = attachmentToReuse)
    }

    fun sendMessage() {
        val text = _inputText.value.trim()
        val attachment = _pendingAttachment.value
        if ((text.isEmpty() && attachment == null) || _isChatStreaming.value) return
        _inputText.value = ""
        _pendingAttachment.value = null
        sendChatInternal(text = text, attachment = attachment)
    }

    private fun sendChatInternal(text: String, attachment: ChatAttachment?) {
        val cfg = config.value
        val isCustom = cfg.apiMode == ApiMode.CUSTOM
        val apiKey = if (isCustom) {
            configRepository.getCustomApiKey()
        } else {
            configRepository.getDirectApiKey(cfg.provider)
        }
        lastSentAttachment = attachment

        val preflightError = when {
            isCustom && cfg.customBaseUrl.isBlank() ->
                "Add your Custom API Base URL in Add Provider to start chatting."
            isCustom && cfg.customModelId.isBlank() ->
                "Enter or discover a Model ID in Add Provider to start chatting."
            !isCustom && apiKey.isBlank() ->
                "Add your ${cfg.provider.displayName} API key in AI Provider to start chatting."
            else -> null
        }

        if (preflightError != null) {
            val userMsg = ChatMessage(
                role = ChatRole.USER,
                text = text,
                attachmentName = attachment?.displayName,
                attachmentMimeType = attachment?.mimeType
            )
            val errMsg = ChatMessage(
                role = ChatRole.ASSISTANT,
                text = preflightError,
                isError = true
            )
            ensureSessionStarted()
            _messages.update { it + userMsg + errMsg }
            _currentScreen.value = VesperScreen.Chat
            return
        }

        ensureSessionStarted()
        val userMsg = ChatMessage(
            role = ChatRole.USER,
            text = text,
            attachmentName = attachment?.displayName,
            attachmentMimeType = attachment?.mimeType
        )
        val assistantMsgId = UUID.randomUUID().toString()
        val placeholderMsg = ChatMessage(
            id = assistantMsgId,
            role = ChatRole.ASSISTANT,
            text = "",
            isStreaming = true
        )

        val historySnapshot = _messages.value + userMsg
        _messages.update { it + userMsg + placeholderMsg }
        _isChatStreaming.value = true
        _currentScreen.value = VesperScreen.Chat

        val voice = VoiceRegistry.findById(cfg.selectedVoiceId)
        val persona = PersonaManager.findById(cfg.selectedPersonaId)
        val systemInstruction = PersonaManager.buildSystemInstruction(
            persona = persona,
            voice = voice,
            isVoiceMode = false
        )

        val streamTimeoutMs = if (isCustom) {
            (cfg.customTimeoutSeconds.coerceIn(
                AppConfig.MIN_CUSTOM_TIMEOUT_SEC,
                AppConfig.MAX_CUSTOM_TIMEOUT_SEC
            ) + 10) * 1000L
        } else {
            45_000L
        }

        chatJob?.cancel()
        chatJob = viewModelScope.launch {
            val buffer = StringBuilder()
            try {
                withTimeout(streamTimeoutMs) {
                    val replyFlow = if (isCustom) {
                        chatEngine.streamCustomReply(
                            baseUrl = cfg.customBaseUrl,
                            apiKey = apiKey,
                            modelId = cfg.customModelId,
                            protocol = cfg.customProtocol,
                            customHeaders = cfg.customHeaders,
                            timeoutSeconds = cfg.customTimeoutSeconds,
                            systemInstruction = systemInstruction,
                            history = historySnapshot,
                            attachment = attachment
                        )
                    } else {
                        chatEngine.streamReply(
                            provider = cfg.provider,
                            apiMode = cfg.apiMode,
                            customBaseUrl = cfg.customBaseUrl,
                            apiKey = apiKey,
                            model = cfg.activeChatModel,
                            fallbackModels = cfg.fallbackChatModels,
                            systemInstruction = systemInstruction,
                            history = historySnapshot,
                            attachment = attachment
                        )
                    }
                    replyFlow.collect { delta ->
                        buffer.append(delta)
                        val currentText = buffer.toString()
                        _messages.update { list ->
                            list.map {
                                if (it.id == assistantMsgId) it.copy(text = currentText, isStreaming = true)
                                else it
                            }
                        }
                    }
                }

                val finalText = buffer.toString().trim().ifEmpty { "No response received." }
                _messages.update { list ->
                    list.map {
                        if (it.id == assistantMsgId) it.copy(text = finalText, isStreaming = false)
                        else it
                    }
                }
                persistCurrentThread()
            } catch (_: TimeoutCancellationException) {
                chatEngine.cancelActive()
                _messages.update { list ->
                    list.map {
                        if (it.id == assistantMsgId) it.copy(
                            text = "Request timed out. Tap Retry to try again.",
                            isStreaming = false,
                            isError = true
                        ) else it
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "Unable to reach AI provider."
                _messages.update { list ->
                    list.map {
                        if (it.id == assistantMsgId) it.copy(
                            text = msg,
                            isStreaming = false,
                            isError = true
                        ) else it
                    }
                }
            } finally {
                _isChatStreaming.value = false
            }
        }
    }

    private fun cancelChatStreaming() {
        chatJob?.cancel()
        chatJob = null
        chatEngine.cancelActive()
        _isChatStreaming.value = false
    }

    fun startActiveVoiceSession() {
        cancelChatStreaming()
        _isMenuOpen.value = false
        val current = _currentScreen.value
        if (current != VesperScreen.ActiveVoice) {
            returnScreenBeforeVoice = if (_messages.value.isNotEmpty()) VesperScreen.Chat else VesperScreen.Home
        }
        _currentScreen.value = VesperScreen.ActiveVoice

        val contextSummary = _messages.value
            .filter { !it.isError && it.text.isNotBlank() }
            .takeLast(8)
            .joinToString("\n") {
                val speaker = if (it.role == ChatRole.USER) "User" else "Assistant"
                "$speaker: ${it.text.take(300)}"
            }
        voiceController.startSession(config = config.value, conversationContext = contextSummary)
    }

    fun retryActiveVoiceSession() {
        startActiveVoiceSession()
    }

    fun endActiveVoiceSession() {
        val (entries, _) = voiceController.endSession()
        if (entries.isNotEmpty()) {
            ensureSessionStarted()
            val mapped = entries.map {
                ChatMessage(
                    role = if (it.role == TranscriptRole.USER) ChatRole.USER else ChatRole.ASSISTANT,
                    text = it.text
                )
            }
            _messages.update { it + mapped }
            persistCurrentThread()
            _currentScreen.value = VesperScreen.Chat
        } else {
            _currentScreen.value = if (_messages.value.isNotEmpty()) VesperScreen.Chat else returnScreenBeforeVoice
        }
    }

    fun toggleMute() {
        voiceController.toggleMute()
    }

    fun setOutputVolume(volume: Float) {
        voiceController.setOutputVolume(volume)
    }

    fun setSpeechSpeed(speed: Float) {
        voiceController.setSpeechSpeed(speed)
    }

    fun selectVoice(voice: VoiceProfile) {
        configRepository.setSelectedVoice(voice.id)
    }

    fun previewVoice(voice: VoiceProfile) {
        voiceController.previewVoice(voice)
    }

    fun stopPreview() {
        voiceController.stopPreview()
    }

    fun detectModels(
        apiMode: ApiMode,
        provider: VoiceProvider,
        customBaseUrl: String,
        enteredApiKey: String
    ) {
        val keyToUse = enteredApiKey.trim().ifEmpty {
            configRepository.getApiKey(provider, apiMode)
        }
        if (keyToUse.isBlank()) {
            _providerStatusIsError.value = true
            _providerStatusMessage.value = "Enter an API key first to detect models."
            return
        }
        if (apiMode == ApiMode.CUSTOM && customBaseUrl.isBlank()) {
            _providerStatusIsError.value = true
            _providerStatusMessage.value = "Enter a Custom Base URL first."
            return
        }

        _isDetectingModels.value = true
        _providerStatusMessage.value = null

        viewModelScope.launch {
            when (val result = ModelDetector.detectModels(
                apiMode = apiMode,
                provider = provider,
                customBaseUrl = customBaseUrl,
                apiKey = keyToUse
            )) {
                is ModelDetectResult.Success -> {
                    configRepository.saveDetectedModels(provider, result.models)
                    _providerStatusIsError.value = false
                    _providerStatusMessage.value = if (result.models.isEmpty()) {
                        "Connected, using default model list."
                    } else {
                        "Detected ${result.models.size} models."
                    }
                }
                is ModelDetectResult.Failure -> {
                    _providerStatusIsError.value = true
                    _providerStatusMessage.value = result.message
                }
            }
            _isDetectingModels.value = false
        }
    }

    fun discoverCustomModels(
        baseUrl: String,
        enteredApiKey: String,
        protocol: CustomApiProtocol,
        headers: List<CustomHeader>,
        timeoutSec: Int
    ) {
        val cleanUrl = baseUrl.trim()
        if (cleanUrl.isBlank()) {
            _providerStatusIsError.value = true
            _providerStatusMessage.value = "Enter a Base URL first to discover models."
            return
        }
        val keyToUse = enteredApiKey.trim().ifEmpty {
            if (CustomApiProtocol.isLocalEndpoint(cleanUrl)) "" else configRepository.getCustomApiKey()
        }

        _isDetectingModels.value = true
        _providerStatusMessage.value = null

        viewModelScope.launch {
            when (val result = ModelDetector.discoverCustomModels(
                baseUrl = cleanUrl,
                apiKey = keyToUse,
                protocol = protocol,
                customHeaders = headers,
                timeoutSeconds = timeoutSec
            )) {
                is ModelDetectResult.Success -> {
                    configRepository.saveCustomDetectedModels(result.models)
                    _providerStatusIsError.value = false
                    val protoNote = result.resolvedProtocol?.label?.let { " • $it" }.orEmpty()
                    _providerStatusMessage.value = "Discovered ${result.models.size} models • ${result.latencyMs}ms$protoNote"
                }
                is ModelDetectResult.Failure -> {
                    _providerStatusIsError.value = true
                    _providerStatusMessage.value = result.message
                }
            }
            _isDetectingModels.value = false
        }
    }

    fun testCustomConnection(
        baseUrl: String,
        enteredApiKey: String,
        protocol: CustomApiProtocol,
        modelId: String,
        headers: List<CustomHeader>,
        timeoutSec: Int
    ) {
        val cleanUrl = baseUrl.trim()
        if (cleanUrl.isBlank()) {
            _providerStatusIsError.value = true
            _providerStatusMessage.value = "Enter a Base URL to test connection."
            return
        }
        val keyToUse = enteredApiKey.trim().ifEmpty {
            if (CustomApiProtocol.isLocalEndpoint(cleanUrl)) "" else configRepository.getCustomApiKey()
        }

        _isTestingConnection.value = true
        _providerStatusMessage.value = null

        viewModelScope.launch {
            when (val result = ModelDetector.testCustomConnection(
                baseUrl = cleanUrl,
                apiKey = keyToUse,
                protocol = protocol,
                modelId = modelId,
                customHeaders = headers,
                timeoutSeconds = timeoutSec
            )) {
                is ConnectionTestResult.Success -> {
                    _providerStatusIsError.value = false
                    val suffix = if (result.detail.isNotBlank()) " (${result.detail})" else ""
                    _providerStatusMessage.value = "Connected • ${result.latencyMs}ms$suffix"
                }
                is ConnectionTestResult.Failure -> {
                    _providerStatusIsError.value = true
                    _providerStatusMessage.value = result.message
                }
            }
            _isTestingConnection.value = false
        }
    }

    fun saveDirectConfig(
        provider: VoiceProvider,
        enteredApiKey: String,
        model: String,
        personaId: String
    ) {
        val effectiveKey = enteredApiKey.trim().ifEmpty {
            configRepository.getDirectApiKey(provider)
        }
        if (effectiveKey.isBlank()) {
            _providerStatusIsError.value = true
            _providerStatusMessage.value = "Enter your ${provider.displayName} API key."
            return
        }

        configRepository.saveDirectConfig(
            provider = provider,
            apiKey = enteredApiKey.trim(),
            model = model,
            personaId = personaId
        )
        _providerStatusIsError.value = false
        _providerStatusMessage.value = "Saved and ready."
    }

    fun saveCustomConfig(
        baseUrl: String,
        enteredApiKey: String,
        clearKeyIfBlank: Boolean,
        modelId: String,
        protocol: CustomApiProtocol,
        headers: List<CustomHeader>,
        timeoutSec: Int,
        voiceEndpointOverride: String
    ) {
        val cleanUrl = baseUrl.trim()
        if (cleanUrl.isBlank()) {
            _providerStatusIsError.value = true
            _providerStatusMessage.value = "Enter a Base URL."
            return
        }
        if (modelId.trim().isBlank()) {
            _providerStatusIsError.value = true
            _providerStatusMessage.value = "Enter or discover a Model ID."
            return
        }

        configRepository.saveCustomConfig(
            baseUrl = cleanUrl,
            apiKey = enteredApiKey.trim(),
            clearKeyIfBlank = clearKeyIfBlank,
            modelId = modelId.trim(),
            protocol = protocol,
            customHeaders = headers,
            timeoutSeconds = timeoutSec,
            voiceEndpointOverride = voiceEndpointOverride.trim()
        )
        _providerStatusIsError.value = false
        _providerStatusMessage.value = "Custom provider saved and active."
    }

    private fun ensureSessionStarted() {
        if (_activeSessionId.value == null) {
            _activeSessionId.value = UUID.randomUUID().toString()
            activeSessionStartedMs = System.currentTimeMillis()
        }
    }

    private fun persistCurrentThread() {
        val sessionId = _activeSessionId.value ?: return
        val nonEmpty = _messages.value.filter { !it.isError && (it.text.isNotBlank() || it.attachmentName != null) }
        if (nonEmpty.isEmpty()) return

        val cfg = config.value
        val voice = VoiceRegistry.findById(cfg.selectedVoiceId)
        val persona = PersonaManager.findById(cfg.selectedPersonaId)
        val firstUser = nonEmpty.firstOrNull { it.role == ChatRole.USER }?.text
        val startedMs = if (activeSessionStartedMs > 0L) activeSessionStartedMs else System.currentTimeMillis()
        val durationSec = ((System.currentTimeMillis() - startedMs) / 1000L).coerceAtLeast(1L)

        sessionRepository.saveSession(
            SessionRecord(
                id = sessionId,
                title = SessionRecord.deriveTitle(firstUser, persona.title),
                timestampMs = startedMs,
                durationSeconds = durationSec,
                voiceName = voice.name,
                personaTitle = persona.title,
                messages = nonEmpty.map {
                    SessionMessage(
                        role = if (it.role == ChatRole.USER) "user" else "assistant",
                        text = it.text.trim(),
                        attachmentName = it.attachmentName
                    )
                }
            )
        )
    }

    override fun onCleared() {
        super.onCleared()
        cancelChatStreaming()
        voiceController.release()
    }

    companion object {
        private const val MAX_ATTACHMENT_BYTES = 4 * 1024 * 1024
    }
}
