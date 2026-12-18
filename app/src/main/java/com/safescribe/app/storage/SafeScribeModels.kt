package com.safescribe.app.storage

import java.io.File

enum class RecordingStatus {
    RECORDING,
    COMPLETED,
    RECOVERED,
    IMPORTED
}

enum class SessionCategory(val code: String) {
    MEETING("MEETING"),
    CLASS("CLASS"),
    CONSULTATION("CONSULTATION"),
    INTERVIEW("INTERVIEW"),
    NOTE("NOTE");

    companion object {
        fun fromCode(code: String?): SessionCategory {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: MEETING
        }
    }
}

enum class TranscriptStatus {
    NONE,
    TRANSCRIBING,
    READY,
    FAILED
}

data class SessionBookmark(
    val id: String,
    val timestampMs: Long,
    val label: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class TranscriptSegment(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class TranscriptDocument(
    val languageCode: String,
    val modelName: String,
    val createdAtMillis: Long,
    val segments: List<TranscriptSegment>,
    val offlineSummary: String? = null,
    val byokSummary: String? = null
) {
    val fullText: String
        get() = segments.joinToString("\n") { it.text.trim() }.trim()

    val wordCount: Int
        get() = segments.sumOf { seg ->
            seg.text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        }
}

data class RecordingSession(
    val id: String,
    val title: String,
    val category: SessionCategory,
    val folderPath: String,
    val startedAtMillis: Long,
    val endedAtMillis: Long?,
    val status: RecordingStatus,
    val chunkCount: Int,
    val totalBytes: Long,
    val estimatedDurationMs: Long,
    val importedAudioFileName: String? = null,
    val bookmarks: List<SessionBookmark> = emptyList(),
    val transcriptStatus: TranscriptStatus = TranscriptStatus.NONE,
    val transcriptLanguage: String? = null,
    val transcriptPreview: String? = null,
    val transcriptWordCount: Int = 0,
    val hasByokSummary: Boolean = false
) {
    val folder: File get() = File(folderPath)
    val isImported: Boolean get() = !importedAudioFileName.isNullOrBlank()
}

data class SearchHit(
    val sessionId: String,
    val sessionTitle: String,
    val category: SessionCategory,
    val timestampMs: Long,
    val snippet: String,
    val isBookmark: Boolean = false
)
