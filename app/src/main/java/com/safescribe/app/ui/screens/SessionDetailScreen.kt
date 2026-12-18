package com.safescribe.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Transcribe
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.safescribe.app.export.ExportFormat
import com.safescribe.app.storage.RecordingSession
import com.safescribe.app.storage.SessionCategory
import com.safescribe.app.storage.TranscriptDocument
import com.safescribe.app.ui.TranscriptionProgressState
import com.safescribe.app.ui.playback.PlaybackState
import com.safescribe.app.ui.theme.BookmarkAmber
import com.safescribe.app.ui.theme.BookmarkAmberSoft
import com.safescribe.app.ui.theme.IndigoPro
import com.safescribe.app.ui.theme.OutlineSubtle
import com.safescribe.app.ui.theme.RecordCoral
import com.safescribe.app.ui.theme.SurfaceDark
import com.safescribe.app.ui.theme.SurfaceElevated
import com.safescribe.app.ui.theme.TealPrimary
import com.safescribe.app.ui.theme.TealSoft
import com.safescribe.app.ui.theme.TextSecondary

@Composable
fun SessionDetailScreen(
    session: RecordingSession,
    transcript: TranscriptDocument?,
    playback: PlaybackState,
    transcription: TranscriptionProgressState,
    isGeneratingByok: Boolean,
    byokEnabled: Boolean,
    isPro: Boolean,
    onBack: () -> Unit,
    onPlayToggle: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipBy: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onPlayFrom: (Long) -> Unit,
    onStartTranscribe: () -> Unit,
    onCancelTranscribe: () -> Unit,
    onGenerateByokSummary: () -> Unit,
    onAddBookmark: (timestampMs: Long, label: String) -> Unit,
    onDeleteBookmark: (bookmarkId: String) -> Unit,
    onRenameSession: (newTitle: String, newCategory: SessionCategory) -> Unit,
    onExportFormat: (ExportFormat) -> Unit,
    onShareAudio: () -> Unit,
    onCopiedNotice: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var inSessionQuery by remember { mutableStateOf("") }
    var showExportSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showAddBookmarkDialog by remember { mutableStateOf(false) }

    val isThisPlayingSession = playback.sessionId == session.id
    val currentPosMs = if (isThisPlayingSession) playback.positionMs else 0L
    val totalDurMs = if (isThisPlayingSession && playback.durationMs > 0L) {
        playback.durationMs
    } else {
        session.estimatedDurationMs.coerceAtLeast(1L)
    }

    val isThisTranscribing = transcription.isRunning && transcription.sessionId == session.id

    Column(modifier = Modifier.fillMaxSize()) {
        // Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${session.category.labelEs()} · ${formatDateShort(session.startedAtMillis)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }
            IconButton(onClick = { showRenameDialog = true }) {
                Icon(Icons.Rounded.Edit, contentDescription = "Renombrar")
            }
            IconButton(onClick = { showExportSheet = true }) {
                Icon(Icons.Rounded.Share, contentDescription = "Exportar", tint = TealPrimary)
            }
        }

        // Audio Player Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = BorderStroke(1.dp, OutlineSubtle)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Slider(
                    value = (currentPosMs.toFloat() / totalDurMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { frac ->
                        val target = (frac * totalDurMs).toLong()
                        if (isThisPlayingSession) onSeekTo(target) else onPlayFrom(target)
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = TealPrimary,
                        activeTrackColor = TealPrimary
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatCompactDuration(currentPosMs),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = TextSecondary
                    )
                    Text(
                        text = formatCompactDuration(totalDurMs),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = TextSecondary
                    )
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onCycleSpeed) {
                        Text("${playback.speed}x", color = TealPrimary)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(onClick = { onSkipBy(-10_000L) }) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "-10s")
                        }

                        Button(
                            onClick = onPlayToggle,
                            modifier = Modifier.size(50.dp),
                            shape = CircleShape,
                            contentPadding = PaddingValues(0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TealPrimary)
                        ) {
                            if (isThisPlayingSession && playback.isPreparing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = if (isThisPlayingSession && playback.isPlaying) {
                                        Icons.Rounded.Pause
                                    } else {
                                        Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = "Reproducir",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }

                        IconButton(onClick = { onSkipBy(10_000L) }) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "+10s")
                        }
                    }

                    IconButton(onClick = { showAddBookmarkDialog = true }) {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = "Añadir marcador", tint = BookmarkAmber)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Live Transcription Progress Banner OR Transcribe CTA
        if (isThisTranscribing) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = TealSoft),
                border = BorderStroke(1.dp, TealPrimary.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = transcription.stageLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = TealPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onCancelTranscribe) {
                            Text("Cancelar", color = RecordCoral)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { transcription.progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = TealPrimary
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        } else if (transcript == null || transcript.segments.isEmpty()) {
            Button(
                onClick = onStartTranscribe,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TealPrimary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Rounded.Transcribe, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Transcribir 100% Offline (Whisper Base)")
            }
            Spacer(Modifier.height(8.dp))
        }

        // Sub-tabs: Transcripción | Resumen | Marcadores
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = SurfaceDark,
            contentColor = TealPrimary
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Transcripción") }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Resumen") }
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Marcadores (${session.bookmarks.size})") }
            )
        }

        // Tab Body
        when (selectedTab) {
            0 -> {
                val activeSegments = if (isThisTranscribing && transcription.liveSegments.isNotEmpty()) {
                    transcription.liveSegments
                } else {
                    transcript?.segments.orEmpty()
                }
                val filteredSegments = remember(activeSegments, inSessionQuery) {
                    val q = inSessionQuery.trim()
                    if (q.isEmpty()) activeSegments
                    else activeSegments.filter { it.text.contains(q, ignoreCase = true) }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                ) {
                    if (activeSegments.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = inSessionQuery,
                                onValueChange = { inSessionQuery = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                trailingIcon = {
                                    if (inSessionQuery.isNotEmpty()) {
                                        IconButton(onClick = { inSessionQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                                placeholder = { Text("Buscar en este audio…") }
                            )
                            IconButton(
                                onClick = {
                                    val text = activeSegments.joinToString("\n") {
                                        "[${formatCompactDuration(it.startMs)}] ${it.text}"
                                    }
                                    clipboard.setText(AnnotatedString(text))
                                    onCopiedNotice("Transcripción copiada al portapapeles")
                                }
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copiar")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    if (filteredSegments.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = if (isThisTranscribing) {
                                    "Procesando primer bloque de audio con Whisper Base…"
                                } else if (activeSegments.isEmpty()) {
                                    "Pulsa \"Transcribir 100% Offline\" para obtener texto con marcas de tiempo."
                                } else {
                                    "Sin coincidencias en esta grabación."
                                },
                                color = TextSecondary
                            )
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            items(filteredSegments, key = { "${it.index}_${it.startMs}" }) { seg ->
                                val isActive = isThisPlayingSession &&
                                    currentPosMs in seg.startMs..seg.endMs.coerceAtLeast(seg.startMs + 500L)
                                Card(
                                    onClick = { onPlayFrom(seg.startMs) },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isActive) TealSoft else SurfaceDark
                                    ),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isActive) TealPrimary else OutlineSubtle
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Surface(
                                            color = TealSoft,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = formatCompactDuration(seg.startMs),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontFamily = FontFamily.Monospace,
                                                color = TealPrimary
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = seg.text,
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            if (!isThisTranscribing) {
                                item {
                                    Spacer(Modifier.height(4.dp))
                                    OutlinedButton(
                                        onClick = onStartTranscribe,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("Volver a transcribir offline")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (transcript == null || transcript.segments.isEmpty()) {
                        Text(
                            text = "Transcribe la grabación para generar automáticamente el resumen 100% offline.",
                            color = TextSecondary
                        )
                    } else {
                        // 100% Offline Summary Card
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                            border = BorderStroke(1.dp, OutlineSubtle)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "Resumen 100% Offline",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TealPrimary
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = transcript.offlineSummary ?: "Sin puntos suficientes para resumir.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }

                        // Optional BYOK LLM Summary Card
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                            border = BorderStroke(1.dp, IndigoPro.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = IndigoPro)
                                    Text(
                                        text = "Resumen IA avanzado (BYOK opcional)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = IndigoPro
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                if (!transcript.byokSummary.isNullOrBlank()) {
                                    Text(
                                        text = transcript.byokSummary,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Spacer(Modifier.height(10.dp))
                                } else {
                                    Text(
                                        text = if (byokEnabled) {
                                            "Usa tu propia API Key configurada en Ajustes (OpenAI, Gemini u Ollama LAN) para generar un acta o apuntes completos."
                                        } else {
                                            "Desactivado por defecto para privacidad total. Si deseas usarlo, activa BYOK con tu propia API Key en Ajustes."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                    Spacer(Modifier.height(10.dp))
                                }
                                Button(
                                    onClick = onGenerateByokSummary,
                                    enabled = !isGeneratingByok,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPro)
                                ) {
                                    if (isGeneratingByok) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onSecondary
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Generando resumen…")
                                    } else {
                                        Text(
                                            if (transcript.byokSummary.isNullOrBlank()) "Generar con mi API Key"
                                            else "Regenerar resumen IA"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    OutlinedButton(
                        onClick = { showAddBookmarkDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, tint = BookmarkAmber)
                        Spacer(Modifier.width(8.dp))
                        Text("Añadir marcador en ${formatCompactDuration(currentPosMs)}")
                    }
                    Spacer(Modifier.height(12.dp))
                    if (session.bookmarks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No hay marcadores en esta grabación.", color = TextSecondary)
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(session.bookmarks, key = { it.id }) { bm ->
                                Card(
                                    onClick = { onPlayFrom(bm.timestampMs) },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                                    border = BorderStroke(1.dp, OutlineSubtle)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            color = BookmarkAmberSoft,
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = formatCompactDuration(bm.timestampMs),
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontFamily = FontFamily.Monospace,
                                                color = BookmarkAmber
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = bm.label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Borrar", tint = TextSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExportSheet) {
        ExportBottomSheet(
            isPro = isPro,
            hasTranscript = transcript != null && transcript.segments.isNotEmpty(),
            onDismiss = { showExportSheet = false },
            onSelectFormat = { fmt ->
                showExportSheet = false
                onExportFormat(fmt)
            },
            onShareAudio = {
                showExportSheet = false
                onShareAudio()
            }
        )
    }

    if (showRenameDialog) {
        var titleInput by remember(session.title) { mutableStateOf(session.title) }
        var categoryInput by remember(session.category) { mutableStateOf(session.category) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Editar grabación") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Título") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SessionCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = categoryInput == cat,
                                onClick = { categoryInput = cat },
                                label = { Text(cat.labelEs()) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameSession(titleInput, categoryInput)
                        showRenameDialog = false
                    }
                ) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancelar") }
            }
        )
    }

    if (showAddBookmarkDialog) {
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddBookmarkDialog = false },
            title = { Text("Nuevo marcador (${formatCompactDuration(currentPosMs)})") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    placeholder = { Text("Ej. Punto clave, Acuerdo, Tarea…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddBookmark(currentPosMs, note.ifBlank { "Marcador" })
                        showAddBookmarkDialog = false
                    }
                ) { Text("Añadir") }
            },
            dismissButton = {
                TextButton(onClick = { showAddBookmarkDialog = false }) { Text("Cancelar") }
            }
        )
    }
}
