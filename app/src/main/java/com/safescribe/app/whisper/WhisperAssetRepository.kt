package com.safescribe.app.whisper

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * Unpacks bundled Whisper Base INT8 ONNX model files from APK assets into internal storage once
 * so ONNX Runtime can load them directly via file path (memory-mapped) with minimal RAM overhead.
 * Works cleanly with compressed APK assets so Google Play download size stays ~100 MB.
 */
class WhisperAssetRepository(private val context: Context) {

    private val modelDir = File(context.filesDir, "whisper_base_int8")
    private val stampFile = File(modelDir, ".extracted_version")

    @Volatile
    private var cachedEngine: WhisperOnnxEngine? = null

    @Synchronized
    fun getOrCreateEngine(): WhisperOnnxEngine {
        cachedEngine?.let { return it }
        val alreadyExtracted = stampFile.exists() &&
            runCatching { stampFile.readText().trim() == MODEL_VERSION }.getOrDefault(false)

        val encoder = ensureAssetExtracted(ENCODER_ASSET, force = !alreadyExtracted)
        val decoder = ensureAssetExtracted(DECODER_ASSET, force = !alreadyExtracted)
        val tokens = ensureAssetExtracted(TOKENS_ASSET, force = !alreadyExtracted)

        if (!alreadyExtracted) {
            runCatching { stampFile.writeText(MODEL_VERSION) }
        }

        val engine = WhisperOnnxEngine(
            encoderFile = encoder,
            decoderFile = decoder,
            tokensFile = tokens
        )
        cachedEngine = engine
        return engine
    }

    private fun ensureAssetExtracted(fileName: String, force: Boolean): File {
        if (!modelDir.exists()) modelDir.mkdirs()
        val target = File(modelDir, fileName)
        if (!force && target.exists() && target.length() > 0L) {
            return target
        }

        val assetPath = "$ASSET_SUBDIR/$fileName"
        val tmp = File(modelDir, "$fileName.tmp")
        context.assets.open(assetPath).use { input ->
            FileOutputStream(tmp).use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
                output.flush()
            }
        }
        if (target.exists()) target.delete()
        tmp.renameTo(target)
        return target
    }

    fun release() {
        cachedEngine?.close()
        cachedEngine = null
    }

    companion object {
        private const val MODEL_VERSION = "whisper-base-int8-v1"
        private const val ASSET_SUBDIR = "whisper"
        const val ENCODER_ASSET = "base-encoder.int8.onnx"
        const val DECODER_ASSET = "base-decoder.int8.onnx"
        const val TOKENS_ASSET = "base-tokens.txt"
    }
}
