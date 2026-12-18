package com.safescribe.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.safescribe.app.SafeScribeApp
import com.safescribe.app.billing.SubscriptionUiState
import com.safescribe.app.data.AppSettings
import com.safescribe.app.export.ExportFormat
import com.safescribe.app.export.TranscriptExporter
import com.safescribe.app.recording.RecorderTelemetry
import com.safescribe.app.service.RecordingServiceBus
import com.safescribe.app.service.SafeScribeRecordingService
import com.safescribe.app.storage.RecordingSession
import com.safescribe.app.storage.SearchHit
import com.safescribe.app.storage.SessionBookmark
import com.safescribe.app.storage.SessionCategory
import com.safescribe.app.storage.TranscriptDocument
import com.safescribe.app.storage.TranscriptSegment
import com.safescribe.app.summary.ByokConfig
import com.safescribe.app.summary.ByokSummaryClient
import com.safescribe.app.summary.OfflineExtractiveSummarizer
import com.safescribe.app.ui.playback.PlaybackState
import com.safescribe.app.ui.playback.SessionAudioPlayer
import com.safescribe.app.whisper.AudioPcmDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class TranscriptionProgressState(
    val sessionId: String? = null,
    val isRunning: Boolean = false,
    val progress: Float = 0f,
    val detectedLanguage: String? = null,
    val liveSegments: List<TranscriptSegment> = emptyList(),
    val stageLabel: String = ""
)

data class SafeScribeUiState(
    val sessions: List<RecordingSession> = emptyList(),
    val selectedSessionId: String? = null,
    val selectedTranscript: TranscriptDocument? = null,
    val liveBookmarks: List<SessionBookmark> = emptyList(),
    val searchQuery: String = "",
    val searchHits: List<SearchHit> = emptyList(),
    val categoryFilter: SessionCategory? = null,
    val transcription: TranscriptionProgressState = TranscriptionProgressState(),
    val isGeneratingByokSummary: Boolean = false,
    val isImportingAudio: Boolean = false,
    val showPaywall: Boolean = false,
    val paywallReason: String? = null,
    val statusBanner: String? = null
)

class SafeScribeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SafeScribeApp
    private val repo = app.recordingRepository
    private val whisperRepo = app.whisperAssetRepository
    val settingsRepo = app.settingsRepository
    val billingManager = app.billingManager

    val audioPlayer = SessionAudioPlayer(application.applicationContext, viewModelScope)

    val recorderTelemetry: StateFlow<RecorderTelemetry> = RecordingServiceBus.telemetry
    val playbackState: StateFlow<PlaybackState> = audioPlayer.state
    val settings: StateFlow<AppSettings> = settingsRepo.settings
    val subscription: StateFlow<SubscriptionUiState> = billingManager.state

    private val _uiState = MutableStateFlow(SafeScribeUiState())
    val uiState: StateFlow<SafeScribeUiState> = _uiState.asStateFlow()

    private var transcriptionJob: Job? = null

    init {
        refreshSessions()
        observeCompletedRecordings()
    }

    private fun observeCompletedRecordings() {
        viewModelScope.launch {
            RecordingServiceBus.lastCompletedSessionId.collect { finishedId ->
                if (finishedId != null) {
                    RecordingServiceBus.clearCompletedSessionEvent()
                    _uiState.update { it.copy(liveBookmarks = emptyList()) }
                    refreshSessions(openSessionId = finishedId)
                    if (settings.value.autoTranscribeOnStop) {
                        val session = _uiState.value.sessions.firstOrNull { it.id == finishedId }
                        if (session != null && billingManager.canTranscribeDuration(session.estimatedDurationMs)) {
                            transcribeSession(session)
                        }
                    }
                }
            }
        }
    }

    fun refreshSessions(openSessionId: String? = null) {
        viewModelScope.launch {
            val activeId = recorderTelemetry.value.sessionId
            val transcribingId = _uiState.value.transcription.takeIf { it.isRunning }?.sessionId
            val scanned = withContext(Dispatchers.IO) {
                repo.scanAndRecoverSessions(
                    activeSessionId = activeId,
                    transcribingSessionId = transcribingId
                )
            }
            val targetSelectedId = openSessionId ?: _uiState.value.selectedSessionId
            val selectedSession = scanned.firstOrNull { it.id == targetSelectedId }
            val transcript = if (selectedSession != null) {
                withContext(Dispatchers.IO) { repo.readTranscript(selectedSession.folder) }
            } else {
                null
            }
            val currentQuery = _uiState.value.searchQuery
            val hits = if (currentQuery.length >= 2) {
                withContext(Dispatchers.IO) { repo.searchAcrossSessions(currentQuery, scanned) }
            } else {
                emptyList()
            }

            _uiState.update {
                it.copy(
                    sessions = scanned,
                    selectedSessionId = selectedSession?.id,
                    selectedTranscript = transcript,
                    searchHits = hits
                )
            }
        }
    }

    fun startRecording(title: String?, category: SessionCategory) {
        audioPlayer.stop()
        settingsRepo.setDefaultCategory(category)
        _uiState.update { it.copy(liveBookmarks = emptyList()) }
        SafeScribeRecordingService.startRecording(app.applicationContext, title, category)
    }

    fun togglePauseRecording() {
        SafeScribeRecordingService.togglePause(app.applicationContext)
    }

    fun stopRecording() {
        SafeScribeRecordingService.stopRecording(app.applicationContext)
    }

    fun addLiveBookmark(label: String) {
        val telemetry = recorderTelemetry.value
        val activeId = telemetry.sessionId ?: return
        val sessionDir = File(File(app.filesDir, "recordings"), activeId)
        val ts = telemetry.elapsedMs
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) {
                repo.addBookmark(sessionDir, ts, label.ifBlank { "Punto clave" })
            }
            _uiState.update {
                it.copy(
                    liveBookmarks = (it.liveBookmarks + created).sortedBy { b -> b.timestampMs },
                    statusBanner = "Marcador guardado en ${OfflineExtractiveSummarizer.formatMmSs(ts)}"
                )
            }
        }
    }

    fun openSession(sessionId: String, seekToMs: Long? = null) {
        viewModelScope.launch {
            val session = _uiState.value.sessions.firstOrNull { it.id == sessionId } ?: return@launch
            val transcript = withContext(Dispatchers.IO) { repo.readTranscript(session.folder) }
            _uiState.update {
                it.copy(
                    selectedSessionId = sessionId,
                    selectedTranscript = transcript
                )
            }
            if (seekToMs != null && seekToMs > 0L) {
                playSessionFrom(session, seekToMs)
            }
        }
    }

    fun closeSessionDetail() {
        _uiState.update { it.copy(selectedSessionId = null, selectedTranscript = null) }
    }

    fun playOrToggleSession(session: RecordingSession) {
        audioPlayer.playOrToggle(session.id) { repo.prepareAudioFile(session) }
    }

    fun playSessionFrom(session: RecordingSession, timestampMs: Long) {
        audioPlayer.playFrom(session.id, timestampMs) { repo.prepareAudioFile(session) }
    }

    fun addBookmarkToSession(session: RecordingSession, timestampMs: Long, label: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.addBookmark(session.folder, timestampMs, label)
            }
            refreshSessions(openSessionId = session.id)
            showBanner("Marcador añadido")
        }
    }

    fun deleteBookmarkFromSession(session: RecordingSession, bookmarkId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.deleteBookmark(session.folder, bookmarkId)
            }
            refreshSessions(openSessionId = session.id)
        }
    }

    fun renameSession(session: RecordingSession, newTitle: String, newCategory: SessionCategory) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.updateSessionTitleAndCategory(session.folder, newTitle, newCategory)
            }
            refreshSessions(openSessionId = session.id)
        }
    }

    fun deleteSession(session: RecordingSession) {
        if (playbackState.value.sessionId == session.id) {
            audioPlayer.stop()
        }
        if (_uiState.value.transcription.sessionId == session.id) {
            cancelTranscription()
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.deleteSession(session) }
            if (_uiState.value.selectedSessionId == session.id) {
                _uiState.update { it.copy(selectedSessionId = null, selectedTranscript = null) }
            }
            refreshSessions()
            showBanner("Grabación eliminada")
        }
    }

    fun setCategoryFilter(category: SessionCategory?) {
        _uiState.update { it.copy(categoryFilter = category) }
    }

    fun setSearchQuery(query: String) {
        if (query.trim().length >= 2 && !subscription.value.isPro) {
            _uiState.update {
                it.copy(
                    searchQuery = query,
                    showPaywall = true,
                    paywallReason = "La búsqueda global en todas tus grabaciones es una función Pro."
                )
            }
            return
        }
        _uiState.update { it.copy(searchQuery = query) }
        viewModelScope.launch {
            val hits = if (query.trim().length >= 2) {
                withContext(Dispatchers.IO) {
                    repo.searchAcrossSessions(query, _uiState.value.sessions)
                }
            } else {
                emptyList()
            }
            _uiState.update { it.copy(searchHits = hits) }
        }
    }

    /**
     * Imports external audio (MP3, M4A, WAV, OGG/OPUS, WhatsApp voice note). Pro feature.
     */
    fun importExternalAudio(uri: Uri) {
        if (!subscription.value.isPro) {
            openPaywall("Importar audios externos (WhatsApp, MP3, M4A, WAV) es una función Pro.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingAudio = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = resolveDisplayName(uri) ?: "audio_importado.m4a"
                    val inputStream = app.contentResolver.openInputStream(uri)
                        ?: error("No se pudo abrir el archivo seleccionado")
                    val session = inputStream.use { stream ->
                        repo.importExternalAudio(
                            inputStream = stream,
                            originalFileName = fileName,
                            category = settings.value.defaultCategory
                        )
                    }
                    // Probe real duration by decoding audio header if needed
                    val audioFile = repo.prepareAudioFile(session)
                    if (audioFile != null) {
                        val decoded = runCatching { AudioPcmDecoder.decodeTo16kMono(audioFile) }.getOrNull()
                        if (decoded != null && decoded.durationMs > 0L) {
                            repo.updateSessionDuration(session.folder, decoded.durationMs)
                        }
                    }
                    session.id
                }
            }
            _uiState.update { it.copy(isImportingAudio = false) }
            result.onSuccess { newId ->
                refreshSessions(openSessionId = newId)
                showBanner("Audio importado y listo para transcribir offline")
            }.onFailure { err ->
                showBanner("Error al importar: ${err.message}")
            }
        }
    }

    fun transcribeSession(session: RecordingSession) {
        if (_uiState.value.transcription.isRunning) {
            showBanner("Ya hay una transcripción offline en curso")
            return
        }
        if (!billingManager.canTranscribeDuration(session.estimatedDurationMs)) {
            openPaywall(
                "Has alcanzado el límite gratuito de ${subscription.value.freeLimitMinutes} min/mes. " +
                    "Activa SafeScribe Pro (7 días gratis) para transcribir sin límites."
            )
            return
        }

        transcriptionJob?.cancel()
        transcriptionJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    transcription = TranscriptionProgressState(
                        sessionId = session.id,
                        isRunning = true,
                        progress = 0.02f,
                        stageLabel = "Preparando audio y motor Whisper Base…"
                    )
                )
            }
            refreshSessions(openSessionId = _uiState.value.selectedSessionId)

            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val audioFile = repo.prepareAudioFile(session)
                        ?: error("No se encontró audio válido en la sesión")
                    val decoded = AudioPcmDecoder.decodeTo16kMono(audioFile)
                    if (decoded.durationMs > 0L) {
                        repo.updateSessionDuration(session.folder, decoded.durationMs)
                    }

                    _uiState.update {
                        it.copy(
                            transcription = it.transcription.copy(
                                progress = 0.08f,
                                stageLabel = "Cargando IA local Whisper Base INT8…"
                            )
                        )
                    }

                    val engine = whisperRepo.getOrCreateEngine()
                    val doc = engine.transcribePcm16k(
                        pcm16k = decoded.pcm16k,
                        languageCode = settings.value.languageCode,
                        onProgress = { wp ->
                            _uiState.update { state ->
                                state.copy(
                                    transcription = state.transcription.copy(
                                        progress = (0.10f + wp.fraction * 0.88f).coerceIn(0.10f, 0.98f),
                                        detectedLanguage = wp.detectedLanguage,
                                        liveSegments = wp.completedSegments,
                                        stageLabel = "Transcribiendo 100% offline… ${(wp.fraction * 100).toInt()}%"
                                    )
                                )
                            }
                        }
                    )

                    val bookmarks = repo.readBookmarks(session.folder)
                    val offlineSummary = OfflineExtractiveSummarizer.summarize(
                        doc = doc,
                        bookmarks = bookmarks,
                        isSpanish = doc.languageCode != "en"
                    )
                    val finalDoc = doc.copy(offlineSummary = offlineSummary)
                    repo.saveTranscript(session.folder, finalDoc)
                    billingManager.recordFreeTranscriptionUsage(decoded.durationMs)
                    finalDoc
                }
            }

            _uiState.update { it.copy(transcription = TranscriptionProgressState()) }

            result.onSuccess { doc ->
                refreshSessions(openSessionId = _uiState.value.selectedSessionId)
                if (_uiState.value.selectedSessionId == session.id) {
                    _uiState.update { it.copy(selectedTranscript = doc) }
                }
                showBanner(
                    if (doc.segments.isEmpty()) "No se detectó voz clara en el audio"
                    else "Transcripción completada (${doc.wordCount} palabras · ${doc.languageCode.uppercase()})"
                )
            }.onFailure { err ->
                refreshSessions(openSessionId = _uiState.value.selectedSessionId)
                showBanner("Error al transcribir: ${err.message ?: "desconocido"}")
            }
        }
    }

    fun cancelTranscription() {
        transcriptionJob?.cancel()
        transcriptionJob = null
        _uiState.update { it.copy(transcription = TranscriptionProgressState()) }
        refreshSessions(openSessionId = _uiState.value.selectedSessionId)
        showBanner("Transcripción cancelada")
    }

    fun generateByokSummary(session: RecordingSession) {
        val doc = _uiState.value.selectedTranscript ?: return
        if (!subscription.value.isPro) {
            openPaywall("El resumen IA avanzado con tu propia clave (BYOK) es una función Pro.")
            return
        }
        val byok = settings.value.byok
        if (!byok.enabled) {
            showBanner("Activa el modo BYOK e introduce tu API Key en Ajustes.")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingByokSummary = true) }
            val result = ByokSummaryClient.generateSummary(
                config = byok,
                category = session.category,
                title = session.title,
                transcript = doc
            )
            _uiState.update { it.copy(isGeneratingByokSummary = false) }
            result.onSuccess { summaryText ->
                withContext(Dispatchers.IO) {
                    repo.saveByokSummary(session.folder, summaryText)
                }
                val updatedDoc = doc.copy(byokSummary = summaryText)
                _uiState.update { it.copy(selectedTranscript = updatedDoc) }
                refreshSessions(openSessionId = session.id)
                showBanner("Resumen IA generado")
            }.onFailure { err ->
                showBanner("Error BYOK: ${err.message}")
            }
        }
    }

    fun exportAndShare(session: RecordingSession, format: ExportFormat): Intent? {
        if (format.requiresPro && !subscription.value.isPro) {
            openPaywall("Exportar a ${format.extension.uppercase()} (PDF, Word, Markdown, SRT) es una función Pro.")
            return null
        }
        val doc = _uiState.value.selectedTranscript ?: repo.readTranscript(session.folder)
        if (doc == null || doc.segments.isEmpty()) {
            showBanner("Transcribe la grabación primero para exportarla.")
            return null
        }
        val exportDir = File(app.cacheDir, "exports")
        val file = TranscriptExporter.export(format, session, doc, exportDir)
        return buildShareIntent(file, format.mimeType, session.title)
    }

    fun shareRawAudio(session: RecordingSession): Intent? {
        val audioFile = repo.prepareAudioFile(session)
        if (audioFile == null || !audioFile.exists()) {
            showBanner("No se pudo preparar el archivo de audio")
            return null
        }
        val mime = when (audioFile.extension.lowercase()) {
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            else -> "audio/aac"
        }
        return buildShareIntent(audioFile, mime, session.title)
    }

    private fun buildShareIntent(file: File, mimeType: String, title: String): Intent {
        val uri = FileProvider.getUriForFile(
            app.applicationContext,
            "${app.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun updateByokConfig(config: ByokConfig) {
        settingsRepo.updateByok(config)
        showBanner("Configuración BYOK guardada")
    }

    fun openPaywall(reason: String? = null) {
        _uiState.update { it.copy(showPaywall = true, paywallReason = reason) }
    }

    fun closePaywall() {
        _uiState.update { it.copy(showPaywall = false, paywallReason = null) }
    }

    fun showBanner(message: String) {
        _uiState.update { it.copy(statusBanner = message) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    override fun onCleared() {
        audioPlayer.stop()
        super.onCleared()
    }
}
