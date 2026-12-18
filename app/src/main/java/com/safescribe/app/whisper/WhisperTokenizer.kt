package com.safescribe.app.whisper

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Base64

/**
 * Decodes Whisper BPE token IDs using `base-tokens.txt` (`<base64_utf8_bytes> <token_id>`).
 * Concatenates raw UTF-8 bytes across consecutive tokens before converting to String so
 * multi-byte Spanish/Unicode characters (á, é, í, ó, ú, ñ, ¿, ¡, etc.) never split or corrupt.
 */
class WhisperTokenizer(private val tokenBytes: Array<ByteArray?>) {

    val vocabSize: Int get() = tokenBytes.size

    fun decodeTokens(ids: List<Int>): String {
        val baos = ByteArrayOutputStream(ids.size * 4)
        for (id in ids) {
            if (id in tokenBytes.indices) {
                val bytes = tokenBytes[id]
                if (bytes != null && bytes.isNotEmpty()) {
                    baos.write(bytes)
                }
            }
        }
        return baos.toString(Charsets.UTF_8.name())
    }

    companion object {
        fun fromFile(file: File): WhisperTokenizer = file.inputStream().use { fromStream(it) }

        fun fromStream(input: InputStream): WhisperTokenizer {
            val map = HashMap<Int, ByteArray>(50_300)
            var maxId = 0
            val decoder = Base64.getDecoder()

            input.bufferedReader(Charsets.UTF_8).forEachLine { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty()) return@forEachLine
                val spaceIdx = line.lastIndexOf(' ')
                if (spaceIdx <= 0) return@forEachLine
                val b64 = line.substring(0, spaceIdx)
                val id = line.substring(spaceIdx + 1).toIntOrNull() ?: return@forEachLine
                val decoded = runCatching { decoder.decode(b64) }.getOrNull() ?: return@forEachLine
                map[id] = decoded
                if (id > maxId) maxId = id
            }

            val arr = arrayOfNulls<ByteArray>(maxId + 1)
            map.forEach { (id, bytes) ->
                if (id in arr.indices) arr[id] = bytes
            }
            return WhisperTokenizer(arr)
        }
    }
}
