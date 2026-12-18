package com.safescribe.app.storage

import java.io.File
import java.io.FileOutputStream

/**
 * Dependency-free atomic file persistence for session metadata, live bookmarks,
 * timestamped transcripts, and offline/BYOK summaries.
 *
 * Uses write-to-temp + fsync + atomic rename so a crash or power cut can never
 * leave a half-written metadata or transcript file.
 */
object SessionStorageCodec {

    const val METADATA_FILE = "session.meta"
    const val BOOKMARKS_FILE = "bookmarks.tsv"
    const val TRANSCRIPT_FILE = "transcript.tsv"
    const val OFFLINE_SUMMARY_FILE = "summary_offline.txt"
    const val BYOK_SUMMARY_FILE = "summary_byok.txt"
    private const val TEMP_SUFFIX = ".tmp"

    data class StoredMetadata(
        val id: String,
        val title: String,
        val category: SessionCategory,
        val startedAtMillis: Long,
        val endedAtMillis: Long?,
        val status: RecordingStatus,
        val chunkCount: Int,
        val totalBytes: Long,
        val estimatedDurationMs: Long,
        val importedAudioFileName: String? = null
    )

    fun writeMetadataAtomically(sessionDir: File, meta: StoredMetadata) {
        val body = buildString {
            appendLine("id=${escapeSingleLine(meta.id)}")
            appendLine("title=${escapeSingleLine(meta.title)}")
            appendLine("category=${meta.category.code}")
            appendLine("startedAtMillis=${meta.startedAtMillis}")
            appendLine("endedAtMillis=${meta.endedAtMillis ?: -1L}")
            appendLine("status=${meta.status.name}")
            appendLine("chunkCount=${meta.chunkCount}")
            appendLine("totalBytes=${meta.totalBytes}")
            appendLine("estimatedDurationMs=${meta.estimatedDurationMs}")
            appendLine("importedAudioFileName=${escapeSingleLine(meta.importedAudioFileName ?: "")}")
        }
        writeTextAtomically(File(sessionDir, METADATA_FILE), body)
    }

