package com.safescribe.app.whisper

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Exact OpenAI Whisper 80-bin Log-Mel Spectrogram extractor in pure Kotlin.
 *
 * Parameters match Whisper strictly:
 * - sampleRate = 16,000 Hz
 * - nFft = 400 (computed via fast 16 x 25 mixed-radix FFT)
 * - hopLength = 160 (10 ms)
 * - nMels = 80 (Slaney mel scale & Slaney area normalization)
 * - nFrames = 3000 (30.0 seconds, padded/trimmed)
 *
 * Output shape: [1, 80, 3000] stored in row-major FloatArray(80 * 3000).
 */
class WhisperMelSpectrogram {

    private val hannWindow = FloatArray(N_FFT) { n ->
        (0.5 * (1.0 - cos(2.0 * PI * n / N_FFT))).toFloat()
    }

    // Slaney mel filterbank [N_MELS][N_FREQ_BINS], stored sparsely as (startBin, weights) for speed
    private val filterStartBin = IntArray(N_MELS)
    private val filterWeights = Array(N_MELS) { FloatArray(0) }

    // Precomputed twiddles for 400-point FFT = 16 (rows) x 25 (cols)
    private val cos25 = Array(25) { k -> DoubleArray(25) { n -> cos(-2.0 * PI * k * n / 25.0) } }
    private val sin25 = Array(25) { k -> DoubleArray(25) { n -> sin(-2.0 * PI * k * n / 25.0) } }
    private val twiddleRe = Array(16) { n1 -> DoubleArray(25) { k2 -> cos(-2.0 * PI * n1 * k2 / 400.0) } }
    private val twiddleIm = Array(16) { n1 -> DoubleArray(25) { k2 -> sin(-2.0 * PI * n1 * k2 / 400.0) } }
    private val cos16 = DoubleArray(8) { k -> cos(-2.0 * PI * k / 16.0) }
    private val sin16 = DoubleArray(8) { k -> sin(-2.0 * PI * k / 16.0) }

    init {
        buildSlaneyMelFilterbank()
    }

    /**
     * Extracts [80 * 3000] Whisper log-mel features from up to 30 seconds of 16 kHz mono PCM [-1, 1].
     */
    fun computeLogMel(pcm16k: FloatArray, offsetSamples: Int = 0, lengthSamples: Int = pcm16k.size - offsetSamples): FloatArray {
        val available = lengthSamples.coerceIn(0, (pcm16k.size - offsetSamples).coerceAtLeast(0))
        val chunkLen = min(available, N_SAMPLES)

        // Reflect-pad by N_FFT/2 = 200 on both sides of the 480,000-sample 30s buffer
        val pad = N_FFT / 2
        val padded = FloatArray(N_SAMPLES + N_FFT)
        if (chunkLen > 0) {
            System.arraycopy(pcm16k, offsetSamples, padded, pad, chunkLen)
        }
        // Left reflect padding
        for (i in 0 until pad) {
            val srcIdx = pad + (pad - i)
            padded[i] = padded[srcIdx]
        }
        // Right reflect padding
        for (i in 0 until pad) {
            val srcIdx = pad + N_SAMPLES - 2 - i
            padded[pad + N_SAMPLES + i] = padded[srcIdx]
        }

        val mel = FloatArray(N_MELS * N_FRAMES)
        val frame = DoubleArray(N_FFT)
        val powerSpec = FloatArray(N_FREQ_BINS)

        // Reusable scratch buffers for 16 x 25 FFT
        val stage1Re = DoubleArray(N_FFT)
        val stage1Im = DoubleArray(N_FFT)
        val colRe = DoubleArray(16)
        val colIm = DoubleArray(16)

        var maxLogVal = Float.NEGATIVE_INFINITY

        for (t in 0 until N_FRAMES) {
            val base = t * HOP_LENGTH
            for (i in 0 until N_FFT) {
                frame[i] = (padded[base + i] * hannWindow[i]).toDouble()
            }

            computePowerSpectrum400(frame, stage1Re, stage1Im, colRe, colIm, powerSpec)

            for (m in 0 until N_MELS) {
                val start = filterStartBin[m]
                val w = filterWeights[m]
                var acc = 0.0f
                for (j in w.indices) {
                    acc += w[j] * powerSpec[start + j]
                }
                val logVal = log10(max(acc, 1e-10f))
                mel[m * N_FRAMES + t] = logVal
                if (logVal > maxLogVal) maxLogVal = logVal
            }
        }

        // OpenAI Whisper dynamic-range clamp & normalization
        val minClamp = maxLogVal - 8.0f
        for (i in mel.indices) {
            val clamped = if (mel[i] < minClamp) minClamp else mel[i]
            mel[i] = (clamped + 4.0f) * 0.25f
        }
        return mel
    }

