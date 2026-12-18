package com.safescribe.app.storage

import java.io.File

interface ChunkSink {
    fun onSessionStarted(
        sessionId: String,
        title: String,
        category: SessionCategory,
        sessionDir: File,
        startedAtMillis: Long
    )

    fun onChunkProgress(
        sessionId: String,
        sessionDir: File,
        chunkCount: Int,
        totalBytes: Long,
        estimatedDurationMs: Long
    )

    fun onChunkCompleted(
        sessionId: String,
        sessionDir: File,
        chunkFile: File,
        chunkIndex: Int,
        totalBytes: Long,
        estimatedDurationMs: Long
    )

    fun onSessionFinished(
        sessionId: String,
        sessionDir: File,
        chunkCount: Int,
        totalBytes: Long,
        estimatedDurationMs: Long,
        completedCleanly: Boolean
    )
}

class LocalChunkSink : ChunkSink {
    private var currentTitle: String = ""
    private var currentCategory: SessionCategory = SessionCategory.MEETING
    private var currentStartedAtMillis: Long = 0L

    override fun onSessionStarted(
        sessionId: String,
        title: String,
        category: SessionCategory,
        sessionDir: File,
        startedAtMillis: Long
    ) {
        currentTitle = title
        currentCategory = category
        currentStartedAtMillis = startedAtMillis
        SessionStorageCodec.writeMetadataAtomically(
            sessionDir,
            SessionStorageCodec.StoredMetadata(
                id = sessionId,
                title = title,
                category = category,
                startedAtMillis = startedAtMillis,
                endedAtMillis = null,
                status = RecordingStatus.RECORDING,
                chunkCount = 0,
                totalBytes = 0L,
                estimatedDurationMs = 0L
            )
        )
    }

    override fun onChunkProgress(
        sessionId: String,
        sessionDir: File,
        chunkCount: Int,
        totalBytes: Long,
        estimatedDurationMs: Long
    ) {
        val latest = SessionStorageCodec.readMetadata(sessionDir)
        SessionStorageCodec.writeMetadataAtomically(
            sessionDir,
            SessionStorageCodec.StoredMetadata(
                id = sessionId,
                title = latest?.title ?: currentTitle,
                category = latest?.category ?: currentCategory,
                startedAtMillis = currentStartedAtMillis,
                endedAtMillis = null,
                status = RecordingStatus.RECORDING,
                chunkCount = chunkCount,
                totalBytes = totalBytes,
                estimatedDurationMs = estimatedDurationMs
            )
        )
    }

    override fun onChunkCompleted(
        sessionId: String,
        sessionDir: File,
        chunkFile: File,
        chunkIndex: Int,
        totalBytes: Long,
        estimatedDurationMs: Long
    ) {
        onChunkProgress(
            sessionId = sessionId,
            sessionDir = sessionDir,
            chunkCount = chunkIndex,
            totalBytes = totalBytes,
            estimatedDurationMs = estimatedDurationMs
        )
    }

    override fun onSessionFinished(
        sessionId: String,
        sessionDir: File,
        chunkCount: Int,
        totalBytes: Long,
        estimatedDurationMs: Long,
        completedCleanly: Boolean
    ) {
        val latest = SessionStorageCodec.readMetadata(sessionDir)
        SessionStorageCodec.writeMetadataAtomically(
            sessionDir,
            SessionStorageCodec.StoredMetadata(
                id = sessionId,
                title = latest?.title ?: currentTitle,
                category = latest?.category ?: currentCategory,
                startedAtMillis = currentStartedAtMillis,
                endedAtMillis = System.currentTimeMillis(),
                status = if (completedCleanly) RecordingStatus.COMPLETED else RecordingStatus.RECOVERED,
                chunkCount = chunkCount,
                totalBytes = totalBytes,
                estimatedDurationMs = estimatedDurationMs
            )
        )
    }
}
