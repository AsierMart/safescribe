package com.safescribe.app.recording

import java.io.File
import java.io.FileInputStream
import java.io.OutputStream

/**
 * Writes 7-byte MPEG-4 ADTS headers for raw AAC-LC frames and scans/sanitizes ADTS streams.
 *
 * Each ADTS frame (~23.22 ms at 44.1 kHz) is self-contained, so an ADTS-framed `.aac` file
 * remains playable and transcribable up to the last flushed frame even if battery dies or
 * the phone shuts down abruptly.
 */
object AdtsHeaderWriter {

    const val HEADER_SIZE = 7
    const val PROFILE_AAC_LC = 2
    const val SAMPLE_RATE_44100 = 44100
    const val FREQ_INDEX_44100 = 4
    const val CHANNEL_CONFIG_MONO = 1
    const val SAMPLES_PER_AAC_FRAME = 1024

    fun writeHeader(
        buffer: ByteArray,
        rawFrameSizeBytes: Int,
        profile: Int = PROFILE_AAC_LC,
        freqIdx: Int = FREQ_INDEX_44100,
        channelConfig: Int = CHANNEL_CONFIG_MONO
    ) {
        require(buffer.size >= HEADER_SIZE) { "Header buffer must be at least $HEADER_SIZE bytes" }
        require(rawFrameSizeBytes > 0) { "Raw frame size must be positive" }

        val packetLen = rawFrameSizeBytes + HEADER_SIZE
        require(packetLen <= 0x1FFF) { "ADTS packet length $packetLen exceeds 13-bit max (8191)" }

        buffer[0] = 0xFF.toByte()
        buffer[1] = 0xF1.toByte()
        buffer[2] = (((profile - 1) shl 6) or (freqIdx shl 2) or (channelConfig shr 2)).toByte()
        buffer[3] = (((channelConfig and 0x03) shl 6) or ((packetLen shr 11) and 0x03)).toByte()
        buffer[4] = ((packetLen shr 3) and 0xFF).toByte()
        buffer[5] = (((packetLen and 0x07) shl 5) or 0x1F).toByte()
        buffer[6] = 0xFC.toByte()
    }

    fun countValidFrames(file: File): Int {
        if (!file.exists() || file.length() < HEADER_SIZE) return 0
        return countValidFrames(file.readBytes())
    }

    fun countValidFrames(bytes: ByteArray): Int {
        var offset = 0
        var frames = 0
        while (offset + HEADER_SIZE <= bytes.size) {
            val frameLength = parseAdtsFrameLength(bytes, offset)
            if (frameLength < HEADER_SIZE) {
                offset++
                continue
            }
            if (offset + frameLength > bytes.size) {
                break
            }
            frames++
            offset += frameLength
        }
        return frames
    }

    fun copyValidFrames(sourceFile: File, output: OutputStream): Int {
        if (!sourceFile.exists() || sourceFile.length() < HEADER_SIZE) return 0
        val bytes = FileInputStream(sourceFile).use { it.readBytes() }
        var offset = 0
        var frames = 0
        while (offset + HEADER_SIZE <= bytes.size) {
            val frameLength = parseAdtsFrameLength(bytes, offset)
            if (frameLength < HEADER_SIZE) {
                offset++
                continue
            }
            if (offset + frameLength > bytes.size) {
                break
            }
            output.write(bytes, offset, frameLength)
            frames++
            offset += frameLength
        }
        return frames
    }

    fun framesToDurationMs(frameCount: Int, sampleRate: Int = SAMPLE_RATE_44100): Long {
        if (frameCount <= 0 || sampleRate <= 0) return 0L
        return (frameCount.toLong() * SAMPLES_PER_AAC_FRAME * 1000L) / sampleRate
    }

    private fun parseAdtsFrameLength(bytes: ByteArray, offset: Int): Int {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        if (b0 != 0xFF || (b1 and 0xF6) != 0xF0) return -1

        val b3 = bytes[offset + 3].toInt() and 0xFF
        val b4 = bytes[offset + 4].toInt() and 0xFF
        val b5 = bytes[offset + 5].toInt() and 0xFF
        return ((b3 and 0x03) shl 11) or (b4 shl 3) or ((b5 and 0xE0) shr 5)
    }
}
