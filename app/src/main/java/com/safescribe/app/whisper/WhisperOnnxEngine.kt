package com.safescribe.app.whisper

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.safescribe.app.storage.TranscriptDocument
import com.safescribe.app.storage.TranscriptSegment
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

data class WhisperProgress(
    val fraction: Float,
    val detectedLanguage: String?,
    val completedSegments: List<TranscriptSegment>
)

/**
 * 100% offline Whisper Base INT8 transcription engine powered by ONNX Runtime (`sherpa-onnx`
 * pre-computed cross-attention KV-cache ONNX architecture).
 *
 * - Runs completely on-device with zero network calls and zero API costs.
 * - Supports automatic language detection across 99 languages or manual language lock (es, en, ...).
 * - Produces accurate timestamped segments (`startMs`, `endMs`) across arbitrarily long meetings
 *   and classes using 30-second sliding windows guided by Whisper timestamp tokens.
 * - Includes energy VAD + no-speech probability gating + repetition loop suppression to prevent
 *   classic Whisper silence hallucinations.
 */
class WhisperOnnxEngine(
    private val encoderFile: File,
    private val decoderFile: File,
    private val tokensFile: File,
    private val numThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
) : AutoCloseable {

    private val melExtractor = WhisperMelSpectrogram()
    private val tokenizer: WhisperTokenizer by lazy { WhisperTokenizer.fromFile(tokensFile) }

    private var env: OrtEnvironment? = null
    private var encoderSession: OrtSession? = null
    private var decoderSession: OrtSession? = null

    // Model architecture constants loaded dynamically from ONNX metadata
    private var nTextLayer = 6
    private var nTextCtx = 448
    private var nTextState = 512
    private var nVocab = 51865
    private var sotToken = 50258
    private var eotToken = 50257
    private var transcribeToken = 50359
    private var noSpeechToken = 50362
    private var noTimestampsToken = 50363
    private var timestampBegin = 50364
    private var langCodeToToken = mapOf<String, Int>()
    private var tokenToLangCode = mapOf<Int, String>()

    // Resolved tensor names (inspected dynamically from the loaded ONNX sessions)
    private var encInputMel = "mel"
    private var encOutCrossK = "n_layer_cross_k"
    private var encOutCrossV = "n_layer_cross_v"

    private var decInTokens = "tokens"
    private var decInSelfK = "in_n_layer_self_k_cache"
    private var decInSelfV = "in_n_layer_self_v_cache"
    private var decInCrossK = "n_layer_cross_k"
    private var decInCrossV = "n_layer_cross_v"
    private var decInOffset = "offset"

    private var decOutLogits = "logits"
    private var decOutSelfK = "out_n_layer_self_k_cache"
    private var decOutSelfV = "out_n_layer_self_v_cache"

    @Synchronized
    fun ensureLoaded() {
        if (encoderSession != null && decoderSession != null) return
        require(encoderFile.exists()) { "Whisper encoder missing: ${encoderFile.absolutePath}" }
        require(decoderFile.exists()) { "Whisper decoder missing: ${decoderFile.absolutePath}" }
        require(tokensFile.exists()) { "Whisper tokens missing: ${tokensFile.absolutePath}" }

        val ortEnv = OrtEnvironment.getEnvironment()
        env = ortEnv

        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(numThreads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }

        val enc = ortEnv.createSession(encoderFile.absolutePath, opts)
        val dec = ortEnv.createSession(decoderFile.absolutePath, opts)
        encoderSession = enc
        decoderSession = dec

        parseMetadataAndTensorNames(enc, dec)
        // Warm tokenizer
        tokenizer.vocabSize
    }

    private fun parseMetadataAndTensorNames(enc: OrtSession, dec: OrtSession) {
        val meta = enc.metadata.customMetadata
        nTextLayer = meta["n_text_layer"]?.toIntOrNull() ?: 6
        nTextCtx = meta["n_text_ctx"]?.toIntOrNull() ?: 448
        nTextState = meta["n_text_state"]?.toIntOrNull() ?: 512
        nVocab = meta["n_vocab"]?.toIntOrNull() ?: 51865
        sotToken = meta["sot"]?.toIntOrNull() ?: 50258
        eotToken = meta["eot"]?.toIntOrNull() ?: 50257
        transcribeToken = meta["transcribe"]?.toIntOrNull() ?: 50359
        noSpeechToken = meta["no_speech"]?.toIntOrNull() ?: 50362
        noTimestampsToken = meta["no_timestamps"]?.toIntOrNull() ?: 50363
        timestampBegin = noTimestampsToken + 1

        val codes = meta["all_language_codes"]?.split(",")?.map { it.trim() }.orEmpty()
        val toks = meta["all_language_tokens"]?.split(",")?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
        if (codes.size == toks.size && codes.isNotEmpty()) {
            val c2t = LinkedHashMap<String, Int>(codes.size)
            val t2c = LinkedHashMap<Int, String>(codes.size)
            for (i in codes.indices) {
                c2t[codes[i]] = toks[i]
                t2c[toks[i]] = codes[i]
            }
            langCodeToToken = c2t
            tokenToLangCode = t2c
        } else {
            langCodeToToken = mapOf("en" to 50259, "es" to 50262, "fr" to 50265, "de" to 50261, "pt" to 50267, "it" to 50274)
            tokenToLangCode = langCodeToToken.entries.associate { (k, v) -> v to k }
        }

        encInputMel = enc.inputNames.firstOrNull() ?: "mel"
        encOutCrossK = enc.outputNames.firstOrNull { it.contains("cross_k") } ?: "n_layer_cross_k"
        encOutCrossV = enc.outputNames.firstOrNull { it.contains("cross_v") } ?: "n_layer_cross_v"

        decInTokens = dec.inputNames.firstOrNull { it.contains("token") } ?: "tokens"
        decInSelfK = dec.inputNames.firstOrNull { it.contains("self_k") } ?: "in_n_layer_self_k_cache"
        decInSelfV = dec.inputNames.firstOrNull { it.contains("self_v") } ?: "in_n_layer_self_v_cache"
        decInCrossK = dec.inputNames.firstOrNull { it.contains("cross_k") } ?: "n_layer_cross_k"
        decInCrossV = dec.inputNames.firstOrNull { it.contains("cross_v") } ?: "n_layer_cross_v"
        decInOffset = dec.inputNames.firstOrNull { it.contains("offset") } ?: "offset"

        decOutLogits = dec.outputNames.firstOrNull { it.contains("logit") } ?: "logits"
        decOutSelfK = dec.outputNames.firstOrNull { it.contains("self_k") } ?: "out_n_layer_self_k_cache"
        decOutSelfV = dec.outputNames.firstOrNull { it.contains("self_v") } ?: "out_n_layer_self_v_cache"
    }

    /**
     * Transcribes 16 kHz mono PCM [-1, 1] into timestamped segments.
     *
     * @param languageCode `"auto"` for automatic detection, or ISO-639-1 code (`"es"`, `"en"`, etc.)
     */
    suspend fun transcribePcm16k(
        pcm16k: FloatArray,
        languageCode: String = "auto",
        onProgress: (WhisperProgress) -> Unit = {}
    ): TranscriptDocument {
        ensureLoaded()
        if (pcm16k.isEmpty()) {
            return TranscriptDocument(
                languageCode = if (languageCode == "auto") "es" else languageCode,
                modelName = MODEL_NAME,
                createdAtMillis = System.currentTimeMillis(),
                segments = emptyList()
            )
        }

        val totalSamples = pcm16k.size
        val allSegments = mutableListOf<TranscriptSegment>()
        var sampleCursor = 0
        var resolvedLang = if (languageCode == "auto") null else languageCode

        onProgress(WhisperProgress(0.02f, resolvedLang, emptyList()))

        while (sampleCursor < totalSamples) {
            currentCoroutineContext().ensureActive()

            val windowLen = min(WhisperMelSpectrogram.N_SAMPLES, totalSamples - sampleCursor)
            val windowStartMs = (sampleCursor.toLong() * 1000L) / WhisperMelSpectrogram.SAMPLE_RATE
            val windowDurMs = (windowLen.toLong() * 1000L) / WhisperMelSpectrogram.SAMPLE_RATE

            // Quick silence check to avoid wasting CPU or hallucinating on dead air
            if (computeRms(pcm16k, sampleCursor, windowLen) < SILENCE_RMS_THRESHOLD) {
                sampleCursor += windowLen
                val frac = (sampleCursor.toFloat() / totalSamples.toFloat()).coerceIn(0f, 1f)
                onProgress(WhisperProgress(frac, resolvedLang, allSegments.toList()))
                continue
            }

            val mel = melExtractor.computeLogMel(pcm16k, sampleCursor, windowLen)
            val chunkResult = decodeChunk(
                mel = mel,
                chunkStartMs = windowStartMs,
                chunkDurationMs = windowDurMs,
                forcedLangCode = resolvedLang
            )

            if (resolvedLang == null && chunkResult.detectedLang != null) {
                resolvedLang = chunkResult.detectedLang
            }

            for (seg in chunkResult.segments) {
                val cleaned = cleanSegmentText(seg.text)
                if (cleaned.isNotEmpty() && !isLikelyHallucination(cleaned)) {
                    allSegments.add(seg.copy(index = allSegments.size, text = cleaned))
                }
            }

            val advanceSamples = if (chunkResult.advanceMs in 1500L until (windowDurMs - 500L)) {
                ((chunkResult.advanceMs * WhisperMelSpectrogram.SAMPLE_RATE) / 1000L).toInt()
                    .coerceIn(WhisperMelSpectrogram.SAMPLE_RATE, windowLen)
            } else {
                windowLen
            }
            sampleCursor += advanceSamples

            val frac = (sampleCursor.toFloat() / totalSamples.toFloat()).coerceIn(0f, 1f)
            onProgress(WhisperProgress(frac, resolvedLang, allSegments.toList()))
        }

        return TranscriptDocument(
            languageCode = resolvedLang ?: "es",
            modelName = MODEL_NAME,
            createdAtMillis = System.currentTimeMillis(),
            segments = allSegments
        )
    }

    private data class ChunkDecodeResult(
        val detectedLang: String?,
        val segments: List<TranscriptSegment>,
        val advanceMs: Long
    )

    private fun decodeChunk(
        mel: FloatArray,
        chunkStartMs: Long,
        chunkDurationMs: Long,
        forcedLangCode: String?
    ): ChunkDecodeResult {
        val ortEnv = requireNotNull(env)
        val enc = requireNotNull(encoderSession)
        val dec = requireNotNull(decoderSession)

        val melTensor = OnnxTensor.createTensor(
            ortEnv,
            FloatBuffer.wrap(mel),
            longArrayOf(1L, WhisperMelSpectrogram.N_MELS.toLong(), WhisperMelSpectrogram.N_FRAMES.toLong())
        )

        val encResult = try {
            enc.run(mapOf(encInputMel to melTensor))
        } finally {
            melTensor.close()
        }

        encResult.use { encOut ->
            val crossK = encOut.get(encOutCrossK).get() as OnnxTensor
            val crossV = encOut.get(encOutCrossV).get() as OnnxTensor

            val cacheShape = longArrayOf(
                nTextLayer.toLong(),
                1L,
                nTextCtx.toLong(),
                nTextState.toLong()
            )
            val cacheSize = nTextLayer * nTextCtx * nTextState

            // Detect language on first chunk if not forced
            val chosenLangCode = forcedLangCode ?: detectLanguage(ortEnv, dec, crossK, crossV, cacheShape, cacheSize)
            val langToken = langCodeToToken[chosenLangCode] ?: langCodeToToken["es"] ?: 50262

            // Initial prompt: [sot, lang, transcribe] (timestamps enabled!)
            val prompt = longArrayOf(sotToken.toLong(), langToken.toLong(), transcribeToken.toLong())

            var selfK = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(FloatArray(cacheSize)), cacheShape)
            var selfV = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(FloatArray(cacheSize)), cacheShape)

            val generatedTokens = ArrayList<Int>(160)
            var offset = 0L
            var maxTimestampTokenSeen = timestampBegin
            val maxSteps = min(MAX_TOKENS_PER_CHUNK, nTextCtx - prompt.size - 1)

            try {
                // First pass with full prompt [sot, lang, transcribe]
                val firstStep = runDecoderStep(
                    ortEnv, dec, prompt, selfK, selfV, crossK, crossV, offset
                )
                selfK.close()
                selfV.close()
                selfK = firstStep.nextSelfK
                selfV = firstStep.nextSelfV
                offset += prompt.size

                var logits = firstStep.lastLogits

                // Check no_speech probability on initial step
                val noSpeechProb = softmaxProbAt(logits, noSpeechToken)
                if (noSpeechProb > NO_SPEECH_THRESHOLD) {
                    return ChunkDecodeResult(chosenLangCode, emptyList(), chunkDurationMs)
                }

                // Autoregressive greedy decoding with Whisper timestamp rules
                val singleTokenArr = LongArray(1)
                for (step in 0 until maxSteps) {
                    val nextToken = selectNextToken(
                        logits = logits,
                        generated = generatedTokens,
                        lastTimestampToken = maxTimestampTokenSeen,
                        maxTimestampToken = timestampBegin + ((chunkDurationMs + 1000L) / 20L).toInt().coerceAtMost(1500)
                    )

                    if (nextToken == eotToken) break

                    generatedTokens.add(nextToken)
                    if (nextToken >= timestampBegin && nextToken > maxTimestampTokenSeen) {
                        maxTimestampTokenSeen = nextToken
                    }

                    // Detect stuck repetition loops early
                    if (isRepetitionLoop(generatedTokens)) break

                    singleTokenArr[0] = nextToken.toLong()
                    val stepOut = runDecoderStep(
                        ortEnv, dec, singleTokenArr, selfK, selfV, crossK, crossV, offset
                    )
                    selfK.close()
                    selfV.close()
                    selfK = stepOut.nextSelfK
                    selfV = stepOut.nextSelfV
                    offset += 1L
                    logits = stepOut.lastLogits
                }
            } finally {
                runCatching { selfK.close() }
                runCatching { selfV.close() }
            }

            return parseTimestampedSegments(
                tokens = generatedTokens,
                chunkStartMs = chunkStartMs,
                chunkDurationMs = chunkDurationMs,
                detectedLang = chosenLangCode
            )
        }
    }

    private fun detectLanguage(
        ortEnv: OrtEnvironment,
        dec: OrtSession,
        crossK: OnnxTensor,
        crossV: OnnxTensor,
        cacheShape: LongArray,
        cacheSize: Int
    ): String {
        val selfK = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(FloatArray(cacheSize)), cacheShape)
        val selfV = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(FloatArray(cacheSize)), cacheShape)
        try {
            val step = runDecoderStep(
                ortEnv, dec, longArrayOf(sotToken.toLong()), selfK, selfV, crossK, crossV, 0L
            )
            step.nextSelfK.close()
            step.nextSelfV.close()
            val logits = step.lastLogits
            var bestToken = 50262 // es fallback
            var bestVal = Float.NEGATIVE_INFINITY
            for (langTok in tokenToLangCode.keys) {
                if (langTok in logits.indices && logits[langTok] > bestVal) {
                    bestVal = logits[langTok]
                    bestToken = langTok
                }
            }
            return tokenToLangCode[bestToken] ?: "es"
        } finally {
            selfK.close()
            selfV.close()
        }
    }

    private data class DecoderStepOutput(
        val lastLogits: FloatArray,
        val nextSelfK: OnnxTensor,
        val nextSelfV: OnnxTensor
    )

    private fun runDecoderStep(
        ortEnv: OrtEnvironment,
        dec: OrtSession,
        tokens: LongArray,
        selfK: OnnxTensor,
        selfV: OnnxTensor,
        crossK: OnnxTensor,
        crossV: OnnxTensor,
        offset: Long
    ): DecoderStepOutput {
        val tokensTensor = OnnxTensor.createTensor(
            ortEnv,
            LongBuffer.wrap(tokens),
            longArrayOf(1L, tokens.size.toLong())
        )
        val offsetTensor = OnnxTensor.createTensor(
            ortEnv,
            LongBuffer.wrap(longArrayOf(offset)),
            longArrayOf(1L)
        )

        val inputs = HashMap<String, OnnxTensor>(6).apply {
            put(decInTokens, tokensTensor)
            put(decInSelfK, selfK)
            put(decInSelfV, selfV)
            put(decInCrossK, crossK)
            put(decInCrossV, crossV)
            put(decInOffset, offsetTensor)
        }

        val result = try {
            dec.run(inputs)
        } finally {
            tokensTensor.close()
            offsetTensor.close()
        }

        // Extract logits for the last token position and copy updated KV caches so result can be closed cleanly
        result.use { res ->
            val logitsTensor = res.get(decOutLogits).get() as OnnxTensor
            val logitsBuf = logitsTensor.floatBuffer
            val vocab = nVocab
            val startPos = (tokens.size - 1) * vocab
            val lastLogits = FloatArray(vocab)
            logitsBuf.position(startPos)
            logitsBuf.get(lastLogits, 0, vocab)

            val outKTensor = res.get(decOutSelfK).get() as OnnxTensor
            val outVTensor = res.get(decOutSelfV).get() as OnnxTensor
            val kShape = outKTensor.info.shape
            val kArr = FloatArray(outKTensor.floatBuffer.remaining())
            outKTensor.floatBuffer.get(kArr)
            val vArr = FloatArray(outVTensor.floatBuffer.remaining())
            outVTensor.floatBuffer.get(vArr)

            val nextK = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(kArr), kShape)
            val nextV = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(vArr), kShape)
            return DecoderStepOutput(lastLogits, nextK, nextV)
        }
    }

    private fun selectNextToken(
        logits: FloatArray,
        generated: List<Int>,
        lastTimestampToken: Int,
        maxTimestampToken: Int
    ): Int {
        // Suppress non-printable control tokens (keep text tokens < eot, eot, and timestamps >= timestampBegin)
        for (i in (eotToken + 1) until timestampBegin) {
            if (i in logits.indices) logits[i] = Float.NEGATIVE_INFINITY
        }

        val lastWasTimestamp = generated.isNotEmpty() && generated.last() >= timestampBegin
        val penultimateWasTimestamp = generated.size < 2 || generated[generated.size - 2] >= timestampBegin

        if (generated.isEmpty()) {
            // First token MUST be an opening timestamp (within first 1.5s to stay grounded)
            val maxInitTs = min(timestampBegin + 75, maxTimestampToken).coerceAtMost(logits.lastIndex)
            var best = timestampBegin
            var bestVal = Float.NEGATIVE_INFINITY
            for (t in timestampBegin..maxInitTs) {
                if (logits[t] > bestVal) {
                    bestVal = logits[t]
                    best = t
                }
            }
            return best
        }

        if (lastWasTimestamp) {
            if (penultimateWasTimestamp) {
                // Two timestamps in a row (or initial timestamp): must generate text now, suppress timestamps & eot
                for (t in timestampBegin until logits.size) logits[t] = Float.NEGATIVE_INFINITY
                logits[eotToken] = Float.NEGATIVE_INFINITY
            } else {
                // Single closing timestamp: must emit either EOT or another timestamp (opening next segment)
                for (t in 0 until eotToken) logits[t] = Float.NEGATIVE_INFINITY
            }
        }

        // Timestamps must be monotonic (>= lastTimestampToken) and within chunk duration
        val upperTs = maxTimestampToken.coerceIn(timestampBegin, logits.lastIndex)
        for (t in timestampBegin until lastTimestampToken) {
            if (t in logits.indices) logits[t] = Float.NEGATIVE_INFINITY
        }
        for (t in (upperTs + 1) until logits.size) {
            logits[t] = Float.NEGATIVE_INFINITY
        }

        // Standard Whisper rule: if sum of timestamp probabilities > max text token probability, pick best timestamp
        var bestTextIdx = eotToken
        var bestTextVal = logits[eotToken]
        for (i in 0 until eotToken) {
            if (logits[i] > bestTextVal) {
                bestTextVal = logits[i]
                bestTextIdx = i
            }
        }

        var bestTsIdx = -1
        var bestTsVal = Float.NEGATIVE_INFINITY
        for (t in lastTimestampToken..upperTs) {
            if (logits[t] > bestTsVal) {
                bestTsVal = logits[t]
                bestTsIdx = t
            }
        }

        return if (bestTsIdx >= 0 && bestTsVal > bestTextVal) bestTsIdx else bestTextIdx
    }

    private fun parseTimestampedSegments(
        tokens: List<Int>,
        chunkStartMs: Long,
        chunkDurationMs: Long,
        detectedLang: String
    ): ChunkDecodeResult {
        val segments = mutableListOf<TranscriptSegment>()
        var segStartRelMs = 0L
        var lastClosedRelMs = 0L
        val currentTextTokens = ArrayList<Int>()

        for (tok in tokens) {
            if (tok >= timestampBegin) {
                val relMs = ((tok - timestampBegin) * 20L).coerceIn(0L, chunkDurationMs)
                if (currentTextTokens.isEmpty()) {
                    segStartRelMs = relMs
                } else {
                    val text = tokenizer.decodeTokens(currentTextTokens).trim()
                    if (text.isNotEmpty()) {
                        val endRel = relMs.coerceAtLeast(segStartRelMs + 200L).coerceAtMost(chunkDurationMs)
                        segments.add(
                            TranscriptSegment(
                                index = segments.size,
                                startMs = chunkStartMs + segStartRelMs,
                                endMs = chunkStartMs + endRel,
                                text = text
                            )
                        )
                        lastClosedRelMs = endRel
                    }
                    currentTextTokens.clear()
                    segStartRelMs = relMs
                }
            } else if (tok < eotToken) {
                currentTextTokens.add(tok)
            }
        }

        // Trailing unclosed text at end of chunk
        if (currentTextTokens.isNotEmpty()) {
            val text = tokenizer.decodeTokens(currentTextTokens).trim()
            if (text.isNotEmpty()) {
                segments.add(
                    TranscriptSegment(
                        index = segments.size,
                        startMs = chunkStartMs + segStartRelMs,
                        endMs = chunkStartMs + chunkDurationMs,
                        text = text
                    )
                )
            }
        }

        // If we closed a segment before the end of a full 30s chunk and had unclosed trailing text,
        // seek to the last closed timestamp so the cut sentence is decoded cleanly in the next window.
        val advanceMs = if (currentTextTokens.isNotEmpty() && lastClosedRelMs > 3000L && chunkDurationMs >= 29_000L) {
            // Drop the potentially half-cut trailing segment so the next window transcribes it completely
            if (segments.size > 1) segments.removeAt(segments.lastIndex)
            lastClosedRelMs
        } else {
            chunkDurationMs
        }

        return ChunkDecodeResult(detectedLang, segments, advanceMs)
    }

    private fun softmaxProbAt(logits: FloatArray, index: Int): Float {
        if (index !in logits.indices) return 0f
        var maxVal = Float.NEGATIVE_INFINITY
        for (v in logits) if (v > maxVal) maxVal = v
        var sum = 0.0
        for (v in logits) {
            if (v > maxVal - 30f) sum += exp((v - maxVal).toDouble())
        }
        val num = exp((logits[index] - maxVal).toDouble())
        return if (sum > 0.0) (num / sum).toFloat() else 0f
    }

    private fun isRepetitionLoop(tokens: List<Int>): Boolean {
        val textOnly = tokens.filter { it < eotToken }
        val n = textOnly.size
        if (n < 12) return false
        // Check repeated 1..6-token cycles at tail
        for (period in 1..6) {
            if (n >= period * 4) {
                var repeated = true
                for (k in 0 until period * 3) {
                    if (textOnly[n - 1 - k] != textOnly[n - 1 - k - period]) {
                        repeated = false
                        break
                    }
                }
                if (repeated) return true
            }
        }
        return false
    }

    private fun computeRms(pcm: FloatArray, offset: Int, len: Int): Float {
        if (len <= 0) return 0f
        var sumSq = 0.0
        val step = 4
        var count = 0
        var i = offset
        val end = offset + len
        while (i < end) {
            val s = pcm[i].toDouble()
            sumSq += s * s
            count++
            i += step
        }
        return if (count > 0) sqrt(sumSq / count).toFloat() else 0f
    }

    private fun cleanSegmentText(raw: String): String {
        return raw.replace(Regex("\\s+"), " ").trim()
    }

    private fun isLikelyHallucination(text: String): Boolean {
        val lower = text.lowercase().trim().trimEnd('.', '!', '?', ',')
        if (lower.length <= 1) return true
        return lower in HALLUCINATION_PHRASES
    }

    override fun close() {
        runCatching { encoderSession?.close() }
        runCatching { decoderSession?.close() }
        encoderSession = null
        decoderSession = null
    }

    companion object {
        const val MODEL_NAME = "whisper-base-int8"
        private const val MAX_TOKENS_PER_CHUNK = 224
        private const val SILENCE_RMS_THRESHOLD = 0.0022f
        private const val NO_SPEECH_THRESHOLD = 0.72f

        private val HALLUCINATION_PHRASES = setOf(
            "gracias por ver el vídeo",
            "gracias por ver el video",
            "subtítulos realizados por la comunidad de amara.org",
            "subtítulos por la comunidad de amara.org",
            "suscríbete al canal",
            "thank you for watching",
            "thanks for watching",
            "you",
            "mbc 뉴스 이덕영입니다"
        )
    }
}
