package com.example.voiceengine

import com.example.voiceprofiles.VoiceProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed interface ConnectionTestResult {
    data object Idle : ConnectionTestResult
    data object Testing : ConnectionTestResult
    data class Success(val latencyMs: Long, val detail: String) : ConnectionTestResult
    data class Failure(val message: String) : ConnectionTestResult
}

/**
 * One-tap live API connection validator for Settings screen.
 * Performs a lightweight authenticated HTTPS check without burning generation quota.
 */
object ConnectionTester {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun test(
        provider: VoiceProvider,
        model: String,
        apiKey: String
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return@withContext ConnectionTestResult.Failure(
                "Enter your ${provider.shortName} API key first."
            )
        }
        val startedNs = System.nanoTime()
        try {
            val request = when (provider) {
                VoiceProvider.GEMINI_LIVE -> {
                    val encoded = URLEncoder.encode(trimmedKey, "UTF-8")
                    Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=10&key=$encoded")
                        .get()
                        .build()
                }
                VoiceProvider.OPENAI_REALTIME -> {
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
                if (response.isSuccessful) {
                    ConnectionTestResult.Success(
                        latencyMs = latencyMs,
                        detail = "${provider.shortName} ready · ${model} · ${latencyMs}ms"
                    )
                } else {
                    val serverMsg = try {
                        JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                    val message = when (response.code) {
                        400, 401, 403 -> serverMsg.ifBlank {
                            "API key was rejected (HTTP ${response.code}). Verify the key and permissions."
                        }
                        429 -> "Rate limit reached (HTTP 429). Wait a moment and retry."
                        else -> serverMsg.ifBlank { "Connection failed (HTTP ${response.code})." }
                    }
                    ConnectionTestResult.Failure(message)
                }
            }
        } catch (e: Exception) {
            ConnectionTestResult.Failure(
                e.localizedMessage ?: "Network unreachable. Check your internet connection."
            )
        }
    }
}
