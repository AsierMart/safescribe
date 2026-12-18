package com.safescribe.app.export

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.safescribe.app.storage.RecordingSession
import com.safescribe.app.storage.TranscriptDocument
import com.safescribe.app.summary.OfflineExtractiveSummarizer
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ExportFormat(
    val extension: String,
    val mimeType: String,
    val requiresPro: Boolean
) {
    TXT("txt", "text/plain", requiresPro = false),
    MARKDOWN("md", "text/markdown", requiresPro = true),
    SRT("srt", "application/x-subrip", requiresPro = true),
    PDF("pdf", "application/pdf", requiresPro = true),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", requiresPro = true)
}

/**
 * Dependency-free professional exporter for TXT, Markdown, SRT subtitles, paginated A4 PDF,
 * and standard OpenXML Word DOCX documents.
 */
object TranscriptExporter {

    fun export(
        format: ExportFormat,
        session: RecordingSession,
        transcript: TranscriptDocument,
        exportDir: File
    ): File {
        if (!exportDir.exists()) exportDir.mkdirs()
        val safeBase = session.title
            .replace(Regex("[^a-zA-Z0-9áéíóúÁÉÍÓÚñÑ_-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .take(48)
            .ifBlank { session.id }

        val outFile = File(exportDir, "${safeBase}.${format.extension}")
        when (format) {
            ExportFormat.TXT -> outFile.writeText(buildPlainText(session, transcript), Charsets.UTF_8)
            ExportFormat.MARKDOWN -> outFile.writeText(buildMarkdown(session, transcript), Charsets.UTF_8)
            ExportFormat.SRT -> outFile.writeText(buildSrt(transcript), Charsets.UTF_8)
            ExportFormat.DOCX -> writeDocx(session, transcript, outFile)
            ExportFormat.PDF -> writePdf(session, transcript, outFile)
        }
        return outFile
    }

    fun buildPlainText(session: RecordingSession, doc: TranscriptDocument): String = buildString {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(session.startedAtMillis))
        appendLine(session.title)
        appendLine("Fecha: $dateStr · Categoría: ${session.category.code} · Idioma: ${doc.languageCode.uppercase(Locale.US)}")
        appendLine("=".repeat(60))
        appendLine()

        val bestSummary = doc.byokSummary ?: doc.offlineSummary
        if (!bestSummary.isNullOrBlank()) {
            appendLine(bestSummary)
            appendLine()
            appendLine("-".repeat(60))
            appendLine()
        }

        if (session.bookmarks.isNotEmpty()) {
            appendLine("MARCADORES:")
            session.bookmarks.forEach { bm ->
                appendLine("  [${OfflineExtractiveSummarizer.formatMmSs(bm.timestampMs)}] ${bm.label}")
            }
            appendLine()
        }

        appendLine("TRANSCRIPCIÓN:")
        doc.segments.forEach { seg ->
            appendLine("[${OfflineExtractiveSummarizer.formatMmSs(seg.startMs)}] ${seg.text}")
        }
    }

    fun buildMarkdown(session: RecordingSession, doc: TranscriptDocument): String = buildString {
        val dateIso = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(session.startedAtMillis))
        appendLine("---")
        appendLine("title: \"${session.title.replace("\"", "'")}\"")
        appendLine("category: ${session.category.code}")
        appendLine("date: $dateIso")
        appendLine("duration: ${OfflineExtractiveSummarizer.formatMmSs(session.estimatedDurationMs)}")
        appendLine("language: ${doc.languageCode}")
        appendLine("engine: SafeScribe Offline (${doc.modelName})")
        appendLine("---")
        appendLine()
        appendLine("# ${session.title}")
        appendLine()
        appendLine("> Grabado y transcrito 100% offline con **SafeScribe** · Idioma: `${doc.languageCode}` · Palabras: **${doc.wordCount}**")
        appendLine()

        if (!doc.byokSummary.isNullOrBlank()) {
            appendLine("## Resumen IA")
            appendLine(doc.byokSummary)
            appendLine()
        } else if (!doc.offlineSummary.isNullOrBlank()) {
            appendLine(doc.offlineSummary)
            appendLine()
        }

        if (session.bookmarks.isNotEmpty()) {
            appendLine("## Marcadores")
            appendLine("| Tiempo | Nota |")
            appendLine("| --- | --- |")
            session.bookmarks.forEach { bm ->
                appendLine("| `${OfflineExtractiveSummarizer.formatMmSs(bm.timestampMs)}` | ${bm.label.replace("|", "/")} |")
            }
            appendLine()
        }

        appendLine("## Transcripción con marcas de tiempo")
        appendLine()
        doc.segments.forEach { seg ->
            val start = OfflineExtractiveSummarizer.formatMmSs(seg.startMs)
            val end = OfflineExtractiveSummarizer.formatMmSs(seg.endMs)
            appendLine("**[$start – $end]** ${seg.text}")
            appendLine()
        }
    }

    fun buildSrt(doc: TranscriptDocument): String = buildString {
        doc.segments.forEachIndexed { index, seg ->
            appendLine(index + 1)
            appendLine("${formatSrtTime(seg.startMs)} --> ${formatSrtTime(seg.endMs.coerceAtLeast(seg.startMs + 500L))}")
            appendLine(seg.text.trim())
            appendLine()
        }
    }

    fun formatSrtTime(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val minutes = (clamped % 3_600_000L) / 60_000L
        val seconds = (clamped % 60_000L) / 1000L
        val millis = clamped % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    /**
     * Builds a standards-compliant OpenXML `.docx` document without third-party dependencies.
     */
    fun writeDocx(session: RecordingSession, doc: TranscriptDocument, outFile: File) {
        val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(session.startedAtMillis))
        val paragraphs = StringBuilder()

        fun addParagraph(text: String, bold: Boolean = false, sizeHalfPt: Int = 22, colorHex: String = "1A202C", spacingAfter: Int = 120) {
            val escaped = escapeXml(text)
            paragraphs.append(
                """
                <w:p>
                  <w:pPr><w:spacing w:after="$spacingAfter"/></w:pPr>
                  <w:r>
                    <w:rPr>
                      ${if (bold) "<w:b/>" else ""}
                      <w:color w:val="$colorHex"/>
                      <w:sz w:val="$sizeHalfPt"/>
                      <w:szCs w:val="$sizeHalfPt"/>
                    </w:rPr>
                    <w:t xml:space="preserve">$escaped</w:t>
                  </w:r>
                </w:p>
                """.trimIndent()
            )
        }

        fun addTimestampParagraph(ts: String, text: String) {
            paragraphs.append(
                """
                <w:p>
                  <w:pPr><w:spacing w:after="100"/></w:pPr>
                  <w:r>
                    <w:rPr><w:b/><w:color w:val="00897B"/><w:sz w:val="20"/></w:rPr>
                    <w:t xml:space="preserve">[$ts] </w:t>
                  </w:r>
                  <w:r>
                    <w:rPr><w:color w:val="1A202C"/><w:sz w:val="22"/></w:rPr>
                    <w:t xml:space="preserve">${escapeXml(text)}</w:t>
                  </w:r>
                </w:p>
                """.trimIndent()
            )
        }

        addParagraph(session.title, bold = true, sizeHalfPt = 36, colorHex = "0D1B2A", spacingAfter = 80)
        addParagraph(
            "SafeScribe Offline · $dateStr · ${session.category.code} · ${OfflineExtractiveSummarizer.formatMmSs(session.estimatedDurationMs)} · ${doc.languageCode.uppercase(Locale.US)}",
            bold = false,
            sizeHalfPt = 18,
            colorHex = "64748B",
            spacingAfter = 220
        )

        val summary = doc.byokSummary ?: doc.offlineSummary
        if (!summary.isNullOrBlank()) {
            addParagraph(
                if (doc.byokSummary != null) "Resumen IA" else "Resumen Offline",
                bold = true,
                sizeHalfPt = 28,
                colorHex = "00695C",
                spacingAfter = 100
            )
            summary.lines().forEach { line ->
                val clean = line.trim().removePrefix("### ").removePrefix("## ").removePrefix("# ")
                if (clean.isNotEmpty()) {
                    addParagraph(clean, bold = line.trim().startsWith("#"), sizeHalfPt = 21, spacingAfter = 80)
                }
            }
            addParagraph("", spacingAfter = 140)
        }

        if (session.bookmarks.isNotEmpty()) {
            addParagraph("Marcadores", bold = true, sizeHalfPt = 28, colorHex = "00695C", spacingAfter = 100)
            session.bookmarks.forEach { bm ->
                addTimestampParagraph(OfflineExtractiveSummarizer.formatMmSs(bm.timestampMs), bm.label)
            }
            addParagraph("", spacingAfter = 140)
        }

        addParagraph("Transcripción", bold = true, sizeHalfPt = 28, colorHex = "00695C", spacingAfter = 120)
        doc.segments.forEach { seg ->
            addTimestampParagraph(OfflineExtractiveSummarizer.formatMmSs(seg.startMs), seg.text)
        }

        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                $paragraphs
                <w:sectPr>
                  <w:pgSz w:w="11906" w:h="16838"/>
                  <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/>
                </w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()

        val contentTypesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
            </Types>
        """.trimIndent()

        val relsXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
            </Relationships>
        """.trimIndent()

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            fun putEntry(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            putEntry("[Content_Types].xml", contentTypesXml)
            putEntry("_rels/.rels", relsXml)
            putEntry("word/document.xml", documentXml)
        }
    }

    /**
     * Renders a clean, paginated A4 PDF document using Android's native [PdfDocument].
     */
    private fun writePdf(session: RecordingSession, doc: TranscriptDocument, outFile: File) {
        val pdf = PdfDocument()
        val pageWidth = 595 // A4 in points (72 dpi)
        val pageHeight = 842
        val marginX = 44f
        val marginTop = 52f
        val marginBottom = 52f
        val contentWidth = pageWidth - marginX * 2f

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0D1B2A")
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5C6B7A")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00796B")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00796B")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D8E2EC")
            strokeWidth = 1f
        }

        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = marginTop

        fun nextPage() {
            canvas.drawText(
                "SafeScribe Offline · Página $pageNum",
                marginX,
                pageHeight - 24f,
                metaPaint
            )
            pdf.finishPage(page)
            pageNum++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            canvas = page.canvas
            y = marginTop
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - marginBottom) {
                nextPage()
            }
        }

        fun drawWrapped(text: String, paint: Paint, x: Float, maxW: Float, lineHeight: Float) {
            val words = text.split(Regex("\\s+"))
            var line = StringBuilder()
            for (word in words) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (paint.measureText(candidate) <= maxW) {
                    line = StringBuilder(candidate)
                } else {
                    if (line.isNotEmpty()) {
                        ensureSpace(lineHeight)
                        canvas.drawText(line.toString(), x, y, paint)
                        y += lineHeight
                    }
                    line = StringBuilder(word)
                }
            }
            if (line.isNotEmpty()) {
                ensureSpace(lineHeight)
                canvas.drawText(line.toString(), x, y, paint)
                y += lineHeight
            }
        }

        // Header
        drawWrapped(session.title, titlePaint, marginX, contentWidth, 22f)
        val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(session.startedAtMillis))
        val metaLine = "$dateStr  ·  ${session.category.code}  ·  ${OfflineExtractiveSummarizer.formatMmSs(session.estimatedDurationMs)}  ·  ${doc.languageCode.uppercase(Locale.US)}  ·  ${doc.wordCount} palabras"
        canvas.drawText(metaLine, marginX, y, metaPaint)
        y += 12f
        canvas.drawLine(marginX, y, pageWidth - marginX, y, dividerPaint)
        y += 18f

        // Summary
        val summary = doc.byokSummary ?: doc.offlineSummary
        if (!summary.isNullOrBlank()) {
            ensureSpace(24f)
            canvas.drawText(if (doc.byokSummary != null) "Resumen IA" else "Resumen 100% Offline", marginX, y, sectionPaint)
            y += 16f
            summary.lines().forEach { line ->
                val clean = line.trim().removePrefix("### ").removePrefix("## ").removePrefix("# ")
                if (clean.isNotEmpty()) {
                    drawWrapped(clean, bodyPaint, marginX, contentWidth, 14.5f)
                }
            }
            y += 10f
        }

        // Bookmarks
        if (session.bookmarks.isNotEmpty()) {
            ensureSpace(24f)
            canvas.drawText("Marcadores", marginX, y, sectionPaint)
            y += 16f
            session.bookmarks.forEach { bm ->
                val ts = "[${OfflineExtractiveSummarizer.formatMmSs(bm.timestampMs)}]"
                ensureSpace(16f)
                canvas.drawText(ts, marginX, y, tsPaint)
                drawWrapped(bm.label, bodyPaint, marginX + 54f, contentWidth - 54f, 14.5f)
            }
            y += 10f
        }

        // Transcript
        ensureSpace(24f)
        canvas.drawText("Transcripción completa", marginX, y, sectionPaint)
        y += 16f
        doc.segments.forEach { seg ->
            val ts = "[${OfflineExtractiveSummarizer.formatMmSs(seg.startMs)}]"
            ensureSpace(18f)
            canvas.drawText(ts, marginX, y, tsPaint)
            drawWrapped(seg.text, bodyPaint, marginX + 54f, contentWidth - 54f, 15f)
            y += 4f
        }

        canvas.drawText("SafeScribe Offline · Página $pageNum", marginX, pageHeight - 24f, metaPaint)
        pdf.finishPage(page)

        FileOutputStream(outFile).use { fos ->
            pdf.writeTo(fos)
            fos.flush()
        }
        pdf.close()
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
