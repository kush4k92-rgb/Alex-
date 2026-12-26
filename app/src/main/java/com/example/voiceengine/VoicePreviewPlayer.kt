package com.example.voiceengine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import android.util.Log
import com.example.voiceprofiles.VoiceProfile
import com.example.voiceprofiles.VoiceProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed interface PreviewState {
    data object Idle : PreviewState
    data class Loading(val voiceId: String) : PreviewState
    data class Playing(val voiceId: String, val amplitude: Float = 0f) : PreviewState
    data class Error(val voiceId: String, val message: String) : PreviewState
}

/**
 * Plays real API voice samples for all 10 voices in Voice Studio.
 * STRICTLY ZERO system TTS—calls Gemini TTS (`gemini-3.1-flash-tts-preview`) or
 * OpenAI Speech API (`gpt-4o-mini-tts`) directly and streams 24kHz PCM16 to AudioTrack.
 */
class VoicePreviewPlayer {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var previewJob: Job? = null
    private var activeTrack: AudioTrack? = null

    private val _state = MutableStateFlow<PreviewState>(PreviewState.Idle)
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    fun preview(
        voice: VoiceProfile,
        provider: VoiceProvider,
        apiKey: String
    ) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            _state.value = PreviewState.Error(
                voice.id,
                "Add your ${provider.shortName} API key in Settings to preview ${voice.name}."
            )
            return
        }

        // Toggle off if tapping the currently active voice preview
        val current = _state.value
        if ((current is PreviewState.Loading && current.voiceId == voice.id) ||
            (current is PreviewState.Playing && current.voiceId == voice.id)
        ) {
            stop()
            return
        }

        stop()
        _state.value = PreviewState.Loading(voice.id)

        previewJob = scope.launch {
            try {
                val audioBytes = when (provider) {
                    VoiceProvider.GEMINI_LIVE -> fetchGeminiPreviewPcm(voice, trimmedKey)
                    VoiceProvider.OPENAI_REALTIME -> fetchOpenAiPreviewPcm(voice, trimmedKey)
                }
                if (!isActive) return@launch
                playPcm24k(voice.id, audioBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Voice preview failed for ${voice.id} (${provider.id})", e)
                _state.value = PreviewState.Error(
                    voice.id,
                    e.message ?: "Preview failed. Verify your API key and network."
                )
            }
        }
    }

    private fun fetchGeminiPreviewPcm(voice: VoiceProfile, apiKey: String): ByteArray {
        val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/" +
            "gemini-3.1-flash-tts-preview:generateContent?key=$encodedKey"

        val bodyJson = JSONObject().apply {
            put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray().put(
                    JSONObject().put("text", voice.previewText)
                ))
            ))
            put("generationConfig", JSONObject().apply {
                put("responseModalities", JSONArray().put("AUDIO"))
                put("speechConfig", JSONObject().apply {
                    put("voiceConfig", JSONObject().apply {
                        put("prebuiltVoiceConfig", JSONObject().apply {
                            put("voiceName", voice.geminiVoiceId)
                        })
                    })
                })
            })
        }

        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val errMsg = parseGoogleErrorMessage(raw)
                    ?: "Gemini TTS error (HTTP ${response.code}). Check your API key."
                throw IllegalStateException(errMsg)
            }
            val root = JSONObject(raw)
            val dataB64 = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optJSONObject("inlineData")
                ?.optString("data")
                .orEmpty()
            if (dataB64.isBlank()) {
                throw IllegalStateException("Gemini returned empty audio for ${voice.name}.")
            }
            return stripWavHeaderIfPresent(Base64.decode(dataB64, Base64.DEFAULT))
        }
    }

    private fun fetchOpenAiPreviewPcm(voice: VoiceProfile, apiKey: String): ByteArray {
        val bodyJson = JSONObject().apply {
            put("model", "gpt-4o-mini-tts")
            put("voice", voice.openAiVoiceId)
            put("input", voice.previewText)
            put("response_format", "pcm")
            put(
                "instructions",
                "Speak as a seasoned ${voice.archetype} with 22 years of experience. Tone: ${voice.toneTag}. Natural, warm, calm executive cadence."
            )
        }
        val request = Request.Builder()
            .url("https://api.openai.com/v1/audio/speech")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val raw = response.body?.string().orEmpty()
                val errMsg = parseOpenAiErrorMessage(raw)
                    ?: "OpenAI Speech error (HTTP ${response.code}). Check your API key."
                throw IllegalStateException(errMsg)
            }
            val bytes = response.body?.bytes()
            if (bytes == null || bytes.isEmpty()) {
                throw IllegalStateException("OpenAI returned empty audio for ${voice.name}.")
            }
            return bytes
        }
    }

    private suspend fun playPcm24k(voiceId: String, pcmBytes: ByteArray) {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf * 2, 4800))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        try {
            track.play()
            val chunkSize = 2400
            var offset = 0
            while (offset < pcmBytes.size && kotlinx.coroutines.currentCoroutineContext().isActive) {
                val end = minOf(offset + chunkSize, pcmBytes.size)
                val len = end - offset
                val rms = AudioPipeline.computeNormalizedRms(
                    pcmBytes.copyOfRange(offset, end),
                    len
                )
                _state.value = PreviewState.Playing(voiceId, rms)
                val written = track.write(pcmBytes, offset, len)
                if (written <= 0) break
                offset += written
            }
            // Wait briefly for hardware buffer tail to finish gracefully
            kotlinx.coroutines.delay(180)
        } finally {
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                    track.stop()
                }
                track.release()
            } catch (_: Exception) {}
            if (activeTrack === track) {
                activeTrack = null
            }
            if (_state.value is PreviewState.Playing &&
                (_state.value as PreviewState.Playing).voiceId == voiceId
            ) {
                _state.value = PreviewState.Idle
            }
        }
    }

    private fun stripWavHeaderIfPresent(bytes: ByteArray): ByteArray {
        if (bytes.size > 44 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        ) {
            return bytes.copyOfRange(44, bytes.size)
        }
        return bytes
    }

    private fun parseGoogleErrorMessage(json: String): String? = try {
        JSONObject(json).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    private fun parseOpenAiErrorMessage(json: String): String? = try {
        JSONObject(json).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    fun stop() {
        previewJob?.cancel()
        previewJob = null
        activeTrack?.let { track ->
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                    track.stop()
                }
                track.release()
            } catch (_: Exception) {}
        }
        activeTrack = null
        _state.value = PreviewState.Idle
    }

    fun release() {
        stop()
        scope.cancel()
    }

    companion object {
        private const val TAG = "VoicePreviewPlayer"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
