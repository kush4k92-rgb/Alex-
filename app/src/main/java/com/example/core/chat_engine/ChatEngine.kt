package com.example.core.chat_engine

import com.example.core.config.ApiMode
import com.example.core.config.AppConfig
import com.example.core.config.VoiceProvider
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
 * Multi-provider real-time SSE streaming chat client with:
 * - Strict 20s connect/read timeout so "Thinking..." never hangs indefinitely
 * - Auto-routing away from Live/Realtime-only WebSocket models
 * - Automatic single retry + fallback model on HTTP 503 ("high demand") or 429
 * - Image, PDF, and text attachment multimodal support
 */
class ChatEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val activeCall = AtomicReference<Call?>(null)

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
        attachment: ChatAttachment?
    ): Flow<String> = flow {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            throw IllegalStateException("Add your ${provider.displayName} API key in AI Provider first.")
        }

        // Guard against Live-only / Realtime-only model being passed to text/multimodal chat endpoint.
        val primaryModel = if (AppConfig.isVoiceOnlyModel(provider, model) || model.isBlank()) {
            provider.defaultChatModel
        } else {
            model
        }

        val candidates = buildList {
            add(primaryModel)
            // Retry primary once on 429/503, then try up to 2 healthy fallback models.
            fallbackModels.forEach { fb ->
                if (fb.isNotBlank() && !AppConfig.isVoiceOnlyModel(provider, fb) && fb !in this) {
                    add(fb)
                }
            }
        }

        var lastError: Exception? = null
        var emittedAnything = false

        outer@ for ((idx, candidateModel) in candidates.withIndex()) {
            val maxAttemptsForModel = if (idx == 0) 2 else 1
            for (attempt in 1..maxAttemptsForModel) {
                val request = buildRequest(
                    provider = provider,
                    apiMode = apiMode,
                    customBaseUrl = customBaseUrl,
                    apiKey = trimmedKey,
                    model = candidateModel,
                    systemInstruction = systemInstruction,
                    history = history,
                    attachment = attachment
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
                                401, 403 -> "Your ${provider.displayName} API key was rejected. Update it in AI Provider."
                                404 -> "Model '$candidateModel' was not found. Pick another model in AI Provider."
                                429 -> parsed ?: "High demand or rate limit reached (HTTP 429). Please retry."
                                503 -> parsed ?: "Service temporarily busy (HTTP 503). Please retry."
                                else -> parsed ?: "Request failed (HTTP $code)."
                            }
                            lastError = IllegalStateException(msg)
                            if (retryable && !emittedAnything) {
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

                        val body = response.body ?: throw IllegalStateException("Empty response from API.")
                        BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
                            var line: String?
                            while (reader.readLine().also { line = it } != null) {
                                val current = line ?: continue
                                if (!current.startsWith("data:")) continue
                                val payload = current.removePrefix("data:").trim()
                                if (payload.isEmpty() || payload == "[DONE]") continue

                                val delta = extractDelta(provider, payload)
                                if (!delta.isNullOrEmpty()) {
                                    emittedAnything = true
                                    emit(delta)
                                }
                            }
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

    private fun buildRequest(
        provider: VoiceProvider,
        apiMode: ApiMode,
        customBaseUrl: String,
        apiKey: String,
        model: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment?
    ): Request = when (provider) {
        VoiceProvider.GOOGLE_GEMINI -> buildGeminiRequest(
            apiMode = apiMode,
            customBaseUrl = customBaseUrl,
            apiKey = apiKey,
            model = model,
            systemInstruction = systemInstruction,
            history = history,
            attachment = attachment
        )
        VoiceProvider.OPENAI -> buildOpenAiCompatibleRequest(
            baseUrl = if (apiMode == ApiMode.CUSTOM && customBaseUrl.isNotBlank()) {
                customBaseUrl.trim().trimEnd('/')
            } else {
                "https://api.openai.com/v1"
            },
            apiKey = apiKey,
            model = model,
            systemInstruction = systemInstruction,
            history = history,
            attachment = attachment,
            includeOpenRouterHeaders = false
        )
        VoiceProvider.OPENROUTER -> buildOpenAiCompatibleRequest(
            baseUrl = if (apiMode == ApiMode.CUSTOM && customBaseUrl.isNotBlank()) {
                customBaseUrl.trim().trimEnd('/')
            } else {
                "https://openrouter.ai/api/v1"
            },
            apiKey = apiKey,
            model = model,
            systemInstruction = systemInstruction,
            history = history,
            attachment = attachment,
            includeOpenRouterHeaders = true
        )
        VoiceProvider.ANTHROPIC -> buildAnthropicRequest(
            apiMode = apiMode,
            customBaseUrl = customBaseUrl,
            apiKey = apiKey,
            model = model,
            systemInstruction = systemInstruction,
            history = history,
            attachment = attachment
        )
    }

    private fun buildGeminiRequest(
        apiMode: ApiMode,
        customBaseUrl: String,
        apiKey: String,
        model: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment?
    ): Request {
        val base = if (apiMode == ApiMode.CUSTOM && customBaseUrl.isNotBlank()) {
            customBaseUrl.trim().trimEnd('/').removeSuffix("/v1beta").removeSuffix("/v1")
        } else {
            "https://generativelanguage.googleapis.com"
        }
        val cleanModel = model.removePrefix("models/").ifBlank { VoiceProvider.GOOGLE_GEMINI.defaultChatModel }
        val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
        val url = "$base/v1beta/models/$cleanModel:streamGenerateContent?alt=sse&key=$encodedKey"

        val contents = JSONArray()
        val usableHistory = history.filter { !it.isError && (it.text.isNotBlank() || it.attachmentName != null) }
        usableHistory.forEachIndexed { index, msg ->
            val parts = JSONArray()
            val isLastUser = index == usableHistory.lastIndex && msg.role == ChatRole.USER
            if (isLastUser && attachment != null) {
                if (attachment.isImage && !attachment.base64Data.isNullOrBlank()) {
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
                } else if (attachment.base64Data != null && attachment.mimeType == "application/pdf") {
                    parts.put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject()
                                .put("mimeType", attachment.mimeType)
                                .put("data", attachment.base64Data)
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

        return Request.Builder()
            .url(url)
            .post(json.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    private fun buildOpenAiCompatibleRequest(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment?,
        includeOpenRouterHeaders: Boolean
    ): Request {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val normalizedBase = when {
            cleanBase.endsWith("/chat/completions") -> cleanBase
            cleanBase.endsWith("/v1") -> "$cleanBase/chat/completions"
            includeOpenRouterHeaders && cleanBase.contains("openrouter.ai") -> "$cleanBase/chat/completions"
            else -> "$cleanBase/v1/chat/completions"
        }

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
            .url(normalizedBase)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(json.toString().toRequestBody(JSON_MEDIA_TYPE))

        if (includeOpenRouterHeaders) {
            builder.addHeader("X-Title", "VESPER")
        }
        return builder.build()
    }

    private fun buildAnthropicRequest(
        apiMode: ApiMode,
        customBaseUrl: String,
        apiKey: String,
        model: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        attachment: ChatAttachment?
    ): Request {
        val base = if (apiMode == ApiMode.CUSTOM && customBaseUrl.isNotBlank()) {
            customBaseUrl.trim().trimEnd('/').removeSuffix("/v1")
        } else {
            "https://api.anthropic.com"
        }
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

        return Request.Builder()
            .url("$base/v1/messages")
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .post(json.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    private fun extractDelta(provider: VoiceProvider, jsonPayload: String): String? = try {
        val obj = JSONObject(jsonPayload)
        when (provider) {
            VoiceProvider.GOOGLE_GEMINI -> {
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
            VoiceProvider.OPENAI, VoiceProvider.OPENROUTER -> {
                obj.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("delta")
                    ?.optString("content")
                    ?.takeIf { it.isNotEmpty() }
            }
            VoiceProvider.ANTHROPIC -> {
                if (obj.optString("type") == "content_block_delta") {
                    obj.optJSONObject("delta")
                        ?.optString("text")
                        ?.takeIf { it.isNotEmpty() }
                } else null
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun parseErrorMessage(raw: String): String? = try {
        val obj = JSONObject(raw)
        obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            ?: obj.optString("message").takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
