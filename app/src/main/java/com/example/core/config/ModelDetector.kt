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

/**
 * Queries Direct or Custom API endpoints to automatically discover and validate
 * real-time voice models for the configured API key.
 */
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
        val normalizedBase = customBaseUrl.trim().trimEnd('/')
        if (apiMode == ApiMode.CUSTOM && (normalizedBase.isEmpty() || !normalizedBase.startsWith("https://"))) {
            return@withContext ModelDetectResult.Failure("Enter a valid https:// Base URL for Custom API.")
        }

        val startedNs = System.nanoTime()
        try {
            val request = when {
                apiMode == ApiMode.CUSTOM && provider == VoiceProvider.GOOGLE_GEMINI -> {
                    val encoded = URLEncoder.encode(trimmedKey, "UTF-8")
                    Request.Builder()
                        .url("$normalizedBase/v1beta/models?pageSize=100&key=$encoded")
                        .get()
                        .build()
                }
                apiMode == ApiMode.CUSTOM -> {
                    Request.Builder()
                        .url("$normalizedBase/models")
                        .addHeader("Authorization", "Bearer $trimmedKey")
                        .get()
                        .build()
                }
                provider == VoiceProvider.GOOGLE_GEMINI -> {
                    val encoded = URLEncoder.encode(trimmedKey, "UTF-8")
                    Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100&key=$encoded")
                        .get()
                        .build()
                }
                else -> {
                    Request.Builder()
                        .url("https://api.openai.com/v1/models")
                        .addHeader("Authorization", "Bearer $trimmedKey")
                        .get()
                        .build()
                }
            }

            client.newCall(request).execute().use { response ->
                val latencyMs = (System.nanoTime() - startedNs) / 1_000_000L
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val serverMsg = parseErrorMessage(body)
                    val msg = when (response.code) {
                        400, 401, 403 -> serverMsg ?: "API key rejected (HTTP ${response.code})."
                        404 -> "Models endpoint not found (HTTP 404)."
                        429 -> "Rate limit reached. Try again shortly."
                        else -> serverMsg ?: "Connection failed (HTTP ${response.code})."
                    }
                    return@withContext ModelDetectResult.Failure(msg)
                }

                val filtered = when (provider) {
                    VoiceProvider.GOOGLE_GEMINI -> parseGeminiLiveModels(body)
                    VoiceProvider.OPENAI -> parseOpenAiRealtimeModels(body)
                }
                val finalModels = filtered.ifEmpty { provider.defaultModels }
                ModelDetectResult.Success(models = finalModels, latencyMs = latencyMs)
            }
        } catch (e: Exception) {
            ModelDetectResult.Failure(e.localizedMessage ?: "Network unreachable.")
        }
    }

    private fun parseGeminiLiveModels(json: String): List<String> = try {
        val arr = JSONObject(json).optJSONArray("models") ?: return emptyList()
        val live = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val rawName = obj.optString("name").removePrefix("models/")
            val methods = obj.optJSONArray("supportedGenerationMethods")
            val supportsBidi = methods != null && (0 until methods.length()).any {
                methods.optString(it).equals("bidiGenerateContent", ignoreCase = true)
            }
            if (supportsBidi || rawName.contains("live", ignoreCase = true)) {
                live.add(rawName)
            }
        }
        live.distinct().sortedByDescending {
            when {
                it == "gemini-live-1" -> 100
                it.contains("live") -> 50
                else -> 10
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun parseOpenAiRealtimeModels(json: String): List<String> = try {
        val arr = JSONObject(json).optJSONArray("data") ?: return emptyList()
        val realtime = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val id = arr.optJSONObject(i)?.optString("id").orEmpty()
            if (id.contains("realtime", ignoreCase = true)) {
                realtime.add(id)
            }
        }
        realtime.distinct().sortedByDescending {
            when {
                it == "gpt-realtime" -> 100
                it == "gpt-realtime-2" -> 95
                it.startsWith("gpt-realtime") -> 80
                else -> 40
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun parseErrorMessage(json: String): String? = try {
        JSONObject(json).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}
