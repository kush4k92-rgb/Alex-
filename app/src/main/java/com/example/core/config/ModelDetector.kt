package com.example.core.config

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed interface ModelDetectResult {
    data class Success(val models: List<String>, val latencyMs: Long) : ModelDetectResult
    data class Failure(val message: String) : ModelDetectResult
}

object ModelDetector {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun detectModels(
        apiMode: ApiMode,
        provider: VoiceProvider,
        customBaseUrl: String,
        apiKey: String
    ): ModelDetectResult = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return@withContext ModelDetectResult.Failure("Enter an API key first.")
        }
        val base = customBaseUrl.trim().trimEnd('/')
        if (apiMode == ApiMode.CUSTOM && (base.isEmpty() || !base.startsWith("https://"))) {
            return@withContext ModelDetectResult.Failure("Enter a valid https:// Base URL.")
        }

        val startedNs = System.nanoTime()
        try {
            val request = when {
                provider == VoiceProvider.GOOGLE_GEMINI && apiMode == ApiMode.DIRECT -> {
                    val encoded = URLEncoder.encode(trimmedKey, "UTF-8")
                    Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200&key=$encoded")
                        .get()
                        .build()
                }
                provider == VoiceProvider.GOOGLE_GEMINI && apiMode == ApiMode.CUSTOM -> {
                    val encoded = URLEncoder.encode(trimmedKey, "UTF-8")
                    val root = base.removeSuffix("/v1beta").removeSuffix("/v1")
                    Request.Builder()
                        .url("$root/v1beta/models?pageSize=200&key=$encoded")
                        .get()
                        .build()
                }
                provider == VoiceProvider.ANTHROPIC -> {
                    val root = if (apiMode == ApiMode.CUSTOM) base.removeSuffix("/v1") else "https://api.anthropic.com"
                    Request.Builder()
                        .url("$root/v1/models")
                        .addHeader("x-api-key", trimmedKey)
                        .addHeader("anthropic-version", "2023-06-01")
                        .get()
                        .build()
                }
                provider == VoiceProvider.OPENROUTER -> {
                    val root = if (apiMode == ApiMode.CUSTOM) normalizeOpenAiRoot(base) else "https://openrouter.ai/api/v1"
                    Request.Builder()
                        .url("$root/models")
                        .addHeader("Authorization", "Bearer $trimmedKey")
                        .get()
                        .build()
                }
                else -> {
                    val root = if (apiMode == ApiMode.CUSTOM) normalizeOpenAiRoot(base) else "https://api.openai.com/v1"
                    Request.Builder()
                        .url("$root/models")
                        .addHeader("Authorization", "Bearer $trimmedKey")
                        .get()
                        .build()
                }
            }

            client.newCall(request).execute().use { response ->
                val latencyMs = (System.nanoTime() - startedNs) / 1_000_000L
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val err = parseErrorMessage(body)
                    val msg = when (response.code) {
                        400, 401, 403 -> err ?: "API key rejected (HTTP ${response.code})."
                        404 -> err ?: "Models endpoint not found (HTTP 404)."
                        429 -> "Rate limit reached (HTTP 429). Try again shortly."
                        503 -> "Provider temporarily unavailable (HTTP 503)."
                        else -> err ?: "Failed to fetch models (HTTP ${response.code})."
                    }
                    return@withContext ModelDetectResult.Failure(msg)
                }

                val parsed = when (provider) {
                    VoiceProvider.GOOGLE_GEMINI -> parseGeminiModels(body)
                    VoiceProvider.OPENAI -> parseOpenAiModels(body)
                    VoiceProvider.ANTHROPIC -> parseGenericDataModels(body)
                    VoiceProvider.OPENROUTER -> parseGenericDataModels(body).take(80)
                }
                if (parsed.isEmpty()) {
                    return@withContext ModelDetectResult.Failure(
                        "Connected, but no compatible models were returned by the endpoint."
                    )
                }
                ModelDetectResult.Success(
                    models = parsed,
                    latencyMs = latencyMs
                )
            }
        } catch (e: Exception) {
            ModelDetectResult.Failure(e.localizedMessage ?: "Network unreachable. Check your connection.")
        }
    }

    private fun normalizeOpenAiRoot(base: String): String {
        val clean = base.trim().trimEnd('/')
        return if (clean.endsWith("/v1") || clean.endsWith("/v1beta")) clean else "$clean/v1"
    }

    private fun parseGeminiModels(json: String): List<String> = try {
        val arr = JSONObject(json).optJSONArray("models") ?: return emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").removePrefix("models/").trim()
                if (name.isEmpty()) continue
                val methods = obj.optJSONArray("supportedGenerationMethods")
                val hasBidi = methods != null && (0 until methods.length()).any {
                    methods.optString(it).equals("bidiGenerateContent", ignoreCase = true)
                }
                val hasGen = methods != null && (0 until methods.length()).any {
                    methods.optString(it).equals("generateContent", ignoreCase = true)
                }
                if (hasBidi || hasGen) {
                    add(name)
                }
            }
        }.distinct().sortedByDescending {
            when {
                it.contains("live") || it.contains("native-audio") -> 100
                it.contains("hydrogen") || it.contains("pro") -> 80
                it.contains("flash") -> 70
                else -> 30
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun parseOpenAiModels(json: String): List<String> = try {
        val arr = JSONObject(json).optJSONArray("data") ?: return emptyList()
        val filtered = buildList {
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optString("id").orEmpty().trim()
                if (id.isNotBlank()) add(id)
            }
        }.distinct()
        val preferred = filtered.filter { id ->
            val lower = id.lowercase()
            lower.contains("realtime") || lower.startsWith("gpt-") ||
                lower.startsWith("o1") || lower.startsWith("o3") || lower.startsWith("o4") ||
                lower.contains("gemini") || lower.contains("claude")
        }
        (preferred.ifEmpty { filtered }).sortedByDescending {
            when {
                it.contains("realtime", ignoreCase = true) -> 100
                it.contains("gpt-4.1", ignoreCase = true) || it.contains("gpt-5", ignoreCase = true) -> 80
                it.contains("mini", ignoreCase = true) -> 60
                else -> 20
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun parseGenericDataModels(json: String): List<String> = try {
        val arr = JSONObject(json).optJSONArray("data") ?: return emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optString("id").orEmpty().trim()
                if (id.isNotBlank()) add(id)
            }
        }.distinct()
    } catch (_: Exception) {
        emptyList()
    }

    private fun parseErrorMessage(json: String): String? = try {
        val obj = JSONObject(json)
        obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            ?: obj.optString("message").takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}
