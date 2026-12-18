package com.safescribe.app.storage

import com.safescribe.app.recording.AdtsHeaderWriter
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SessionCreationHandle(
    val id: String,
    val title: String,
    val category: SessionCategory,
    val dir: File,
    val startedAtMillis: Long
)

class RecordingRepository(
    private val recordingsRootDir: File,
    private val exportCacheDir: File
) {

    init {
        if (!recordingsRootDir.exists()) recordingsRootDir.mkdirs()
        if (!exportCacheDir.exists()) exportCacheDir.mkdirs()
    }

    fun createNewSession(
        title: String? = null,
        category: SessionCategory = SessionCategory.MEETING
    ): SessionCreationHandle {
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val suffix = UUID.randomUUID().toString().substring(0, 6)
        val id = "rec_${stamp}_$suffix"
        val dir = File(recordingsRootDir, id).apply { mkdirs() }
        val defaultTitle = title?.trim()?.takeIf { it.isNotEmpty() }
            ?: SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(now))
        return SessionCreationHandle(
            id = id,
            title = defaultTitle,
            category = category,
            dir = dir,
            startedAtMillis = now
        )
    }

    /**
     * Imports an external audio file (MP3, M4A, WAV, OGG, OPUS, AAC) into a dedicated offline
     * SafeScribe session folder so it can be played, transcribed offline, searched, and exported.
     */
    fun importExternalAudio(
        inputStream: InputStream,
        originalFileName: String,
        category: SessionCategory = SessionCategory.MEETING,
        durationMs: Long = 0L
    ): RecordingSession {
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val suffix = UUID.randomUUID().toString().substring(0, 6)
        val id = "rec_${stamp}_$suffix"
        val dir = File(recordingsRootDir, id).apply { mkdirs() }

        val cleanName = originalFileName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^a-zA-Z0-9._ -]"), "_")
            .take(80)
            .ifBlank { "imported_audio.m4a" }
        val ext = cleanName.substringAfterLast('.', "m4a").lowercase(Locale.US)
        val storedFileName = "imported.$ext"
        val targetFile = File(dir, storedFileName)

        var totalBytes = 0L
        FileOutputStream(targetFile).use { fos ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = inputStream.read(buf)
                if (n <= 0) break
                fos.write(buf, 0, n)
                totalBytes += n
            }
            fos.flush()
            runCatching { fos.fd.sync() }
        }

        val displayTitle = cleanName.substringBeforeLast('.').ifBlank { cleanName }
        val meta = SessionStorageCodec.StoredMetadata(
            id = id,
            title = displayTitle,
            category = category,
            startedAtMillis = now,
            endedAtMillis = now,
            status = RecordingStatus.IMPORTED,
            chunkCount = 1,
            totalBytes = totalBytes,
            estimatedDurationMs = durationMs,
            importedAudioFileName = storedFileName
        )
        SessionStorageCodec.writeMetadataAtomically(dir, meta)

        return RecordingSession(
            id = id,
            title = displayTitle,
            category = category,
            folderPath = dir.absolutePath,
            startedAtMillis = now,
            endedAtMillis = now,
            status = RecordingStatus.IMPORTED,
            chunkCount = 1,
            totalBytes = totalBytes,
            estimatedDurationMs = durationMs,
            importedAudioFileName = storedFileName
        )
    }

    fun listChunkFiles(sessionDir: File): List<File> {
        return sessionDir.listFiles { file ->
            file.isFile && file.name.startsWith(CHUNK_PREFIX) && file.name.endsWith(CHUNK_EXT)
        }?.sortedBy { it.name } ?: emptyList()
    }

    fun scanAndRecoverSessions(
        activeSessionId: String? = null,
        transcribingSessionId: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): List<RecordingSession> {
        if (!recordingsRootDir.exists()) return emptyList()
        val dirs = recordingsRootDir.listFiles { f -> f.isDirectory && f.name.startsWith("rec_") }
            ?: return emptyList()

        val sessions = mutableListOf<RecordingSession>()

        for (dir in dirs) {
            val isActive = activeSessionId != null && dir.name == activeSessionId
            val meta = SessionStorageCodec.readMetadata(dir)
            val importedFile = meta?.importedAudioFileName?.let { File(dir, it) }?.takeIf { it.exists() && it.length() > 0L }
            val chunks = listChunkFiles(dir).filter { it.length() > 0L }

            if (!isActive && importedFile == null && chunks.isEmpty()) {
                val ageMs = nowMillis - dir.lastModified()
                if (ageMs >= ORPHAN_GRACE_PERIOD_MS) {
                    dir.deleteRecursively()
                }
                continue
            }

            val bookmarks = SessionStorageCodec.readBookmarks(dir)
            val transcript = SessionStorageCodec.readTranscript(dir)
            val transcriptStatus = when {
                transcribingSessionId == dir.name -> TranscriptStatus.TRANSCRIBING
                transcript != null && transcript.segments.isNotEmpty() -> TranscriptStatus.READY
                else -> TranscriptStatus.NONE
            }
            val preview = transcript?.fullText?.replace('\n', ' ')?.take(180)
            val wordCount = transcript?.wordCount ?: 0
            val hasByok = SessionStorageCodec.hasByokSummary(dir)

            if (importedFile != null && meta != null) {
                sessions.add(
                    RecordingSession(
                        id = meta.id,
                        title = meta.title,
                        category = meta.category,
                        folderPath = dir.absolutePath,
                        startedAtMillis = meta.startedAtMillis,
                        endedAtMillis = meta.endedAtMillis,
                        status = RecordingStatus.IMPORTED,
                        chunkCount = 1,
                        totalBytes = importedFile.length(),
                        estimatedDurationMs = meta.estimatedDurationMs,
                        importedAudioFileName = meta.importedAudioFileName,
                        bookmarks = bookmarks,
                        transcriptStatus = transcriptStatus,
                        transcriptLanguage = transcript?.languageCode,
                        transcriptPreview = preview,
                        transcriptWordCount = wordCount,
                        hasByokSummary = hasByok
                    )
                )
                continue
            }

            val totalBytes = chunks.sumOf { it.length() }

            if (isActive) {
                val startedAt = meta?.startedAtMillis ?: dir.lastModified()
                sessions.add(
                    RecordingSession(
                        id = dir.name,
                        title = meta?.title ?: dir.name,
                        category = meta?.category ?: SessionCategory.MEETING,
                        folderPath = dir.absolutePath,
                        startedAtMillis = startedAt,
                        endedAtMillis = null,
                        status = RecordingStatus.RECORDING,
                        chunkCount = chunks.size,
                        totalBytes = totalBytes,
                        estimatedDurationMs = meta?.estimatedDurationMs ?: 0L,
                        bookmarks = bookmarks,
                        transcriptStatus = transcriptStatus,
                        transcriptLanguage = transcript?.languageCode,
                        transcriptPreview = preview,
                        transcriptWordCount = wordCount,
                        hasByokSummary = hasByok
                    )
                )
                continue
            }

            val needsRecovery = meta == null || meta.status == RecordingStatus.RECORDING
            if (needsRecovery) {
                val frameCount = chunks.sumOf { AdtsHeaderWriter.countValidFrames(it) }
                val recoveredDurationMs = AdtsHeaderWriter.framesToDurationMs(frameCount)
                val startedAt = meta?.startedAtMillis ?: chunks.first().lastModified()
                val lastWriteAt = chunks.maxOf { it.lastModified() }
                val title = meta?.title ?: SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(startedAt))
                val category = meta?.category ?: SessionCategory.MEETING

                val recoveredMeta = SessionStorageCodec.StoredMetadata(
                    id = dir.name,
                    title = title,
                    category = category,
                    startedAtMillis = startedAt,
                    endedAtMillis = lastWriteAt,
                    status = RecordingStatus.RECOVERED,
                    chunkCount = chunks.size,
                    totalBytes = totalBytes,
                    estimatedDurationMs = recoveredDurationMs
                )
                SessionStorageCodec.writeMetadataAtomically(dir, recoveredMeta)

                sessions.add(
                    RecordingSession(
                        id = recoveredMeta.id,
                        title = recoveredMeta.title,
                        category = recoveredMeta.category,
                        folderPath = dir.absolutePath,
                        startedAtMillis = recoveredMeta.startedAtMillis,
                        endedAtMillis = recoveredMeta.endedAtMillis,
                        status = RecordingStatus.RECOVERED,
                        chunkCount = recoveredMeta.chunkCount,
                        totalBytes = recoveredMeta.totalBytes,
                        estimatedDurationMs = recoveredMeta.estimatedDurationMs,
                        bookmarks = bookmarks,
                        transcriptStatus = transcriptStatus,
                        transcriptLanguage = transcript?.languageCode,
                        transcriptPreview = preview,
                        transcriptWordCount = wordCount,
                        hasByokSummary = hasByok
                    )
                )
            } else {
                val durationMs = if (meta.estimatedDurationMs > 0L) {
                    meta.estimatedDurationMs
                } else {
                    val frameCount = chunks.sumOf { AdtsHeaderWriter.countValidFrames(it) }
                    AdtsHeaderWriter.framesToDurationMs(frameCount)
                }

                sessions.add(
                    RecordingSession(
                        id = meta.id,
                        title = meta.title,
                        category = meta.category,
                        folderPath = dir.absolutePath,
                        startedAtMillis = meta.startedAtMillis,
                        endedAtMillis = meta.endedAtMillis,
                        status = meta.status,
                        chunkCount = chunks.size,
                        totalBytes = totalBytes,
                        estimatedDurationMs = durationMs,
                        bookmarks = bookmarks,
                        transcriptStatus = transcriptStatus,
                        transcriptLanguage = transcript?.languageCode,
                        transcriptPreview = preview,
                        transcriptWordCount = wordCount,
                        hasByokSummary = hasByok
                    )
                )
            }
        }

        return sessions.sortedByDescending { it.startedAtMillis }
    }

    /**
     * Returns a playable/transcribable audio file for the session:
     * - If imported, returns the stored imported audio file directly.
     * - If recorded in crash-safe ADTS chunks, stitches all complete valid frames into a clean `.aac`.
     */
    fun prepareAudioFile(session: RecordingSession): File? {
        if (!session.importedAudioFileName.isNullOrBlank()) {
            val imported = File(session.folder, session.importedAudioFileName)
            return if (imported.exists() && imported.length() > 0L) imported else null
        }

        val chunks = listChunkFiles(session.folder)
        if (chunks.isEmpty()) return null

        if (!exportCacheDir.exists()) exportCacheDir.mkdirs()
        val outputFile = File(exportCacheDir, "${session.id}.aac")
        val tempFile = File(exportCacheDir, "${session.id}.aac.tmp")

        var totalFrames = 0
        BufferedOutputStream(FileOutputStream(tempFile)).use { bos ->
            for (chunk in chunks) {
                totalFrames += AdtsHeaderWriter.copyValidFrames(chunk, bos)
            }
            bos.flush()
        }

        if (totalFrames == 0) {
            tempFile.delete()
            return null
        }

        if (outputFile.exists()) outputFile.delete()
        tempFile.renameTo(outputFile)
        return outputFile
    }

    fun updateSessionTitleAndCategory(
        sessionDir: File,
        newTitle: String,
        newCategory: SessionCategory
    ) {
        val current = SessionStorageCodec.readMetadata(sessionDir) ?: return
        SessionStorageCodec.writeMetadataAtomically(
            sessionDir,
            current.copy(
                title = newTitle.trim().ifEmpty { current.title },
                category = newCategory
            )
        )
    }

    fun updateSessionDuration(sessionDir: File, durationMs: Long) {
        if (durationMs <= 0L) return
        val current = SessionStorageCodec.readMetadata(sessionDir) ?: return
        if (current.estimatedDurationMs == durationMs) return
        SessionStorageCodec.writeMetadataAtomically(
            sessionDir,
            current.copy(estimatedDurationMs = durationMs)
        )
    }

    fun addBookmark(sessionDir: File, timestampMs: Long, label: String): SessionBookmark {
        val existing = SessionStorageCodec.readBookmarks(sessionDir).toMutableList()
        val bm = SessionBookmark(
            id = UUID.randomUUID().toString().substring(0, 8),
            timestampMs = timestampMs.coerceAtLeast(0L),
            label = label.trim().ifEmpty { "Marcador" }
        )
        existing.add(bm)
        SessionStorageCodec.writeBookmarksAtomically(sessionDir, existing)
        return bm
    }

    fun deleteBookmark(sessionDir: File, bookmarkId: String) {
        val updated = SessionStorageCodec.readBookmarks(sessionDir).filterNot { it.id == bookmarkId }
        SessionStorageCodec.writeBookmarksAtomically(sessionDir, updated)
    }

    fun readBookmarks(sessionDir: File): List<SessionBookmark> =
        SessionStorageCodec.readBookmarks(sessionDir)

    fun saveTranscript(sessionDir: File, doc: TranscriptDocument) {
        SessionStorageCodec.writeTranscriptAtomically(sessionDir, doc)
    }

    fun readTranscript(sessionDir: File): TranscriptDocument? =
        SessionStorageCodec.readTranscript(sessionDir)

    fun saveOfflineSummary(sessionDir: File, summary: String) {
        SessionStorageCodec.writeOfflineSummaryAtomically(sessionDir, summary)
    }

    fun saveByokSummary(sessionDir: File, summary: String) {
        SessionStorageCodec.writeByokSummaryAtomically(sessionDir, summary)
    }

    fun deleteSession(session: RecordingSession): Boolean {
        val cachedExport = File(exportCacheDir, "${session.id}.aac")
        if (cachedExport.exists()) cachedExport.delete()
        return session.folder.deleteRecursively()
    }

    /**
     * Full-text search across all local sessions (transcript segments, bookmarks, and titles).
     */
    fun searchAcrossSessions(
        query: String,
        sessions: List<RecordingSession>
    ): List<SearchHit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val hits = mutableListOf<SearchHit>()

        for (session in sessions) {
            val transcript = readTranscript(session.folder)
            if (transcript != null) {
                for (seg in transcript.segments) {
                    if (seg.text.contains(q, ignoreCase = true)) {
                        hits.add(
                            SearchHit(
                                sessionId = session.id,
                                sessionTitle = session.title,
                                category = session.category,
                                timestampMs = seg.startMs,
                                snippet = seg.text.trim(),
                                isBookmark = false
                            )
                        )
                    }
                }
            }
            for (bm in session.bookmarks) {
                if (bm.label.contains(q, ignoreCase = true)) {
                    hits.add(
                        SearchHit(
                            sessionId = session.id,
                            sessionTitle = session.title,
                            category = session.category,
                            timestampMs = bm.timestampMs,
                            snippet = bm.label,
                            isBookmark = true
                        )
                    )
                }
            }
            if (session.title.contains(q, ignoreCase = true) && hits.none { it.sessionId == session.id }) {
                hits.add(
                    SearchHit(
                        sessionId = session.id,
                        sessionTitle = session.title,
                        category = session.category,
                        timestampMs = 0L,
                        snippet = session.transcriptPreview ?: session.title,
                        isBookmark = false
                    )
                )
            }
        }
        return hits
    }

    companion object {
        const val CHUNK_PREFIX = "chunk_"
        const val CHUNK_EXT = ".aac"
        const val ORPHAN_GRACE_PERIOD_MS = 60_000L

        fun chunkFileName(index: Int): String {
            return String.format(Locale.US, "%s%04d%s", CHUNK_PREFIX, index, CHUNK_EXT)
        }
    }
}
