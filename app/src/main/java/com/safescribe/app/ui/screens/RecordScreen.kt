package com.safescribe.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safescribe.app.R
import com.safescribe.app.recording.RecorderTelemetry
import com.safescribe.app.storage.SessionBookmark
import com.safescribe.app.storage.SessionCategory
import com.safescribe.app.ui.theme.BookmarkAmber
import com.safescribe.app.ui.theme.BookmarkAmberSoft
import com.safescribe.app.ui.theme.OutlineSubtle
import com.safescribe.app.ui.theme.RecordCoral
import com.safescribe.app.ui.theme.RecordCoralSoft
import com.safescribe.app.ui.theme.SurfaceDark
import com.safescribe.app.ui.theme.SurfaceElevated
import com.safescribe.app.ui.theme.TealPrimary
import com.safescribe.app.ui.theme.TealSoft
import com.safescribe.app.ui.theme.TextSecondary

@Composable
fun RecordScreen(
    telemetry: RecorderTelemetry,
    defaultCategory: SessionCategory,
    liveBookmarks: List<SessionBookmark>,
    isImportingAudio: Boolean,
    isPro: Boolean,
    freeUsedMinutes: Int,
    freeLimitMinutes: Int,
    onStartRecording: (title: String?, category: SessionCategory) -> Unit,
    onTogglePause: () -> Unit,
    onStopRecording: () -> Unit,
    onAddLiveBookmark: (label: String) -> Unit,
    onPickExternalAudio: () -> Unit,
    onOpenPaywall: () -> Unit
) {
    var selectedCategory by remember(defaultCategory) { mutableStateOf(defaultCategory) }
    var draftTitle by remember { mutableStateOf("") }
    var showBookmarkDialog by remember { mutableStateOf(false) }
    var bookmarkText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Privacy & Offline AI Guarantee Pill
        Surface(
            color = TealSoft,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, TealPrimary.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = TealPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.pill_offline_ai),
                    style = MaterialTheme.typography.labelMedium,
                    color = TealPrimary
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Category selector (editable before starting)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SessionCategory.entries.forEach { cat ->
                val selected = cat == selectedCategory
                FilterChip(
                    selected = selected,
                    enabled = !telemetry.isRecording,
                    onClick = { selectedCategory = cat },
                    label = { Text(cat.labelEs()) },
                    leadingIcon = {
                        Icon(
                            imageVector = cat.icon(),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = cat.accentColor().copy(alpha = 0.2f),
                        selectedLabelColor = cat.accentColor(),
                        selectedLeadingIconColor = cat.accentColor()
                    )
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        if (!telemetry.isRecording) {
            OutlinedTextField(
                value = draftTitle,
                onValueChange = { draftTitle = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.hint_optional_title)) },
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.height(16.dp))
        }

        // Main Studio Card: Waveform + Precision Timer + Crash-Safe Telemetry
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = BorderStroke(
                1.dp,
                if (telemetry.isRecording) RecordCoral.copy(alpha = 0.45f) else OutlineSubtle
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = when {
                        telemetry.isRecording && telemetry.isPaused -> stringResource(R.string.status_paused)
                        telemetry.isRecording -> stringResource(R.string.status_recording)
                        else -> stringResource(R.string.status_ready)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = when {
                        telemetry.isRecording && telemetry.isPaused -> BookmarkAmber
                        telemetry.isRecording -> RecordCoral
                        else -> TextSecondary
                    },
                    letterSpacing = 1.sp
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    text = formatDurationTimer(telemetry.elapsedMs),
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(Modifier.height(16.dp))

                LiveWaveformBarVisualizer(
                    bars = telemetry.waveformHistory,
                    isRecording = telemetry.isRecording && !telemetry.isPaused,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                )

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (telemetry.isRecording) {
                            "Bloques ADTS: ${telemetry.savedChunks} · ${formatBytes(telemetry.totalSavedBytes)}"
                        } else {
                            "AAC-LC + fsync cada 2s · Recuperación automática"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    if (telemetry.isRecording) {
                        Surface(
                            color = TealSoft,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "fsync OK",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = TealPrimary
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        // Primary Recording Controls
        if (!telemetry.isRecording) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .background(RecordCoralSoft, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Button(
                    onClick = {
                        onStartRecording(draftTitle.takeIf { it.isNotBlank() }, selectedCategory)
                        draftTitle = ""
                    },
                    modifier = Modifier.size(76.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RecordCoral,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Grabar",
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.hint_tap_to_record),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Pause / Resume
                OutlinedButton(
                    onClick = onTogglePause,
                    modifier = Modifier.height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, OutlineSubtle)
                ) {
                    Icon(
                        imageVector = if (telemetry.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (telemetry.isPaused) "Reanudar" else "Pausar")
                }

                // Stop & Save
                Button(
                    onClick = onStopRecording,
                    modifier = Modifier.size(72.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RecordCoral,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = "Detener",
                        modifier = Modifier.size(32.dp)
                    )
                }

                // Live Bookmark
                Button(
                    onClick = {
                        bookmarkText = ""
                        showBookmarkDialog = true
                    },
                    modifier = Modifier.height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BookmarkAmberSoft,
                        contentColor = BookmarkAmber
                    )
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Marcar")
                }
            }

            if (liveBookmarks.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Marcadores en vivo (${liveBookmarks.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = BookmarkAmber
                        )
                        Spacer(Modifier.height(6.dp))
                        liveBookmarks.takeLast(4).forEach { bm ->
                            Text(
                                text = "[${formatCompactDuration(bm.timestampMs)}] ${bm.label}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // Import External Audio Action Card (WhatsApp, MP3, M4A, WAV, OGG)
        Card(
            onClick = { if (!isImportingAudio) onPickExternalAudio() },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
            border = BorderStroke(1.dp, OutlineSubtle)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = TealSoft,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isImportingAudio) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = TealPrimary
                            )
                        } else {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null, tint = TealPrimary)
                        }
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.import_audio_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (!isPro) {
                            Surface(
                                color = BookmarkAmberSoft,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.badge_pro),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BookmarkAmber
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.import_audio_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        }

        if (!isPro) {
            Spacer(Modifier.height(14.dp))
            Card(
                onClick = onOpenPaywall,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = BorderStroke(1.dp, TealPrimary.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Plan Gratis · $freeUsedMinutes / $freeLimitMinutes min IA este mes",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Prueba 7 días gratis para transcripción ilimitada y exportar PDF/Word/SRT",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = "Pro",
                        color = TealPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }

    if (showBookmarkDialog) {
        AlertDialog(
            onDismissRequest = { showBookmarkDialog = false },
            title = { Text("Marcador en ${formatCompactDuration(telemetry.elapsedMs)}") },
            text = {
                OutlinedTextField(
                    value = bookmarkText,
                    onValueChange = { bookmarkText = it },
                    placeholder = { Text("Ej. Decisión de presupuesto, Fecha examen…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddLiveBookmark(bookmarkText.ifBlank { "Punto clave" })
                        showBookmarkDialog = false
                    }
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBookmarkDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun LiveWaveformBarVisualizer(
    bars: List<Float>,
    isRecording: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val count = 44
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        val centerY = size.height / 2f

        for (i in 0 until count) {
            val dataIdx = bars.size - count + i
            val amp = if (isRecording && dataIdx in bars.indices) {
                bars[dataIdx].coerceIn(0.06f, 1f)
            } else {
                0.08f
            }
            val barHeight = (size.height * amp).coerceAtLeast(5.dp.toPx())
            val x = i * (barWidth + gap)
            val color = when {
                !isRecording -> OutlineSubtle
                amp > 0.65f -> RecordCoral
                else -> TealPrimary
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x, centerY - barHeight / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