    /**
     * Exact 400-point DFT via Cooley-Tukey 16 x 25 decomposition, computing bins 0..200.
     * Index n = 16 * n2 + n1 (n1 in 0..15, n2 in 0..24)
     * Output k = 25 * k1 + k2 (k1 in 0..15, k2 in 0..24)
     */
    internal fun computePowerSpectrum400(
        x: DoubleArray,
        stage1Re: DoubleArray,
        stage1Im: DoubleArray,
        colRe: DoubleArray,
        colIm: DoubleArray,
        outPower: FloatArray
    ) {
        // Step 1: 16 rows of 25-point real-input DFTs + twiddle multiplication
        for (n1 in 0 until 16) {
            val twReRow = twiddleRe[n1]
            val twImRow = twiddleIm[n1]
            val rowOffset = n1 * 25
            for (k2 in 0 until 25) {
                val cRow = cos25[k2]
                val sRow = sin25[k2]
                var re = 0.0
                var im = 0.0
                var idx = n1
                for (n2 in 0 until 25) {
                    val v = x[idx]
                    re += v * cRow[n2]
                    im += v * sRow[n2]
                    idx += 16
                }
                val twR = twReRow[k2]
                val twI = twImRow[k2]
                stage1Re[rowOffset + k2] = re * twR - im * twI
                stage1Im[rowOffset + k2] = re * twI + im * twR
            }
        }

        // Step 2: 25 columns of 16-point Radix-2 FFTs
        for (k2 in 0 until 25) {
            for (n1 in 0 until 16) {
                colRe[n1] = stage1Re[n1 * 25 + k2]
                colIm[n1] = stage1Im[n1 * 25 + k2]
            }
            fft16InPlace(colRe, colIm)
            for (k1 in 0 until 16) {
                val k = k1 * 25 + k2
                if (k < N_FREQ_BINS) {
                    val r = colRe[k1]
                    val im = colIm[k1]
                    outPower[k] = (r * r + im * im).toFloat()
                }
            }
        }
    }

    private fun fft16InPlace(re: DoubleArray, im: DoubleArray) {
        // Bit-reversal for N = 16
        val bitRev = BIT_REV_16
        for (i in 0 until 16) {
            val j = bitRev[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        // Butterfly stages: size = 2, 4, 8, 16
        var half = 1
        var step = 8
        while (half < 16) {
            val full = half shl 1
            var i = 0
            while (i < 16) {
                var twIdx = 0
                for (j in 0 until half) {
                    val wr = cos16[twIdx]
                    val wi = sin16[twIdx]
                    val u = i + j
                    val v = u + half
                    val vr = re[v] * wr - im[v] * wi
                    val vi = re[v] * wi + im[v] * wr
                    re[v] = re[u] - vr
                    im[v] = im[u] - vi
                    re[u] += vr
                    im[u] += vi
                    twIdx += step
                }
                i += full
            }
            half = full
            step = step shr 1
        }
    }

    private fun buildSlaneyMelFilterbank() {
        val fMin = 0.0
        val fMax = SAMPLE_RATE / 2.0
        val melMin = hzToMelSlaney(fMin)
        val melMax = hzToMelSlaney(fMax)

        val melPoints = DoubleArray(N_MELS + 2) { i ->
            melMin + (melMax - melMin) * i / (N_MELS + 1)
        }
        val hzPoints = DoubleArray(N_MELS + 2) { i -> melToHzSlaney(melPoints[i]) }
        val fftFreqs = DoubleArray(N_FREQ_BINS) { k -> k.toDouble() * SAMPLE_RATE / N_FFT }

        for (m in 0 until N_MELS) {
            val fLeft = hzPoints[m]
            val fCenter = hzPoints[m + 1]
            val fRight = hzPoints[m + 2]
            val enorm = 2.0 / (fRight - fLeft)

            val fullRow = FloatArray(N_FREQ_BINS)
            var firstNonZero = -1
            var lastNonZero = -1
            for (k in 0 until N_FREQ_BINS) {
                val freq = fftFreqs[k]
                val lower = (freq - fLeft) / (fCenter - fLeft)
                val upper = (fRight - freq) / (fRight - fCenter)
                val weight = max(0.0, min(lower, upper)) * enorm
                if (weight > 0.0) {
                    fullRow[k] = weight.toFloat()
                    if (firstNonZero < 0) firstNonZero = k
                    lastNonZero = k
                }
            }
            if (firstNonZero >= 0) {
                filterStartBin[m] = firstNonZero
                filterWeights[m] = fullRow.copyOfRange(firstNonZero, lastNonZero + 1)
            } else {
                filterStartBin[m] = 0
                filterWeights[m] = FloatArray(0)
            }
        }
    }

    private fun hzToMelSlaney(freq: Double): Double {
        val fSp = 200.0 / 3.0
        val minLogHz = 1000.0
        val minLogMel = minLogHz / fSp
        val logStep = ln(6.4) / 27.0
        return if (freq >= minLogHz) {
            minLogMel + ln(freq / minLogHz) / logStep
        } else {
            freq / fSp
        }
    }

    private fun melToHzSlaney(mel: Double): Double {
        val fSp = 200.0 / 3.0
        val minLogHz = 1000.0
        val minLogMel = minLogHz / fSp
        val logStep = ln(6.4) / 27.0
        return if (mel >= minLogMel) {
            minLogHz * kotlin.math.exp(logStep * (mel - minLogMel))
        } else {
            fSp * mel
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val N_FFT = 400
        const val N_FREQ_BINS = N_FFT / 2 + 1 // 201
        const val HOP_LENGTH = 160
        const val N_MELS = 80
        const val CHUNK_SECONDS = 30
        const val N_SAMPLES = SAMPLE_RATE * CHUNK_SECONDS // 480,000
        const val N_FRAMES = N_SAMPLES / HOP_LENGTH // 3000

        private val BIT_REV_16 = intArrayOf(
            0, 8, 4, 12, 2, 10, 6, 14, 1, 9, 5, 13, 3, 11, 7, 15
        )
    }
}
