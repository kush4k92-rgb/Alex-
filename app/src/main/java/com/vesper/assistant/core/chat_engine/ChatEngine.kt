package com.vesper.assistant.core.chat_engine

import com.vesper.assistant.core.config.ApiMode
import com.vesper.assistant.core.config.AppConfig
import com.vesper.assistant.core.config.CustomApiProtocol
import com.vesper.assistant.core.config.CustomHeader
import com.vesper.assistant.core.config.ProviderChainExhaustedException
import com.vesper.assistant.core.config.ProviderHttpException
import com.vesper.assistant.core.config.ProviderRouter
import com.vesper.assistant.core.config.SavedProviderProfile
import com.vesper.assistant.core.config.VoiceProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Multi-provider real-time SSE streaming chat client supporting:
 * - Direct API: Google Gemini, OpenAI, Anthropic, OpenRouter (with 429/503 retry + fallback routing)
 * - Custom API: OpenAI Compatible, Google Gemini, Anthropic Claude, Ollama (Local), Auto Detect
 *   with optional empty API keys, custom headers, configurable timeout (15–60s), multimodal image/text
 *   attachments, and automatic non-streaming JSON fallback.
 */
class ChatEngine {

    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val activeCall = AtomicReference<Call?>(null)

    private fun clientForTimeout(timeoutSeconds: Int): OkHttpClient {
        val clamped = timeoutSeconds.coerceIn(
            AppConfig.MIN_CUSTOM_TIMEOUT_SEC,
            AppConfig.MAX_CUSTOM_TIMEOUT_SEC
        )
        return baseClient.newBuilder()
            .connectTimeout(minOf(clamped, 20).toLong(), TimeUnit.SECONDS)
            .readTimeout(clamped.toLong(), TimeUnit.SECONDS)
            .writeTimeout(clamped.toLong(), TimeUnit.SECONDS)
            .build()
    }

    fun cancelActive() {
        activeCall.getAndSet(null)?.cancel()
    }

    fun streamReply(
        provider: VoiceProvider,
        apiMode: ApiMode,
        customBaseUrl: String,
        apiKey: String,
        model: String,
        fallbackModels: List<String> = emptyList(),
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment?,
        allowInternalRetry: Boolean = true
    ): Flow<String> = flow {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            throw ProviderHttpException(401, "Add your ${provider.displayName} API key in AI Provider first.")
        }

        val primaryModel = if (AppConfig.isVoiceOnlyModel(provider, model) || model.isBlank()) {
            provider.defaultChatModel
        } else {
            model
        }

        val candidates = buildList {
            add(primaryModel)
            fallbackModels.forEach { fb ->
                if (fb.isNotBlank() && !AppConfig.isVoiceOnlyModel(provider, fb) && fb !in this) {
                    add(fb)
                }
            }
        }

        val protocol = when (provider) {
            VoiceProvider.GOOGLE_GEMINI -> CustomApiProtocol.GOOGLE_GEMINI
            VoiceProvider.ANTHROPIC -> CustomApiProtocol.ANTHROPIC_CLAUDE
            VoiceProvider.OPENAI, VoiceProvider.OPENROUTER -> CustomApiProtocol.OPENAI_COMPATIBLE
        }

        val baseUrl = when (provider) {
            VoiceProvider.GOOGLE_GEMINI -> if (apiMode == ApiMode.CUSTOM && customBaseUrl.isNotBlank()) customBaseUrl else "https://generativelanguage.googleapis.com"
            VoiceProvider.OPENAI -> if (apiMode == ApiMode.CUSTOM && customBaseUrl.isNotBlank()) customBaseUrl else "https://api.openai.com/v1"
            VoiceProvider.OPENROUTER -> if (apiMode == ApiMode.CUSTOM && customBaseUrl.isNotBlank()) customBaseUrl else "https://openrouter.ai/api/v1"
            VoiceProvider.ANTHROPIC -> if (apiMode == ApiMode.CUSTOM && customBaseUrl.isNotBlank()) customBaseUrl else "https://api.anthropic.com"
        }

