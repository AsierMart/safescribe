package com.safescribe.app.recording

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.Process
import android.util.Log
import com.safescribe.app.storage.ChunkSink
import com.safescribe.app.storage.RecordingRepository
import com.safescribe.app.storage.SessionCreationHandle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

data class RecorderTelemetry(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val sessionId: String? = null,
    val sessionTitle: String? = null,
    val elapsedMs: Long = 0L,
    val savedChunks: Int = 0,
    val totalSavedBytes: Long = 0L,
    val lastFsyncTimestampMs: Long = 0L,
    val amplitudeNormalized: Float = 0f,
    val waveformHistory: List<Float> = emptyList(),
    val lastError: String? = null
)

/**
 * Crash-safe progressive audio recorder evolved from SafeRecord.
 *
 * Captures 44.1 kHz mono PCM via [AudioRecord], encodes to AAC-LC via [MediaCodec], wraps every
 * frame with a 7-byte ADTS header, forces periodic `fsync` calls to flash storage, rotates chunks
 * every [chunkDurationSec] seconds, and supports Pause/Resume + live waveform telemetry.
 */
class CrashSafeAudioRecorder(
    private val chunkSink: ChunkSink
) {

    private val _telemetry = MutableStateFlow(RecorderTelemetry())
    val telemetry: StateFlow<RecorderTelemetry> = _telemetry.asStateFlow()

    private val isRunning = AtomicBoolean(false)
    private val isPausedFlag = AtomicBoolean(false)
    private var workerThread: Thread? = null

    val isRecording: Boolean get() = isRunning.get()
    val isPaused: Boolean get() = isPausedFlag.get()

    @SuppressLint("MissingPermission")
    fun start(
        session: SessionCreationHandle,
        chunkDurationSec: Int = 10,
        fsyncIntervalMs: Long = 2000L,
        onFinished: (completedCleanly: Boolean, sessionId: String) -> Unit = { _, _ -> }
    ): Boolean {
        if (!isRunning.compareAndSet(false, true)) return false
        isPausedFlag.set(false)

        val effectiveFsyncMs = fsyncIntervalMs.coerceIn(1000L, 30_000L)
        val effectiveChunkMs = maxOf(chunkDurationSec.coerceAtLeast(5) * 1000L, effectiveFsyncMs)

        val thread = Thread(
            {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                runRecordingLoop(
                    session = session,
                    chunkDurationMs = effectiveChunkMs,
                    fsyncIntervalMs = effectiveFsyncMs,
                    onFinished = onFinished
                )
            },
            "SafeScribe-AudioEngine"
        )
        workerThread = thread
        thread.start()
        return true
    }

    fun togglePause(): Boolean {
        if (!isRunning.get()) return false
        val next = !isPausedFlag.get()
        isPausedFlag.set(next)
        _telemetry.value = _telemetry.value.copy(
            isPaused = next,
            amplitudeNormalized = if (next) 0f else _telemetry.value.amplitudeNormalized
        )
        return next
    }

    fun stop() {
        isRunning.set(false)
        isPausedFlag.set(false)
        val thread = workerThread
        if (thread != null && thread != Thread.currentThread()) {
            runCatching { thread.join(3500L) }
        }
        workerThread = null
    }

    @SuppressLint("MissingPermission")
    private fun runRecordingLoop(
        session: SessionCreationHandle,
        chunkDurationMs: Long,
        fsyncIntervalMs: Long,
        onFinished: (Boolean, String) -> Unit
    ) {
        var audioRecord: AudioRecord? = null
        var codec: MediaCodec? = null
        var currentChunkIndex = 1
        var currentChunkFile: File? = null
        var currentChunkStream: FileOutputStream? = null

        var totalBytesSaved = 0L
        var totalFramesWritten = 0
        var completedCleanly = false
        var chunkOpenedAtMs = System.currentTimeMillis()
        var lastFsyncAtMs = chunkOpenedAtMs
        val waveformRing = ArrayDeque<Float>(WAVEFORM_HISTORY_SIZE)
        var lastWaveformPushMs = 0L

        try {
            chunkSink.onSessionStarted(
                sessionId = session.id,
                title = session.title,
                category = session.category,
                sessionDir = session.dir,
                startedAtMillis = session.startedAtMillis
            )

            val minBufSize = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            require(minBufSize > 0) { "AudioRecord no soportado en este dispositivo ($minBufSize)" }

            val readBufferSize = maxOf(minBufSize * 2, PCM_FRAME_BYTES * 4)

            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                readBufferSize
            ).let { candidate ->
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    candidate
                } else {
                    candidate.release()
                    AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        readBufferSize
                    )
                }
            }
            check(audioRecord.state == AudioRecord.STATE_INITIALIZED) {
                "No se pudo inicializar el micrófono"
            }

            val format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                SAMPLE_RATE,
                CHANNEL_COUNT
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE_BPS)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, readBufferSize)
            }

            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            fun openNextChunk(index: Int) {
                if (!session.dir.exists()) session.dir.mkdirs()
                val file = File(session.dir, RecordingRepository.chunkFileName(index))
                currentChunkFile = file
                currentChunkStream = FileOutputStream(file)
                chunkOpenedAtMs = System.currentTimeMillis()
            }

            fun flushAndSyncCurrentChunk() {
                currentChunkStream?.let { fos ->
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                lastFsyncAtMs = System.currentTimeMillis()
            }

            fun closeAndFinalizeCurrentChunk(notifyCompleted: Boolean) {
                flushAndSyncCurrentChunk()
                runCatching { currentChunkStream?.close() }
                currentChunkStream = null
                val finishedFile = currentChunkFile
                if (notifyCompleted && finishedFile != null && finishedFile.length() > 0L) {
                    val durationMs = AdtsHeaderWriter.framesToDurationMs(totalFramesWritten)
                    chunkSink.onChunkCompleted(
                        sessionId = session.id,
                        sessionDir = session.dir,
                        chunkFile = finishedFile,
                        chunkIndex = currentChunkIndex,
                        totalBytes = totalBytesSaved,
                        estimatedDurationMs = durationMs
                    )
                }
            }

            openNextChunk(currentChunkIndex)
            audioRecord.startRecording()

            _telemetry.value = RecorderTelemetry(
                isRecording = true,
                isPaused = false,
                sessionId = session.id,
                sessionTitle = session.title,
                elapsedMs = 0L,
                savedChunks = 1,
                totalSavedBytes = 0L,
                lastFsyncTimestampMs = lastFsyncAtMs
            )

            val pcmBuffer = ByteArray(PCM_FRAME_BYTES)
            val adtsHeader = ByteArray(AdtsHeaderWriter.HEADER_SIZE)
            val bufferInfo = MediaCodec.BufferInfo()
            var totalSamplesFed = 0L
            var flushedOnPause = false

            fun drainEncoder(endOfStream: Boolean) {
                var emptyRetries = 0
                while (true) {
                    val outIndex = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream || ++emptyRetries >= 50) break
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                        outIndex >= 0 -> {
                            val encodedBuf = codec.getOutputBuffer(outIndex)
                            val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (!isConfig && encodedBuf != null && bufferInfo.size > 0) {
                                encodedBuf.position(bufferInfo.offset)
                                encodedBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val frameData = ByteArray(bufferInfo.size)
                                encodedBuf.get(frameData)

                                AdtsHeaderWriter.writeHeader(adtsHeader, frameData.size)
                                currentChunkStream?.let { fos ->
                                    fos.write(adtsHeader)
                                    fos.write(frameData)
                                }
                                totalBytesSaved += AdtsHeaderWriter.HEADER_SIZE + frameData.size
                                totalFramesWritten++
                            }
                            val eosReached = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            codec.releaseOutputBuffer(outIndex, false)
                            if (eosReached) break
                        }
                        else -> break
                    }
                }
            }

            while (isRunning.get()) {
                val readBytes = audioRecord.read(pcmBuffer, 0, pcmBuffer.size)
                if (isPausedFlag.get()) {
                    if (!flushedOnPause) {
                        flushAndSyncCurrentChunk()
                        flushedOnPause = true
                    }
                    continue
                }
                flushedOnPause = false

                if (readBytes > 0) {
                    val amplitude = computeNormalizedRms(pcmBuffer, readBytes)
                    val ptsUs = (totalSamplesFed * 1_000_000L) / SAMPLE_RATE
                    totalSamplesFed += (readBytes / 2)

                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val inputBuf = codec.getInputBuffer(inputIndex)
                        inputBuf?.clear()
                        inputBuf?.put(pcmBuffer, 0, readBytes)
                        codec.queueInputBuffer(inputIndex, 0, readBytes, ptsUs, 0)
                    }

                    drainEncoder(endOfStream = false)

                    val nowMs = System.currentTimeMillis()
                    if (nowMs - chunkOpenedAtMs >= chunkDurationMs) {
                        closeAndFinalizeCurrentChunk(notifyCompleted = true)
                        currentChunkIndex++
                        openNextChunk(currentChunkIndex)
                    } else if (nowMs - lastFsyncAtMs >= fsyncIntervalMs) {
                        flushAndSyncCurrentChunk()
                        val durationMs = AdtsHeaderWriter.framesToDurationMs(totalFramesWritten)
                        chunkSink.onChunkProgress(
                            sessionId = session.id,
                            sessionDir = session.dir,
                            chunkCount = currentChunkIndex,
                            totalBytes = totalBytesSaved,
                            estimatedDurationMs = durationMs
                        )
                    }

                    if (nowMs - lastWaveformPushMs >= 70L) {
                        if (waveformRing.size >= WAVEFORM_HISTORY_SIZE) {
                            waveformRing.removeFirst()
                        }
                        waveformRing.addLast(amplitude)
                        lastWaveformPushMs = nowMs
                    }

                    val elapsedMs = AdtsHeaderWriter.framesToDurationMs(totalFramesWritten)
                    _telemetry.value = RecorderTelemetry(
                        isRecording = true,
                        isPaused = false,
                        sessionId = session.id,
                        sessionTitle = session.title,
                        elapsedMs = elapsedMs,
                        savedChunks = currentChunkIndex,
                        totalSavedBytes = totalBytesSaved,
                        lastFsyncTimestampMs = lastFsyncAtMs,
                        amplitudeNormalized = amplitude,
                        waveformHistory = waveformRing.toList(),
                        lastError = null
                    )
                } else if (readBytes < 0) {
                    Log.w(TAG, "AudioRecord.read returned $readBytes")
                }
            }

            val eosInputIndex = codec.dequeueInputBuffer(10_000L)
            if (eosInputIndex >= 0) {
                val ptsUs = (totalSamplesFed * 1_000_000L) / SAMPLE_RATE
                codec.queueInputBuffer(eosInputIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                drainEncoder(endOfStream = true)
            }

            closeAndFinalizeCurrentChunk(notifyCompleted = true)
            completedCleanly = true
        } catch (t: Throwable) {
            Log.e(TAG, "Error during crash-safe recording", t)
            runCatching {
                currentChunkStream?.flush()
                currentChunkStream?.fd?.sync()
                currentChunkStream?.close()
            }
            _telemetry.value = _telemetry.value.copy(
                isRecording = false,
                isPaused = false,
                lastError = t.message ?: "Error al grabar audio"
            )
        } finally {
            isRunning.set(false)
            isPausedFlag.set(false)
            runCatching { audioRecord?.stop() }
            runCatching { audioRecord?.release() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }

            val finalDurationMs = AdtsHeaderWriter.framesToDurationMs(totalFramesWritten)
            val finalChunkCount = currentChunkIndex
            if (totalBytesSaved > 0L) {
                runCatching {
                    chunkSink.onSessionFinished(
                        sessionId = session.id,
                        sessionDir = session.dir,
                        chunkCount = finalChunkCount,
                        totalBytes = totalBytesSaved,
                        estimatedDurationMs = finalDurationMs,
                        completedCleanly = completedCleanly
                    )
                }
            }

            _telemetry.value = RecorderTelemetry(
                isRecording = false,
                isPaused = false,
                lastError = _telemetry.value.lastError
            )
            onFinished(completedCleanly, session.id)
        }
    }

    private fun computeNormalizedRms(pcmBytes: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        var sumSq = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val sample = ((pcmBytes[i + 1].toInt() shl 8) or (pcmBytes[i].toInt() and 0xFF)).toShort()
            val normalized = sample / 32768.0
            sumSq += normalized * normalized
            samples++
            i += 2
        }
        if (samples == 0) return 0f
        val rms = sqrt(sumSq / samples)
        return (rms * 4.0).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        private const val TAG = "CrashSafeAudioRecorder"
        private const val SAMPLE_RATE = AdtsHeaderWriter.SAMPLE_RATE_44100
        private const val CHANNEL_COUNT = AdtsHeaderWriter.CHANNEL_CONFIG_MONO
        private const val BIT_RATE_BPS = 64_000
        private const val PCM_FRAME_BYTES = 2048
        private const val WAVEFORM_HISTORY_SIZE = 48
    }
}
