package com.safescribe.app.summary

import com.safescribe.app.storage.SessionBookmark
import com.safescribe.app.storage.TranscriptDocument
import com.safescribe.app.storage.TranscriptSegment
import java.util.Locale

/**
 * 100% offline extractive summarizer (zero network calls).
 * Combines term-frequency importance scoring, commitment/action-item cues, open questions,
 * and user live bookmarks into a structured instant brief.
 */
object OfflineExtractiveSummarizer {

    fun summarize(
        doc: TranscriptDocument,
        bookmarks: List<SessionBookmark> = emptyList(),
        isSpanish: Boolean = true
    ): String {
        if (doc.segments.isEmpty()) return ""

        val tokenFreq = HashMap<String, Int>()
        val tokenized = doc.segments.map { seg ->
            val words = tokenize(seg.text)
            for (w in words) tokenFreq[w] = (tokenFreq[w] ?: 0) + 1
            seg to words
        }

        val maxFreq = (tokenFreq.values.maxOrNull() ?: 1).toDouble()

        val scored = tokenized.mapIndexed { idx, (seg, words) ->
            val tfScore = if (words.isEmpty()) 0.0 else {
                words.sumOf { (tokenFreq[it] ?: 0) / maxFreq } / kotlin.math.sqrt(words.size.toDouble())
            }
            val positionBoost = when {
                idx == 0 -> 1.18
                idx == tokenized.lastIndex -> 1.12
                else -> 1.0
            }
            val cueBoost = if (isActionCue(seg.text)) 1.25 else 1.0
            Triple(seg, tfScore * positionBoost * cueBoost, idx)
        }

        val topCount = when {
            doc.segments.size <= 3 -> doc.segments.size
            doc.segments.size <= 12 -> 4
            else -> 6
        }

        val keyPoints = scored
            .sortedByDescending { it.second }
            .take(topCount)
            .sortedBy { it.third }
            .map { it.first }

        val actions = doc.segments
            .filter { isActionCue(it.text) }
            .take(6)

        val questions = doc.segments
            .filter { it.text.contains('?') }
            .take(5)

        return buildString {
            appendLine(if (isSpanish) "### Puntos clave (Resumen 100% Offline)" else "### Key Points (100% Offline Summary)")
            keyPoints.forEach { seg ->
                appendLine("- [${formatMmSs(seg.startMs)}] ${seg.text.trim()}")
            }

            if (actions.isNotEmpty()) {
                appendLine()
                appendLine(if (isSpanish) "### Posibles tareas / acuerdos" else "### Potential Action Items")
                actions.forEach { seg ->
                    appendLine("- [ ] [${formatMmSs(seg.startMs)}] ${seg.text.trim()}")
                }
            }

            if (questions.isNotEmpty()) {
                appendLine()
                appendLine(if (isSpanish) "### Preguntas detectadas" else "### Questions Raised")
                questions.forEach { seg ->
                    appendLine("- [${formatMmSs(seg.startMs)}] ${seg.text.trim()}")
                }
            }

            if (bookmarks.isNotEmpty()) {
                appendLine()
                appendLine(if (isSpanish) "### Marcadores guardados" else "### Saved Bookmarks")
                bookmarks.sortedBy { it.timestampMs }.forEach { bm ->
                    appendLine("- [${formatMmSs(bm.timestampMs)}] ${bm.label}")
                }
            }
        }.trim()
    }

    private fun tokenize(text: String): List<String> {
        return text.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 4 && it !in STOPWORDS }
    }

    private fun isActionCue(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return ACTION_CUES.any { lower.contains(it) }
    }

    fun formatMmSs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    private val ACTION_CUES = listOf(
        "hay que", "tenemos que", "debemos", "pendiente", "acordamos", "próximo paso",
        "proximo paso", "enviar", "revisar", "confirmar", "recordar", "fecha límite",
        "fecha limite", "mañana", "lunes", "martes", "miércoles", "jueves", "viernes",
        "compromiso", "presupuesto", "contrato", "receta", "diagnóstico", "seguimiento",
        "need to", "we should", "action item", "follow up", "deadline", "will send",
        "remember to", "agreed to", "next step", "todo"
    )

    private val STOPWORDS = setOf(
        "para", "como", "pero", "porque", "este", "esta", "esto", "estos", "estas",
        "sobre", "entre", "cuando", "donde", "todo", "toda", "todos", "todas", "tiene",
        "tienen", "hacer", "puede", "pueden", "muy", "más", "también", "tambien", "bueno",
        "entonces", "ahora", "aquí", "aqui", "solo", "sólo", "algo", "nada", "unos",
        "unas", "ellos", "ellas", "nosotros", "ustedes", "desde", "hasta", "haber",
        "with", "that", "this", "from", "have", "were", "they", "their", "about",
        "would", "there", "which", "could", "other", "these", "those", "just", "also",
        "into", "your", "some", "them", "then", "than", "been", "very", "what", "when"
    )
}