    fun readMetadata(sessionDir: File): StoredMetadata? {
        val file = File(sessionDir, METADATA_FILE)
        if (!file.exists()) return null

        val map = mutableMapOf<String, String>()
        runCatching {
            file.readLines(Charsets.UTF_8).forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
                }
            }
        }.onFailure { return null }

        val id = map["id"]?.takeIf { it.isNotBlank() } ?: sessionDir.name
        val title = map["title"]?.takeIf { it.isNotBlank() } ?: id
        val category = SessionCategory.fromCode(map["category"])
        val startedAt = map["startedAtMillis"]?.toLongOrNull() ?: sessionDir.lastModified()
        val endedRaw = map["endedAtMillis"]?.toLongOrNull() ?: -1L
        val status = map["status"]?.let {
            runCatching { RecordingStatus.valueOf(it) }.getOrNull()
        } ?: RecordingStatus.RECOVERED
        val chunkCount = map["chunkCount"]?.toIntOrNull() ?: 0
        val totalBytes = map["totalBytes"]?.toLongOrNull() ?: 0L
        val durationMs = map["estimatedDurationMs"]?.toLongOrNull() ?: 0L
        val importedName = map["importedAudioFileName"]?.takeIf { it.isNotBlank() }

        return StoredMetadata(
            id = id,
            title = title,
            category = category,
            startedAtMillis = startedAt,
            endedAtMillis = if (endedRaw > 0L) endedRaw else null,
            status = status,
            chunkCount = chunkCount,
            totalBytes = totalBytes,
            estimatedDurationMs = durationMs,
            importedAudioFileName = importedName
        )
    }

    fun writeBookmarksAtomically(sessionDir: File, bookmarks: List<SessionBookmark>) {
        val body = buildString {
            bookmarks.sortedBy { it.timestampMs }.forEach { bm ->
                append(escapeTab(bm.id))
                append('\t')
                append(bm.timestampMs)
                append('\t')
                append(bm.createdAtMillis)
                append('\t')
                appendLine(escapeTab(bm.label))
            }
        }
        writeTextAtomically(File(sessionDir, BOOKMARKS_FILE), body)
    }

    fun readBookmarks(sessionDir: File): List<SessionBookmark> {
        val file = File(sessionDir, BOOKMARKS_FILE)
        if (!file.exists()) return emptyList()
        val list = mutableListOf<SessionBookmark>()
        runCatching {
            file.readLines(Charsets.UTF_8).forEach { line ->
                if (line.isBlank()) return@forEach
                val parts = line.split('\t')
                if (parts.size >= 4) {
                    val ts = parts[1].toLongOrNull() ?: return@forEach
                    val created = parts[2].toLongOrNull() ?: System.currentTimeMillis()
                    list.add(
                        SessionBookmark(
                            id = parts[0],
                            timestampMs = ts,
                            label = parts[3],
                            createdAtMillis = created
                        )
                    )
                }
            }
        }
        return list.sortedBy { it.timestampMs }
    }

    fun writeTranscriptAtomically(sessionDir: File, doc: TranscriptDocument) {
        val body = buildString {
            appendLine("#lang=${escapeSingleLine(doc.languageCode)}")
            appendLine("#model=${escapeSingleLine(doc.modelName)}")
            appendLine("#createdAt=${doc.createdAtMillis}")
            doc.segments.forEachIndexed { idx, seg ->
                append(idx)
                append('\t')
                append(seg.startMs)
                append('\t')
                append(seg.endMs)
                append('\t')
                appendLine(escapeTab(seg.text))
            }
        }
        writeTextAtomically(File(sessionDir, TRANSCRIPT_FILE), body)
        doc.offlineSummary?.let { writeOfflineSummaryAtomically(sessionDir, it) }
        doc.byokSummary?.let { writeByokSummaryAtomically(sessionDir, it) }
    }

    fun readTranscript(sessionDir: File): TranscriptDocument? {
        val file = File(sessionDir, TRANSCRIPT_FILE)
        if (!file.exists()) return null

        var lang = "auto"
        var model = "whisper-base-int8"
        var createdAt = file.lastModified()
        val segments = mutableListOf<TranscriptSegment>()

        runCatching {
            file.readLines(Charsets.UTF_8).forEach { line ->
                when {
                    line.startsWith("#lang=") -> lang = line.removePrefix("#lang=").trim()
                    line.startsWith("#model=") -> model = line.removePrefix("#model=").trim()
                    line.startsWith("#createdAt=") -> {
                        createdAt = line.removePrefix("#createdAt=").trim().toLongOrNull() ?: createdAt
                    }
                    line.isNotBlank() && !line.startsWith("#") -> {
                        val parts = line.split('\t')
                        if (parts.size >= 4) {
                            val idx = parts[0].toIntOrNull() ?: segments.size
                            val startMs = parts[1].toLongOrNull() ?: 0L
                            val endMs = parts[2].toLongOrNull() ?: startMs
                            val text = parts.subList(3, parts.size).joinToString(" ").trim()
                            if (text.isNotEmpty()) {
                                segments.add(TranscriptSegment(idx, startMs, endMs, text))
                            }
                        }
                    }
                }
            }
        }.onFailure { return null }

        return TranscriptDocument(
            languageCode = lang,
            modelName = model,
            createdAtMillis = createdAt,
            segments = segments,
            offlineSummary = readOptionalText(File(sessionDir, OFFLINE_SUMMARY_FILE)),
            byokSummary = readOptionalText(File(sessionDir, BYOK_SUMMARY_FILE))
        )
    }

    fun writeOfflineSummaryAtomically(sessionDir: File, summary: String) {
        writeTextAtomically(File(sessionDir, OFFLINE_SUMMARY_FILE), summary)
    }

    fun writeByokSummaryAtomically(sessionDir: File, summary: String) {
        writeTextAtomically(File(sessionDir, BYOK_SUMMARY_FILE), summary)
    }

    fun hasByokSummary(sessionDir: File): Boolean {
        val file = File(sessionDir, BYOK_SUMMARY_FILE)
        return file.exists() && file.length() > 0L
    }

    private fun readOptionalText(file: File): String? {
        if (!file.exists()) return null
        return runCatching { file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() } }.getOrNull()
    }

    private fun writeTextAtomically(target: File, text: String) {
        target.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmp = File(target.parentFile, target.name + TEMP_SUFFIX)
        FileOutputStream(tmp).use { fos ->
            fos.write(text.toByteArray(Charsets.UTF_8))
            fos.flush()
            runCatching { fos.fd.sync() }
        }
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    private fun escapeSingleLine(value: String): String =
        value.replace('\r', ' ').replace('\n', ' ').trim()

    private fun escapeTab(value: String): String =
        value.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim()
}