        val headers = if (provider == VoiceProvider.OPENROUTER) {
            listOf(CustomHeader("X-Title", "VESPER"))
        } else {
            emptyList()
        }

        val client = clientForTimeout(20)
        var lastError: Exception? = null
        var emittedAnything = false

        outer@ for ((idx, candidateModel) in candidates.withIndex()) {
            val maxAttemptsForModel = if (idx == 0 && allowInternalRetry) 2 else 1
            for (attempt in 1..maxAttemptsForModel) {
                val request = buildProtocolRequest(
                    protocol = protocol,
                    baseUrl = baseUrl,
                    apiKey = trimmedKey,
                    model = candidateModel,
                    systemInstruction = systemInstruction,
                    history = history,
                    attachment = attachment,
                    customHeaders = headers
                )

                cancelActive()
                val call = client.newCall(request)
                activeCall.set(call)

                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            val code = response.code
                            val errorBody = response.body?.string().orEmpty()
                            val parsed = parseErrorMessage(errorBody)
                            val retryable = code == 429 || code == 503 || code == 500 || code == 502 || code == 504
                            val msg = when (code) {
                                401, 403 -> "Your ${provider.displayName} API key was rejected (HTTP $code)."
                                402 -> parsed ?: "Quota or balance exhausted (HTTP 402)."
                                404 -> "Model '$candidateModel' was not found (HTTP 404)."
                                429 -> parsed ?: "High demand or rate limit reached (HTTP 429). Please retry."
                                503 -> parsed ?: "Service temporarily busy (HTTP 503). Please retry."
                                else -> parsed ?: "Request failed (HTTP $code)."
                            }
                            lastError = ProviderHttpException(code, msg)
                            if (allowInternalRetry && retryable && !emittedAnything) {
                                if (attempt < maxAttemptsForModel) {
                                    delay(750)
                                    continue
                                } else {
                                    continue@outer
                                }
                            } else {
                                throw lastError!!
                            }
                        }

                        readResponseBody(protocol, response.header("Content-Type").orEmpty(), response.body?.byteStream()) { chunk ->
                            emittedAnything = true
                            emit(chunk)
                        }
                        return@flow
                    }
                } catch (e: SocketTimeoutException) {
                    lastError = IllegalStateException("Request timed out after 20 seconds. Tap Retry to try again.")
                    if (!emittedAnything && attempt < maxAttemptsForModel) {
                        delay(500)
                        continue
                    }
                    throw lastError!!
                } catch (e: Exception) {
                    if (call.isCanceled()) throw e
                    lastError = e
                    if (emittedAnything) throw e
                    if (attempt < maxAttemptsForModel) {
                        delay(600)
                        continue
                    }
                    if (idx == candidates.lastIndex) throw e
                } finally {
                    activeCall.compareAndSet(call, null)
                }
            }
        }

        throw (lastError ?: IllegalStateException("Unable to reach ${provider.displayName}. Please retry."))
    }.flowOn(Dispatchers.IO)

    /**
     * Universal streaming chat client for Custom API / Third-Party providers:
     * OpenRouter, Groq, DeepSeek, Together, Fireworks, xAI, Mistral, Perplexity, LM Studio, Ollama, Gemini & Anthropic proxies.
     * Supports empty API keys, custom headers, configurable timeouts, and non-streaming JSON fallback.
     */
    fun streamCustomReply(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        protocol: CustomApiProtocol,
        customHeaders: List<CustomHeader>,
        timeoutSeconds: Int,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment? = null,
        allowInternalRetry: Boolean = true
    ): Flow<String> = flow {
        val cleanBase = CustomApiProtocol.normalizeBaseUrl(baseUrl)
        if (cleanBase.isEmpty()) {
            throw IllegalStateException("Configure your Base URL in AI Provider.")
        }
        val cleanModel = modelId.trim()
        if (cleanModel.isEmpty()) {
            throw IllegalStateException("Enter or discover a Model ID in AI Provider.")
        }

        val resolvedProtocol = CustomApiProtocol.resolve(protocol, cleanBase)
        val clampedTimeout = timeoutSeconds.coerceIn(
            AppConfig.MIN_CUSTOM_TIMEOUT_SEC,
            AppConfig.MAX_CUSTOM_TIMEOUT_SEC
        )
        val client = clientForTimeout(clampedTimeout)
        val request = buildProtocolRequest(
            protocol = resolvedProtocol,
            baseUrl = cleanBase,
            apiKey = apiKey.trim(),
            model = cleanModel,
            systemInstruction = systemInstruction,
            history = history,
            attachment = attachment,
            customHeaders = customHeaders
        )

        var lastError: Exception? = null
        var emittedAnything = false
        val maxAttempts = if (allowInternalRetry) 2 else 1
        for (attempt in 1..maxAttempts) {
            cancelActive()
            val call = client.newCall(request)
            activeCall.set(call)
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val code = response.code
                        val errorBody = response.body?.string().orEmpty()
                        val parsed = parseErrorMessage(errorBody)
                        val msg = when (code) {
                            401, 403 -> parsed ?: "Authentication rejected (HTTP $code). Check your API Key."
                            402 -> parsed ?: "Quota or balance exhausted (HTTP 402)."
                            404 -> parsed ?: "Endpoint or model '$cleanModel' not found (HTTP 404)."
                            429 -> parsed ?: "Rate limit reached (HTTP 429). Please retry."
                            503 -> parsed ?: "Provider temporarily busy (HTTP 503). Please retry."
                            else -> parsed ?: "Request failed (HTTP $code)."
                        }
                        lastError = ProviderHttpException(code, msg)
                        if (allowInternalRetry && (code == 429 || code == 503) && attempt == 1 && !emittedAnything) {
                            delay(700)
                            continue
                        }
                        throw lastError!!
                    }

                    readResponseBody(
                        protocol = resolvedProtocol,
                        contentType = response.header("Content-Type").orEmpty(),
                        byteStream = response.body?.byteStream()
                    ) { chunk ->
                        emittedAnything = true
                        emit(chunk)
                    }
                    return@flow
                }
            } catch (e: SocketTimeoutException) {
                lastError = IllegalStateException("Request timed out after ${clampedTimeout}s. Tap Retry to try again.")
                if (allowInternalRetry && !emittedAnything && attempt == 1) {
                    delay(400)
                    continue
                }
                throw lastError!!
            } catch (e: Exception) {
                if (call.isCanceled()) throw e
                throw e
            } finally {
                activeCall.compareAndSet(call, null)
            }
        }
        throw (lastError ?: IllegalStateException("Unable to reach Custom API endpoint."))
    }.flowOn(Dispatchers.IO)

    /**
     * Seamless multi-provider priority failover streaming flow.
     * Tries candidates strictly in order (Priority 1 -> Priority 2 -> Priority 3 -> unpinned fallbacks).
     * Marks exhausted/failing providers on a 2-minute cooldown inside [router] and immediately
     * continues the exact same conversation request on the next priority provider.
     */
    fun streamWithFailover(
        router: ProviderRouter,
        candidates: List<SavedProviderProfile>,
        resolveApiKey: (SavedProviderProfile) -> String,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment? = null,
        onProviderSwitched: (profile: SavedProviderProfile, isFailover: Boolean) -> Unit = { _, _ -> }
    ): Flow<String> = flow {
        if (candidates.isEmpty()) {
            throw ProviderChainExhaustedException("Add and enable at least one provider in AI Provider to start chatting.")
        }

        var lastError: Throwable? = null
        val hasMultiple = candidates.size > 1
        var attemptedAny = false

        for ((index, profile) in candidates.withIndex()) {
            val apiKey = resolveApiKey(profile)
            val isFailover = index > 0 && attemptedAny
            if (isFailover) {
                onProviderSwitched(profile, true)
            }
            attemptedAny = true
            var emittedFromThisProvider = false

            try {
                val flowForProfile = if (profile.apiMode == ApiMode.CUSTOM) {
                    streamCustomReply(
                        baseUrl = profile.baseUrl,
                        apiKey = apiKey,
                        modelId = profile.modelId,
                        protocol = profile.protocol,
                        customHeaders = profile.customHeaders,
                        timeoutSeconds = profile.timeoutSeconds,
                        systemInstruction = systemInstruction,
                        history = history,
                        attachment = attachment,
                        allowInternalRetry = !hasMultiple
                    )
                } else {
                    streamReply(
                        provider = profile.directProvider,
                        apiMode = ApiMode.DIRECT,
                        customBaseUrl = "",
                        apiKey = apiKey,
                        model = profile.resolveChatModel(),
                        fallbackModels = emptyList(),
                        systemInstruction = systemInstruction,
                        history = history,
                        attachment = attachment,
                        allowInternalRetry = !hasMultiple
                    )
                }

                flowForProfile.collect { delta ->
                    emittedFromThisProvider = true
                    emit(delta)
                }
                router.clearCooldown(profile.id)
                return@flow
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                val shouldFailover = !emittedFromThisProvider &&
                    hasMultiple &&
                    index < candidates.lastIndex &&
                    ProviderRouter.isFailoverError(e)

                if (ProviderRouter.isFailoverError(e)) {
                    router.markExhausted(profile.id, e.message.orEmpty())
                }

                if (shouldFailover) {
                    continue
                } else {
                    throw e
                }
            }
        }

        throw ProviderChainExhaustedException(
            message = lastError?.message?.takeIf { it.isNotBlank() }
                ?: "All enabled providers are temporarily unavailable.",
            lastCause = lastError
        )
    }.flowOn(Dispatchers.IO)

    private suspend fun readResponseBody(
        protocol: CustomApiProtocol,
        contentType: String,
        byteStream: java.io.InputStream?,
        onChunk: suspend (String) -> Unit
    ) {
        val stream = byteStream ?: throw IllegalStateException("Empty response from API.")
        val isExplicitJson = contentType.contains("application/json", ignoreCase = true) &&
            !contentType.contains("text/event-stream", ignoreCase = true)

        if (isExplicitJson && protocol != CustomApiProtocol.OLLAMA_LOCAL) {
            val fullText = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val text = extractNonStreamingText(protocol, fullText)
            if (text.isNotEmpty()) {
                onChunk(text)
            } else {
                val err = parseErrorMessage(fullText)
                if (!err.isNullOrBlank()) throw IllegalStateException(err)
            }
            return
        }

        // Streaming reader supporting SSE ("data: ...") AND Ollama NDJSON lines + raw JSON fallback
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            val rawFallback = StringBuilder()
            var emitted = false
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val current = line ?: continue
                val trimmed = current.trim()
                if (trimmed.isEmpty()) continue

                if (protocol == CustomApiProtocol.OLLAMA_LOCAL && !trimmed.startsWith("data:")) {
                    val delta = extractOllamaDelta(trimmed)
                    if (!delta.isNullOrEmpty()) {
                        emitted = true
                        onChunk(delta)
                    }
                    continue
                }

                if (trimmed.startsWith("data:")) {
                    val payload = trimmed.removePrefix("data:").trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue
                    val delta = extractSseDelta(protocol, payload)
                    if (!delta.isNullOrEmpty()) {
                        emitted = true
                        onChunk(delta)
                    }
                } else if (!emitted) {
                    rawFallback.append(current)
                }
            }

            if (!emitted && rawFallback.isNotEmpty()) {
                val fallbackText = extractNonStreamingText(protocol, rawFallback.toString())
                if (fallbackText.isNotEmpty()) onChunk(fallbackText)
            }
        }
    }

    private fun buildProtocolRequest(
        protocol: CustomApiProtocol,
        baseUrl: String,
        apiKey: String,
        model: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment?,
        customHeaders: List<CustomHeader>
    ): Request = when (protocol) {
        CustomApiProtocol.GOOGLE_GEMINI -> buildGeminiRequest(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemInstruction = systemInstruction,
            history = history,
            attachment = attachment,
            customHeaders = customHeaders
        )
        CustomApiProtocol.ANTHROPIC_CLAUDE -> buildAnthropicRequest(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemInstruction = systemInstruction,
            history = history,
            attachment = attachment,
            customHeaders = customHeaders
        )
        CustomApiProtocol.OLLAMA_LOCAL -> buildOllamaRequest(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemInstruction = systemInstruction,
            history = history,
            attachment = attachment,
            customHeaders = customHeaders
        )
        CustomApiProtocol.OPENAI_COMPATIBLE, CustomApiProtocol.AUTO_DETECT -> buildOpenAiCompatibleRequest(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemInstruction = systemInstruction,
            history = history,
            attachment = attachment,
            customHeaders = customHeaders
        )
    }

    private fun buildGeminiRequest(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment?,
        customHeaders: List<CustomHeader>
    ): Request {
        val root = CustomApiProtocol.normalizeBaseUrl(baseUrl).removeSuffix("/v1beta").removeSuffix("/v1")
        val cleanModel = model.removePrefix("models/").ifBlank { VoiceProvider.GOOGLE_GEMINI.defaultChatModel }
        val keySuffix = if (apiKey.isNotEmpty()) "&key=${URLEncoder.encode(apiKey, "UTF-8")}" else ""
        val url = "$root/v1beta/models/$cleanModel:streamGenerateContent?alt=sse$keySuffix"

        val contents = JSONArray()
        val usableHistory = history.filter { !it.isError && (it.text.isNotBlank() || it.attachmentName != null) }
        usableHistory.forEachIndexed { index, msg ->
            val parts = JSONArray()
            val isLastUser = index == usableHistory.lastIndex && msg.role == ChatRole.USER
            if (isLastUser && attachment != null) {
                if ((attachment.isImage || attachment.mimeType == "application/pdf") && !attachment.base64Data.isNullOrBlank()) {
                    parts.put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject()
                                .put("mimeType", attachment.mimeType)
                                .put("data", attachment.base64Data)
                        )
                    )
                } else if (!attachment.textContent.isNullOrBlank()) {
                    parts.put(
                        JSONObject().put(
                            "text",
                            "[Attached file: ${attachment.displayName}]\n${attachment.textContent}"
                        )
                    )
                }
            }
            if (msg.text.isNotBlank()) {
                parts.put(JSONObject().put("text", msg.text))
            }
            if (parts.length() > 0) {
                contents.put(
                    JSONObject()
                        .put("role", if (msg.role == ChatRole.USER) "user" else "model")
                        .put("parts", parts)
                )
            }
        }

        val json = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction))))
            put("contents", contents)
            put("generationConfig", JSONObject().put("temperature", 0.7))
        }

        return applyCustomHeaders(
            Request.Builder().url(url).post(json.toString().toRequestBody(JSON_MEDIA_TYPE)),
            customHeaders
        ).build()
    }

    private fun buildOpenAiCompatibleRequest(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment?,
        customHeaders: List<CustomHeader>
    ): Request {
        val v1Root = CustomApiProtocol.openAiV1Root(baseUrl)
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemInstruction))

        val usableHistory = history.filter { !it.isError && (it.text.isNotBlank() || it.attachmentName != null) }
        usableHistory.forEachIndexed { index, msg ->
            val role = if (msg.role == ChatRole.USER) "user" else "assistant"
            val isLastUser = index == usableHistory.lastIndex && msg.role == ChatRole.USER
            if (isLastUser && attachment != null && attachment.isImage && !attachment.base64Data.isNullOrBlank()) {
                val contentArr = JSONArray()
                if (msg.text.isNotBlank()) {
                    contentArr.put(JSONObject().put("type", "text").put("text", msg.text))
                }
                contentArr.put(
                    JSONObject()
                        .put("type", "image_url")
                        .put(
                            "image_url",
                            JSONObject().put("url", "data:${attachment.mimeType};base64,${attachment.base64Data}")
                        )
                )
                messages.put(JSONObject().put("role", role).put("content", contentArr))
            } else {
                val text = buildString {
                    if (isLastUser && attachment != null && !attachment.textContent.isNullOrBlank()) {
                        append("[Attached file: ").append(attachment.displayName).append("]\n")
                        append(attachment.textContent).append("\n\n")
                    }
                    append(msg.text)
                }.trim()
                if (text.isNotEmpty()) {
                    messages.put(JSONObject().put("role", role).put("content", text))
                }
            }
        }

        val json = JSONObject().apply {
            put("model", model)
            put("stream", true)
            put("messages", messages)
        }

        val builder = Request.Builder()
            .url("$v1Root/chat/completions")
            .post(json.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (apiKey.isNotEmpty()) {
            builder.addHeader("Authorization", "Bearer $apiKey")
        }
        return applyCustomHeaders(builder, customHeaders).build()
    }

    private fun buildAnthropicRequest(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment?,
        customHeaders: List<CustomHeader>
    ): Request {
        val root = CustomApiProtocol.normalizeBaseUrl(baseUrl).removeSuffix("/v1")
        val messages = JSONArray()
        val usableHistory = history.filter { !it.isError && (it.text.isNotBlank() || it.attachmentName != null) }
        usableHistory.forEachIndexed { index, msg ->
            val role = if (msg.role == ChatRole.USER) "user" else "assistant"
            val isLastUser = index == usableHistory.lastIndex && msg.role == ChatRole.USER
            if (isLastUser && attachment != null && attachment.isImage && !attachment.base64Data.isNullOrBlank()) {
                val contentArr = JSONArray().put(
                    JSONObject()
                        .put("type", "image")
                        .put(
                            "source",
                            JSONObject()
                                .put("type", "base64")
                                .put("media_type", attachment.mimeType)
                                .put("data", attachment.base64Data)
                        )
                )
                if (msg.text.isNotBlank()) {
                    contentArr.put(JSONObject().put("type", "text").put("text", msg.text))
                }
                messages.put(JSONObject().put("role", role).put("content", contentArr))
            } else {
                val text = buildString {
                    if (isLastUser && attachment != null && !attachment.textContent.isNullOrBlank()) {
                        append("[Attached file: ").append(attachment.displayName).append("]\n")
                        append(attachment.textContent).append("\n\n")
                    }
                    append(msg.text)
                }.trim()
                if (text.isNotEmpty()) {
                    messages.put(JSONObject().put("role", role).put("content", text))
                }
            }
        }

        val json = JSONObject().apply {
            put("model", model.ifBlank { VoiceProvider.ANTHROPIC.defaultChatModel })
            put("max_tokens", 2048)
            put("stream", true)
            put("system", systemInstruction)
            put("messages", messages)
        }

        val builder = Request.Builder()
            .url("$root/v1/messages")
            .addHeader("anthropic-version", "2023-06-01")
            .post(json.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (apiKey.isNotEmpty()) {
            builder.addHeader("x-api-key", apiKey)
        }
        return applyCustomHeaders(builder, customHeaders).build()
    }

    private fun buildOllamaRequest(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment?,
        customHeaders: List<CustomHeader>
    ): Request {
        val root = CustomApiProtocol.ollamaRoot(baseUrl)
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemInstruction))

        val usableHistory = history.filter { !it.isError && (it.text.isNotBlank() || it.attachmentName != null) }
        usableHistory.forEachIndexed { index, msg ->
            val role = if (msg.role == ChatRole.USER) "user" else "assistant"
            val isLastUser = index == usableHistory.lastIndex && msg.role == ChatRole.USER
            val text = buildString {
                if (isLastUser && attachment != null && !attachment.textContent.isNullOrBlank()) {
                    append("[Attached file: ").append(attachment.displayName).append("]\n")
                    append(attachment.textContent).append("\n\n")
                }
                append(msg.text)
            }.trim()

            val obj = JSONObject().put("role", role).put("content", text)
            if (isLastUser && attachment != null && attachment.isImage && !attachment.base64Data.isNullOrBlank()) {
                obj.put("images", JSONArray().put(attachment.base64Data))
            }
            messages.put(obj)
        }

        val json = JSONObject().apply {
            put("model", model)
            put("stream", true)
            put("messages", messages)
        }

        val builder = Request.Builder()
            .url("$root/api/chat")
            .post(json.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (apiKey.isNotEmpty()) {
            builder.addHeader("Authorization", "Bearer $apiKey")
        }
        return applyCustomHeaders(builder, customHeaders).build()
    }

    private fun applyCustomHeaders(
        builder: Request.Builder,
        headers: List<CustomHeader>
    ): Request.Builder {
        headers.forEach { h ->
            val k = h.key.trim()
            val v = h.value.trim()
            if (k.isNotEmpty() && v.isNotEmpty()) {
                builder.header(k, v)
            }
        }
        return builder
    }

    private fun extractOllamaDelta(jsonLine: String): String? = try {
        val obj = JSONObject(jsonLine)
        obj.optJSONObject("message")?.optString("content")?.takeIf { it.isNotEmpty() }
            ?: obj.optString("response").takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    private fun extractSseDelta(protocol: CustomApiProtocol, jsonPayload: String): String? = try {
        val obj = JSONObject(jsonPayload)
        when (protocol) {
            CustomApiProtocol.GOOGLE_GEMINI -> {
                val parts = obj.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                if (parts != null) {
                    buildString {
                        for (i in 0 until parts.length()) {
                            val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                            if (t.isNotEmpty()) append(t)
                        }
                    }.takeIf { it.isNotEmpty() }
                } else null
            }
            CustomApiProtocol.ANTHROPIC_CLAUDE -> {
                if (obj.optString("type") == "content_block_delta") {
                    obj.optJSONObject("delta")?.optString("text")?.takeIf { it.isNotEmpty() }
                } else null
            }
            CustomApiProtocol.OLLAMA_LOCAL -> extractOllamaDelta(jsonPayload)
            CustomApiProtocol.OPENAI_COMPATIBLE, CustomApiProtocol.AUTO_DETECT -> {
                obj.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("delta")
                    ?.optString("content")
                    ?.takeIf { it.isNotEmpty() }
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun extractNonStreamingText(protocol: CustomApiProtocol, rawJson: String): String = try {
        val obj = JSONObject(rawJson)
        when (protocol) {
            CustomApiProtocol.GOOGLE_GEMINI -> {
                val parts = obj.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                buildString {
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            append(parts.optJSONObject(i)?.optString("text").orEmpty())
                        }
                    }
                }
            }
            CustomApiProtocol.ANTHROPIC_CLAUDE -> {
                val content = obj.optJSONArray("content")
                buildString {
                    if (content != null) {
                        for (i in 0 until content.length()) {
                            append(content.optJSONObject(i)?.optString("text").orEmpty())
                        }
                    }
                }
            }
            CustomApiProtocol.OLLAMA_LOCAL -> extractOllamaDelta(rawJson).orEmpty()
            CustomApiProtocol.OPENAI_COMPATIBLE, CustomApiProtocol.AUTO_DETECT -> {
                obj.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
            }
        }
    } catch (_: Exception) {
        ""
    }

    private fun parseErrorMessage(raw: String): String? = try {
        val obj = JSONObject(raw)
        obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            ?: obj.optString("message").takeIf { it.isNotBlank() }
            ?: obj.optString("error").takeIf { it.isNotBlank() && !it.startsWith("{") }
    } catch (_: Exception) {
        null
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
