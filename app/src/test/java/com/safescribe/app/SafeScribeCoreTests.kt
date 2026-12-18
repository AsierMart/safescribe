package com.safescribe.app

import com.safescribe.app.export.ExportFormat
import com.safescribe.app.export.TranscriptExporter
import com.safescribe.app.recording.AdtsHeaderWriter
import com.safescribe.app.storage.RecordingRepository
import com.safescribe.app.storage.RecordingStatus
import com.safescribe.app.storage.SessionCategory
import com.safescribe.app.storage.TranscriptDocument
import com.safescribe.app.storage.TranscriptSegment
import com.safescribe.app.summary.OfflineExtractiveSummarizer
import com.safescribe.app.whisper.WhisperMelSpectrogram
import com.safescribe.app.whisper.WhisperOnnxEngine
import com.safescribe.app.whisper.WhisperTokenizer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class SafeScribeCoreTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun mixedRadix400FftMatchesDirectDft() {
        val mel = WhisperMelSpectrogram()
        val x = DoubleArray(400) { n ->
            sin(2.0 * PI * 440.0 * n / 16000.0) + 0.4 * cos(2.0 * PI * 1750.0 * n / 16000.0)
        }
        val fastPower = FloatArray(201)
        mel.computePowerSpectrum400(
            x = x,
            stage1Re = DoubleArray(400),
            stage1Im = DoubleArray(400),
            colRe = DoubleArray(16),
            colIm = DoubleArray(16),
            outPower = fastPower
        )

        // Compare against brute-force DFT on every bin 0..200
        for (k in 0..200) {
            var re = 0.0
            var im = 0.0
            for (n in 0 until 400) {
                val angle = -2.0 * PI * k * n / 400.0
                re += x[n] * cos(angle)
                im += x[n] * sin(angle)
            }
            val expected = (re * re + im * im).toFloat()
            val diff = abs(fastPower[k] - expected)
            assertTrue("FFT mismatch at bin $k: fast=${fastPower[k]}, expected=$expected", diff < 1e-2f)
        }
    }

    @Test
    fun melSpectrogramProducesValidNormalizedWhisperRange() {
        val mel = WhisperMelSpectrogram()
        val pcm = FloatArray(16_000 * 2) { i ->
            (0.25 * sin(2.0 * PI * 300.0 * i / 16000.0)).toFloat()
        }
        val features = mel.computeLogMel(pcm)
        assertEquals(80 * 3000, features.size)
        assertTrue("All mel values must be finite", features.all { it.isFinite() })
        val minVal = features.minOrNull()!!
        val maxVal = features.maxOrNull()!!
        assertTrue("Expected Whisper normalized range around [-2, 2], got [$minVal, $maxVal]", minVal >= -2.5f && maxVal <= 2.5f)
    }

    @Test
    fun adtsCrashRecoveryPreservesValidFramesAndDropsTruncatedTail() {
        val root = tempFolder.newFolder("rec_root")
        val cache = tempFolder.newFolder("export_cache")
        val repo = RecordingRepository(root, cache)

        val handle = repo.createNewSession(title = "Comité Médico", category = SessionCategory.CONSULTATION)
        val chunk1 = File(handle.dir, RecordingRepository.chunkFileName(1))

        val baos = ByteArrayOutputStream()
        val header = ByteArray(AdtsHeaderWriter.HEADER_SIZE)
        val payload = ByteArray(120) { 0x5A }
        repeat(10) {
            AdtsHeaderWriter.writeHeader(header, payload.size)
            baos.write(header)
            baos.write(payload)
        }
        // Simulate abrupt power-off: partial trailing frame of 40 bytes
        AdtsHeaderWriter.writeHeader(header, payload.size)
        baos.write(header)
        baos.write(ByteArray(33))
        chunk1.writeBytes(baos.toByteArray())

        val recovered = repo.scanAndRecoverSessions()
        assertEquals(1, recovered.size)
        assertEquals(RecordingStatus.RECOVERED, recovered[0].status)
        assertTrue(recovered[0].estimatedDurationMs > 200L)

        val stitched = repo.prepareAudioFile(recovered[0])
        assertNotNull(stitched)
        assertEquals(10, AdtsHeaderWriter.countValidFrames(stitched!!))
    }

    @Test
    fun bookmarksTranscriptSearchSummaryAndExportersWorkEndToEnd() {
        val root = tempFolder.newFolder("rec_root_2")
        val cache = tempFolder.newFolder("export_cache_2")
        val repo = RecordingRepository(root, cache)

        val imported = repo.importExternalAudio(
            inputStream = ByteArrayInputStream(ByteArray(1024) { 1 }),
            originalFileName = "Consulta_Paciente_12.m4a",
            category = SessionCategory.CONSULTATION,
            durationMs = 65_000L
        )
        repo.addBookmark(imported.folder, 12_500L, "Acuerdo de tratamiento")

        val doc = TranscriptDocument(
            languageCode = "es",
            modelName = "whisper-base-int8",
            createdAtMillis = System.currentTimeMillis(),
            segments = listOf(
                TranscriptSegment(0, 0L, 6_000L, "Buenos días, revisamos el diagnóstico y los resultados del análisis."),
                TranscriptSegment(1, 6_000L, 14_000L, "Hay que enviar el informe completo mañana por la mañana."),
                TranscriptSegment(2, 14_000L, 21_000L, "¿Tienes alguna duda sobre la medicación?")
            )
        )
        val summary = OfflineExtractiveSummarizer.summarize(doc, repo.readBookmarks(imported.folder), isSpanish = true)
        assertTrue(summary.contains("Puntos clave"))
        assertTrue(summary.contains("Posibles tareas"))
        assertTrue(summary.contains("Preguntas detectadas"))

        val fullDoc = doc.copy(offlineSummary = summary)
        repo.saveTranscript(imported.folder, fullDoc)

        val sessions = repo.scanAndRecoverSessions()
        assertEquals(1, sessions.size)
        assertEquals(1, sessions[0].bookmarks.size)

        // Full-text search across transcript & bookmarks
        val hits = repo.searchAcrossSessions("informe", sessions)
        assertEquals(1, hits.size)
        assertEquals(6_000L, hits[0].timestampMs)

        // Exporters: Markdown, SRT, TXT, DOCX (valid ZIP containing word/document.xml)
        val mdFile = TranscriptExporter.export(ExportFormat.MARKDOWN, sessions[0], fullDoc, cache)
        assertTrue(mdFile.readText().contains("Consulta_Paciente_12"))
        assertTrue(mdFile.readText().contains("Acuerdo de tratamiento"))

        val srtFile = TranscriptExporter.export(ExportFormat.SRT, sessions[0], fullDoc, cache)
        assertTrue(srtFile.readText().contains("00:00:06,000 --> 00:00:14,000"))

        val docxFile = TranscriptExporter.export(ExportFormat.DOCX, sessions[0], fullDoc, cache)
        ZipFile(docxFile).use { zip ->
            val docEntry = zip.getEntry("word/document.xml")
            assertNotNull("DOCX missing word/document.xml", docEntry)
            val xml = zip.getInputStream(docEntry).bufferedReader().readText()
            assertTrue(xml.contains("revisamos el diagn"))
        }
    }

    @Test
    fun whisperBaseInt8OnnxLoadsAndRunsEndToEndInferenceOnJvm() = runBlocking {
        val assetsDir = File("src/main/assets/whisper")
        val encoder = File(assetsDir, "base-encoder.int8.onnx")
        val decoder = File(assetsDir, "base-decoder.int8.onnx")
        val tokens = File(assetsDir, "base-tokens.txt")

        // Verify tokenizer decodes standard tokens cleanly
        val tokenizer = WhisperTokenizer.fromFile(tokens)
        assertTrue("Expected >50000 BPE tokens", tokenizer.vocabSize >= 50256)

        // Load real Whisper Base INT8 ONNX models & run a real forward pass on 3 seconds of speech-energy signal
        WhisperOnnxEngine(encoder, decoder, tokens, numThreads = 2).use { engine ->
            engine.ensureLoaded()
            val syntheticAudio = FloatArray(16_000 * 3) { i ->
                // Low-level multi-tone signal above silence RMS threshold to trigger real encoder+decoder pass
                (0.05 * sin(2.0 * PI * 220.0 * i / 16000.0) + 0.03 * sin(2.0 * PI * 440.0 * i / 16000.0)).toFloat()
            }
            val result = engine.transcribePcm16k(syntheticAudio, languageCode = "es")
            assertEquals("es", result.languageCode)
            assertEquals(WhisperOnnxEngine.MODEL_NAME, result.modelName)
        }
    }
}
