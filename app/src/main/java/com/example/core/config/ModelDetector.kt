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
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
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
                provider == VoiceProvider.GOOGLE_GEMINI -> {
                    val encoded = URLEncoder.encode(trimmedKey, "UTF-8")
                    val root = if (apiMode == ApiMode.CUSTOM) base else "https://generativelanguage.googleapis.com"
                    Request.Builder().url("$root/v1beta/models?pageSize=100&key=$encoded").get().build()
                }
                provider == VoiceProvider.ANTHROPIC -> {
                    val root = if (apiMode == ApiMode.CUSTOM) base else "https://api.anthropic.com"
                    Request.Builder()
                        .url("$root/v1/models")
                        .addHeader("x-api-key", trimmedKey)
                        .addHeader("anthropic-version", "2023-06-01")
                        .get()
                        .build()
                }
                provider == VoiceProvider.OPENROUTER -> {
                    val root = if (apiMode == ApiMode.CUSTOM) base else "https://openrouter.ai/api/v1"
                    Request.Builder()
                        .url("$root/models")
                        .addHeader("Authorization", "Bearer $trimmedKey")
                        .get()
                        .build()
                }
                else -> {
                    val root = if (apiMode == ApiMode.CUSTOM) base else "https://api.openai.com/v1"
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
                        404 -> "Models endpoint not found (HTTP 404)."
                        429 -> "Rate limit reached. Try again shortly."
                        else -> err ?: "Connection failed (HTTP ${response.code})."
                    }
                    return@withContext ModelDetectResult.Failure(msg)
                }

                val parsed = when (provider) {
                    VoiceProvider.GOOGLE_GEMINI -> parseGeminiModels(body)
                    VoiceProvider.OPENAI -> parseOpenAiModels(body)
                    VoiceProvider.ANTHROPIC -> parseGenericDataModels(body)
                    VoiceProvider.OPENROUTER -> parseGenericDataModels(body).take(40)
                }
                ModelDetectResult.Success(
                    models = parsed.ifEmpty { provider.defaultModels },
                    latencyMs = latencyMs
                )
            }
        } catch (e: Exception) {
            ModelDetectResult.Failure(e.localizedMessage ?: "Network unreachable.")
        }
    }

    private fun parseGeminiModels(json: String): List<String> = try {
        val arr = JSONObject(json).optJSONArray("models") ?: return emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").removePrefix("models/")
                val methods = obj.optJSONArray("supportedGenerationMethods")
                val hasBidi = methods != null && (0 until methods.length()).any {
                    methods.optString(it).equals("bidiGenerateContent", ignoreCase = true)
                }
                val hasGen = methods != null && (0 until methods.length()).any {
                    methods.optString(it).equals("generateContent", ignoreCase = true)
                }
                if (hasBidi || (hasGen && name.startsWith("gemini-"))) add(name)
            }
        }.distinct().sortedByDescending {
            when {
                it == "gemini-live-1" -> 100
                it == "gemini-4-hydrogen" -> 95
                it.contains("live") -> 90
                it.contains("flash") -> 70
                else -> 20
            }
        }.take(30)
    } catch (_: Exception) {
        emptyList()
    }

    private fun parseOpenAiModels(json: String): List<String> = try {
        val arr = JSONObject(json).optJSONArray("data") ?: return emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                if (id.contains("realtime", ignoreCase = true) ||
                    id.startsWith("gpt-4") ||
                    id.startsWith("gpt-5")
                ) {
                    add(id)
                }
            }
        }.distinct().sortedByDescending {
            when {
                it == "gpt-realtime" -> 100
                it.contains("realtime") -> 90
                it.contains("mini") -> 60
                else -> 30
            }
        }.take(30)
    } catch (_: Exception) {
        emptyList()
    }

    private fun parseGenericDataModels(json: String): List<String> = try {
        val arr = JSONObject(json).optJSONArray("data") ?: return emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                if (id.isNotBlank()) add(id)
            }
        }.distinct()
    } catch (_: Exception) {
        emptyList()
    }

    private fun parseErrorMessage(json: String): String? = try {
        JSONObject(json).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}
