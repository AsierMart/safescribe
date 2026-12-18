package com.safescribe.app.whisper

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Decodes any Android-supported audio file (AAC/ADTS, M4A, MP3, WAV, OGG/OPUS, FLAC, 3GP)
 * into 16 kHz mono float32 PCM normalized to [-1.0, 1.0] for Whisper ONNX inference.
 */
object AudioPcmDecoder {

    const val TARGET_SAMPLE_RATE = 16_000

    data class DecodedAudio(
        val pcm16k: FloatArray,
        val durationMs: Long
    )

    fun decodeTo16kMono(file: File): DecodedAudio {
        if (file.extension.equals("wav", ignoreCase = true)) {
            val wav = runCatching { decodeWavPureKotlin(file) }.getOrNull()
            if (wav != null && wav.pcm16k.isNotEmpty()) return wav
        }
        return decodeViaMediaCodec(file)
    }

    private fun decodeViaMediaCodec(file: File): DecodedAudio {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    inputFormat = fmt
                    break
                }
            }
            require(audioTrack >= 0 && inputFormat != null) {
                "No se encontró pista de audio en ${file.name}"
            }

            extractor.selectTrack(audioTrack)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val monoChunks = ArrayList<FloatArray>(256)
            var totalMonoSamples = 0
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val totalShorts = shortBuf.remaining()
                            val frames = totalShorts / channelCount.coerceAtLeast(1)
                            if (frames > 0) {
                                val mono = FloatArray(frames)
                                if (channelCount <= 1) {
                                    for (i in 0 until frames) {
                                        mono[i] = shortBuf.get() / 32768.0f
                                    }
                                } else {
                                    val invCh = 1.0f / (channelCount * 32768.0f)
                                    for (i in 0 until frames) {
                                        var sum = 0
                                        for (c in 0 until channelCount) {
                                            sum += shortBuf.get().toInt()
                                        }
                                        mono[i] = sum * invCh
                                    }
                                }
                                monoChunks.add(mono)
                                totalMonoSamples += frames
                            }
                        }
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                    }
                }
            }

            val fullMono = FloatArray(totalMonoSamples)
            var cursor = 0
            for (chunk in monoChunks) {
                System.arraycopy(chunk, 0, fullMono, cursor, chunk.size)
                cursor += chunk.size
            }

            val pcm16k = resampleLinear(fullMono, sampleRate, TARGET_SAMPLE_RATE)
            val durationMs = (pcm16k.size.toLong() * 1000L) / TARGET_SAMPLE_RATE
            return DecodedAudio(pcm16k = pcm16k, durationMs = durationMs)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Pure Kotlin 16-bit PCM WAV decoder (also usable in JVM unit tests).
     */
    fun decodeWavPureKotlin(file: File): DecodedAudio {
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(12)
            raf.readFully(header)
            val riff = String(header, 0, 4, Charsets.US_ASCII)
            val wave = String(header, 8, 4, Charsets.US_ASCII)
            require(riff == "RIFF" && wave == "WAVE") { "Not a RIFF/WAVE file" }

            var sampleRate = 16000
            var channels = 1
            var bitsPerSample = 16
            var dataBytes: ByteArray? = null

            val chunkHeader = ByteArray(8)
            while (raf.filePointer + 8 <= raf.length()) {
                raf.readFully(chunkHeader)
                val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                val chunkSize = readLeInt(chunkHeader, 4)
                if (chunkSize < 0 || raf.filePointer + chunkSize > raf.length()) break

                when (chunkId) {
                    "fmt " -> {
                        val fmt = ByteArray(chunkSize)
                        raf.readFully(fmt)
                        val audioFormat = readLeShort(fmt, 0)
                        require(audioFormat == 1) { "Only PCM WAV supported directly ($audioFormat)" }
                        channels = readLeShort(fmt, 2)
                        sampleRate = readLeInt(fmt, 4)
                        bitsPerSample = readLeShort(fmt, 14)
                    }
                    "data" -> {
                        val data = ByteArray(chunkSize)
                        raf.readFully(data)
                        dataBytes = data
                    }
                    else -> raf.seek(raf.filePointer + chunkSize)
                }
                if (chunkSize % 2 == 1 && raf.filePointer < raf.length()) {
                    raf.skipBytes(1)
                }
            }

            val raw = dataBytes ?: throw IllegalArgumentException("WAV missing data chunk")
            require(bitsPerSample == 16) { "Only 16-bit WAV supported directly" }

            val frameBytes = channels * 2
            val frameCount = raw.size / frameBytes
            val mono = FloatArray(frameCount)
            val invScale = 1.0f / (channels * 32768.0f)
            var pos = 0
            for (f in 0 until frameCount) {
                var sum = 0
                for (c in 0 until channels) {
                    val sample = ((raw[pos + 1].toInt() shl 8) or (raw[pos].toInt() and 0xFF)).toShort()
                    sum += sample.toInt()
                    pos += 2
                }
                mono[f] = sum * invScale
            }
            val pcm16k = resampleLinear(mono, sampleRate, TARGET_SAMPLE_RATE)
            val durationMs = (pcm16k.size.toLong() * 1000L) / TARGET_SAMPLE_RATE
            return DecodedAudio(pcm16k = pcm16k, durationMs = durationMs)
        }
    }

    fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate <= 0 || srcRate == dstRate) return input
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = ((input.size.toDouble() / ratio).toInt()).coerceAtLeast(1)
        val out = FloatArray(outLen)
        val lastIdx = input.size - 1

        if (ratio > 1.5) {
            // Downsampling: triangular window anti-aliasing filter around each target sample
            val radius = (ratio * 0.5).toInt().coerceAtLeast(1)
            for (i in 0 until outLen) {
                val center = i * ratio
                val cInt = center.toInt()
                val start = (cInt - radius).coerceAtLeast(0)
                val end = min(lastIdx, cInt + radius)
                var sum = 0.0
                var weightSum = 0.0
                for (j in start..end) {
                    val dist = kotlin.math.abs(j - center) / (radius + 0.5)
                    val w = (1.0 - dist).coerceAtLeast(0.0)
                    sum += input[j] * w
                    weightSum += w
                }
                out[i] = if (weightSum > 0.0) (sum / weightSum).toFloat() else input[cInt.coerceIn(0, lastIdx)]
            }
        } else {
            for (i in 0 until outLen) {
                val pos = i * ratio
                val idx = pos.toInt().coerceIn(0, lastIdx)
                val next = min(idx + 1, lastIdx)
                val frac = (pos - idx).toFloat()
                out[i] = input[idx] * (1f - frac) + input[next] * frac
            }
        }
        return out
    }

    private fun readLeShort(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)

    private fun readLeInt(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)
}
