package com.example.voiceengine

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Low-latency bidirectional PCM audio pipeline with:
 * - Hardware AcousticEchoCanceler & NoiseSuppressor (hands-free speakerphone ready)
 * - Configurable input sample rate (16kHz Gemini Live / 24kHz OpenAI Realtime)
 * - 24kHz PCM16 streaming playback with instant barge-in flush
 * - Real-time RMS amplitude metering for Voice Orb reactivity & local VAD
 * - Zero robotic system TTS.
 */
class AudioPipeline(
    context: Context,
    private val inputSampleRate: Int,
    private val outputSampleRate: Int = 24000,
    private val onMicChunk: (pcm16Bytes: ByteArray, rms: Float) -> Unit,
    private val onOutputAmplitude: (rms: Float) -> Unit
) {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var audioTrack: AudioTrack? = null

    private var recordJob: Job? = null
    private var playbackJob: Job? = null
    private val playbackQueue = Channel<ByteArray>(capacity = 256)

    private val isMuted = AtomicBoolean(false)
    private val isReleased = AtomicBoolean(false)
    private val playbackGeneration = AtomicInteger(0)
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerphone: Boolean = false
    private var audioModeConfigured = false

    val hasQueuedAudio: Boolean
        get() = !playbackQueue.isEmpty

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (isReleased.get()) return false
        configureCommunicationAudioMode()

        val minRecordBuffer = AudioRecord.getMinBufferSize(
            inputSampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minRecordBuffer <= 0) {
            Log.e(TAG, "Invalid AudioRecord buffer size for $inputSampleRate Hz")
            return false
        }

        val recordBufferSize = maxOf(minRecordBuffer * 2, inputSampleRate / 5 * 2)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                inputSampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                recordBufferSize
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize AudioRecord", e)
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord did not initialize properly")
            recorder.release()
            return false
        }
        audioRecord = recorder
        attachAudioEffects(recorder.audioSessionId)

        val minTrackBuffer = AudioTrack.getMinBufferSize(
            outputSampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val trackBufferSize = maxOf(minTrackBuffer * 2, outputSampleRate / 4 * 2)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(outputSampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(trackBufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize AudioTrack", e)
            release()
            return false
        }

        audioTrack = track
        track.play()
        recorder.startRecording()

        startPlaybackLoop(track)
        startRecordLoop(recorder)
        return true
    }

    private fun attachAudioEffects(sessionId: Int) {
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply {
                    enabled = true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "AcousticEchoCanceler unavailable", e)
        }
        try {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply {
                    enabled = true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "NoiseSuppressor unavailable", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun configureCommunicationAudioMode() {
        try {
            audioManager?.let { manager ->
                previousAudioMode = manager.mode
                previousSpeakerphone = manager.isSpeakerphoneOn
                manager.mode = AudioManager.MODE_IN_COMMUNICATION
                manager.isSpeakerphoneOn = true
                audioModeConfigured = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not configure communication audio mode", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun restoreAudioMode() {
        if (!audioModeConfigured) return
        try {
            audioManager?.let { manager ->
                manager.isSpeakerphoneOn = previousSpeakerphone
                manager.mode = previousAudioMode
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not restore audio mode", e)
        } finally {
            audioModeConfigured = false
        }
    }

    private fun startRecordLoop(recorder: AudioRecord) {
        // ~40ms chunk size for responsive real-time latency
        val chunkBytes = (inputSampleRate / 25) * 2
        recordJob = scope.launch {
            val buffer = ByteArray(chunkBytes)
            while (isActive && !isReleased.get()) {
                val read = try {
                    recorder.read(buffer, 0, buffer.size)
                } catch (e: Exception) {
                    Log.w(TAG, "AudioRecord read stopped", e)
                    break
                }
                if (read > 0) {
                    val rms = if (isMuted.get()) 0f else computeNormalizedRms(buffer, read)
                    if (!isMuted.get()) {
                        onMicChunk(buffer.copyOf(read), rms)
                    } else {
                        onMicChunk(ByteArray(0), 0f)
                    }
                }
            }
        }
    }

    private fun startPlaybackLoop(track: AudioTrack) {
        playbackJob = scope.launch {
            var currentGen = playbackGeneration.get()
            for (chunk in playbackQueue) {
                if (!isActive || isReleased.get()) break
                val latestGen = playbackGeneration.get()
                if (latestGen != currentGen) {
                    currentGen = latestGen
                    continue
                }
                val rms = computeNormalizedRms(chunk, chunk.size)
                onOutputAmplitude(rms)
                try {
                    var offset = 0
                    while (offset < chunk.size && isActive && !isReleased.get()) {
                        if (playbackGeneration.get() != currentGen) {
                            currentGen = playbackGeneration.get()
                            break
                        }
                        val written = track.write(chunk, offset, chunk.size - offset)
                        if (written <= 0) break
                        offset += written
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "AudioTrack write error", e)
                }
                if (playbackQueue.isEmpty) {
                    onOutputAmplitude(0f)
                }
            }
        }
    }

    fun enqueuePlayback(pcm16Bytes: ByteArray) {
        if (isReleased.get() || pcm16Bytes.isEmpty()) return
        if (playbackQueue.trySend(pcm16Bytes).isFailure) {
            // Drop oldest frame only under extreme backpressure to stay real-time
            playbackQueue.tryReceive()
            playbackQueue.trySend(pcm16Bytes)
        }
    }

    /**
     * True zero-latency barge-in flush: immediately drops queued AI speech
     * and flushes hardware AudioTrack buffers without closing the mic.
     */
    fun flushPlayback() {
        playbackGeneration.incrementAndGet()
        while (playbackQueue.tryReceive().isSuccess) {
            // Drain pending audio frames
        }
        try {
            audioTrack?.let { track ->
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.pause()
                    track.flush()
                    track.play()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack flush error", e)
        }
        onOutputAmplitude(0f)
    }

    fun setMuted(muted: Boolean) {
        isMuted.set(muted)
    }

    fun release() {
        if (!isReleased.compareAndSet(false, true)) return
        recordJob?.cancel()
        playbackJob?.cancel()
        playbackQueue.close()
        try {
            echoCanceler?.release()
        } catch (_: Exception) {}
        try {
            noiseSuppressor?.release()
        } catch (_: Exception) {}
        try {
            audioRecord?.apply {
                if (recordingState == AudioRecord.RECORDSTATE_RECORDING) stop()
                release()
            }
        } catch (_: Exception) {}
        try {
            audioTrack?.apply {
                if (playState == AudioTrack.PLAYSTATE_PLAYING) {
                    pause()
                    flush()
                    stop()
                }
                release()
            }
        } catch (_: Exception) {}
        echoCanceler = null
        noiseSuppressor = null
        audioRecord = null
        audioTrack = null
        onOutputAmplitude(0f)
        restoreAudioMode()
        scope.cancel()
    }

    companion object {
        private const val TAG = "AudioPipeline"

        fun computeNormalizedRms(pcm16: ByteArray, length: Int): Float {
            val sampleCount = length / 2
            if (sampleCount <= 0) return 0f
            var sumSq = 0.0
            var i = 0
            while (i + 1 < length) {
                val sample = ((pcm16[i + 1].toInt() shl 8) or (pcm16[i].toInt() and 0xFF)).toShort()
                val normalized = sample / 32768.0
                sumSq += normalized * normalized
                i += 2
            }
            val rms = sqrt(sumSq / sampleCount).toFloat()
            // Gentle boost for responsive visual orb metering
            return min(1f, rms * 3.8f)
        }
    }
}
