package com.vesper.assistant.core.voice_engine

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.PlaybackParams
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
 * Full-duplex PCM audio pipeline with hardware AEC, NoiseSuppressor,
 * 16kHz/24kHz mic capture, 24kHz streaming playback, and zero-latency barge-in flush.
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
    private val isCallPaused = AtomicBoolean(false)
    private val mediaEchoGuard = AtomicBoolean(false)
    private val isReleased = AtomicBoolean(false)
    private val playbackGeneration = AtomicInteger(0)
    private val trackLock = Any()
    @Volatile private var currentVolume: Float = 1.0f
    @Volatile private var currentSpeed: Float = 1.0f
    @Volatile private var lastAppliedSpeed: Float = 1.0f
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerphone: Boolean = false
    private var audioModeConfigured = false

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (isReleased.get()) return false
        configureCommunicationAudioMode()

        val minRecordBuffer = AudioRecord.getMinBufferSize(
            inputSampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minRecordBuffer <= 0) return false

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

        synchronized(trackLock) {
            audioTrack = track
            applyTrackVolumeLocked(track, currentVolume)
            track.play()
            lastAppliedSpeed = 1.0f
            applyTrackSpeedLocked(track, currentSpeed)
        }
        recorder.startRecording()

        startPlaybackLoop(track)
        startRecordLoop(recorder)
        return true
    }

    private fun attachAudioEffects(sessionId: Int) {
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {}
        try {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {}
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
        } catch (_: Exception) {}
    }

    @Suppress("DEPRECATION")
    private fun restoreAudioMode() {
        if (!audioModeConfigured) return
        try {
            audioManager?.let { manager ->
                manager.isSpeakerphoneOn = previousSpeakerphone
                manager.mode = previousAudioMode
            }
        } catch (_: Exception) {
        } finally {
            audioModeConfigured = false
        }
    }

    private fun startRecordLoop(recorder: AudioRecord) {
        val chunkBytes = (inputSampleRate / 25) * 2
        recordJob = scope.launch {
            val buffer = ByteArray(chunkBytes)
            while (isActive && !isReleased.get()) {
                val read = try {
                    recorder.read(buffer, 0, buffer.size)
                } catch (_: Exception) {
                    break
                }
                if (read > 0) {
                    if (isMuted.get() || isCallPaused.get()) {
                        onMicChunk(ByteArray(0), 0f)
                    } else {
                        val rms = computeNormalizedRms(buffer, read)
                        if (mediaEchoGuard.get() && audioManager?.isMusicActive == true && rms < MEDIA_ECHO_FLOOR_RMS) {
                            onMicChunk(ByteArray(0), 0f)
                        } else {
                            onMicChunk(buffer.copyOf(read), rms)
                        }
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
                onOutputAmplitude(computeNormalizedRms(chunk, chunk.size))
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
                } catch (_: Exception) {}
                if (playbackQueue.isEmpty) {
                    onOutputAmplitude(0f)
                }
            }
        }
    }

    fun enqueuePlayback(pcm16Bytes: ByteArray) {
        if (isReleased.get() || pcm16Bytes.isEmpty()) return
        if (playbackQueue.trySend(pcm16Bytes).isFailure) {
            playbackQueue.tryReceive()
            playbackQueue.trySend(pcm16Bytes)
        }
    }

    fun flushPlayback() {
        playbackGeneration.incrementAndGet()
        while (playbackQueue.tryReceive().isSuccess) {
            // Drain pending audio frames
        }
        synchronized(trackLock) {
            try {
                audioTrack?.let { track ->
                    if (track.state == AudioTrack.STATE_INITIALIZED) {
                        track.pause()
                        track.flush()
                        track.play()
                    }
                }
            } catch (_: Exception) {}
        }
        onOutputAmplitude(0f)
    }

    fun setMuted(muted: Boolean) {
        isMuted.set(muted)
    }

    fun setCallPaused(paused: Boolean) {
        isCallPaused.set(paused)
        if (paused) {
            flushPlayback()
            restoreAudioMode()
        } else if (!isReleased.get()) {
            configureCommunicationAudioMode()
        }
    }

    fun setMediaEchoGuard(enabled: Boolean) {
        mediaEchoGuard.set(enabled)
    }

    fun setOutputVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        currentVolume = clamped
        synchronized(trackLock) {
            audioTrack?.let { applyTrackVolumeLocked(it, clamped) }
        }
    }

    fun setSpeechSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 1.50f)
        currentSpeed = clamped
        synchronized(trackLock) {
            audioTrack?.let { applyTrackSpeedLocked(it, clamped) }
        }
    }

    private fun applyTrackVolumeLocked(track: AudioTrack, volume: Float) {
        try {
            if (!isReleased.get() && track.state == AudioTrack.STATE_INITIALIZED) {
                track.setVolume(volume)
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack volume update ignored: ${e.message}")
        }
    }

    private fun applyTrackSpeedLocked(track: AudioTrack, speed: Float) {
        if (kotlin.math.abs(speed - lastAppliedSpeed) < 0.005f) return
        try {
            if (!isReleased.get() &&
                track.state == AudioTrack.STATE_INITIALIZED &&
                track.playState == AudioTrack.PLAYSTATE_PLAYING
            ) {
                val params = PlaybackParams().apply {
                    this.speed = speed
                    this.pitch = 1.0f
                }
                track.playbackParams = params
                lastAppliedSpeed = speed
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack speed update unsupported on device: ${e.message}")
        }
    }

    fun release() {
        if (!isReleased.compareAndSet(false, true)) return
        recordJob?.cancel()
        playbackJob?.cancel()
        playbackQueue.close()
        try { echoCanceler?.release() } catch (_: Exception) {}
        try { noiseSuppressor?.release() } catch (_: Exception) {}
        try {
            audioRecord?.apply {
                if (recordingState == AudioRecord.RECORDSTATE_RECORDING) stop()
                release()
            }
        } catch (_: Exception) {}
        synchronized(trackLock) {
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
            audioTrack = null
        }
        echoCanceler = null
        noiseSuppressor = null
        audioRecord = null
        onOutputAmplitude(0f)
        restoreAudioMode()
        scope.cancel()
    }

    companion object {
        private const val TAG = "AudioPipeline"
        private const val MEDIA_ECHO_FLOOR_RMS = 0.085f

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
            return min(1f, rms * 3.8f)
        }
    }
}
