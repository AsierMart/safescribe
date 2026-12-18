package com.safescribe.app

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WhisperModelInspectorTest {

    @Test
    fun inspectWhisperBaseOnnxMetadataAndTensors() {
        val assetsDir = File("src/main/assets/whisper")
        val encoderFile = File(assetsDir, "base-encoder.int8.onnx")
        val decoderFile = File(assetsDir, "base-decoder.int8.onnx")
        val tokensFile = File(assetsDir, "base-tokens.txt")

        assertTrue("Encoder missing: ${encoderFile.absolutePath}", encoderFile.exists())
        assertTrue("Decoder missing: ${decoderFile.absolutePath}", decoderFile.exists())
        assertTrue("Tokens missing: ${tokensFile.absolutePath}", tokensFile.exists())

        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions()

        env.createSession(encoderFile.absolutePath, opts).use { enc ->
            println("=== ENCODER INPUTS ===")
            enc.inputInfo.forEach { (k, v) -> println("  $k -> ${v.info}") }
            println("=== ENCODER OUTPUTS ===")
            enc.outputInfo.forEach { (k, v) -> println("  $k -> ${v.info}") }
            println("=== ENCODER METADATA ===")
            enc.metadata.customMetadata.forEach { (k, v) -> println("  $k = $v") }
        }

        env.createSession(decoderFile.absolutePath, opts).use { dec ->
            println("=== DECODER INPUTS ===")
            dec.inputInfo.forEach { (k, v) -> println("  $k -> ${v.info}") }
            println("=== DECODER OUTPUTS ===")
            dec.outputInfo.forEach { (k, v) -> println("  $k -> ${v.info}") }
            println("=== DECODER METADATA ===")
            dec.metadata.customMetadata.forEach { (k, v) -> println("  $k = $v") }
        }
    }
}
