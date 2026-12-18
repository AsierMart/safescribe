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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.safescribe.app.storage.RecordingSession
import com.safescribe.app.storage.RecordingStatus
import com.safescribe.app.storage.SearchHit
import com.safescribe.app.storage.SessionCategory
import com.safescribe.app.storage.TranscriptStatus
import com.safescribe.app.ui.theme.BookmarkAmber
import com.safescribe.app.ui.theme.BookmarkAmberSoft
import com.safescribe.app.ui.theme.OutlineSubtle
import com.safescribe.app.ui.theme.RecordCoral
import com.safescribe.app.ui.theme.SurfaceDark
import com.safescribe.app.ui.theme.SurfaceElevated
import com.safescribe.app.ui.theme.TealPrimary
import com.safescribe.app.ui.theme.TealSoft
import com.safescribe.app.ui.theme.TextSecondary

@Composable
fun LibraryScreen(
    sessions: List<RecordingSession>,
    categoryFilter: SessionCategory?,
    searchQuery: String,
    searchHits: List<SearchHit>,
    isPro: Boolean,
    onCategoryFilterChanged: (SessionCategory?) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onOpenSession: (sessionId: String, seekToMs: Long?) -> Unit,
    onDeleteSession: (RecordingSession) -> Unit
) {
    var pendingDelete by remember { mutableStateOf<RecordingSession?>(null) }

    val filteredSessions = remember(sessions, categoryFilter) {
        if (categoryFilter == null) sessions
        else sessions.filter { it.category == categoryFilter }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))

        // Global full-text search across all offline transcripts & bookmarks
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChanged,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChanged("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Limpiar")
                    }
                }
            },
            placeholder = {
                Text(
                    if (isPro) "Buscar en todas las transcripciones y marcadores…"
                    else "Búsqueda global en audios (Pro)…"
                )
            }
        )

        Spacer(Modifier.height(10.dp))

        // Category Filter Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = categoryFilter == null,
                onClick = { onCategoryFilterChanged(null) },
                label = { Text("Todas (${sessions.size})") }
            )
            SessionCategory.entries.forEach { cat ->
                val count = sessions.count { it.category == cat }
                FilterChip(
                    selected = categoryFilter == cat,
                    onClick = { onCategoryFilterChanged(if (categoryFilter == cat) null else cat) },
                    label = { Text("${cat.labelEs()} ($count)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = cat.accentColor().copy(alpha = 0.2f),
                        selectedLabelColor = cat.accentColor()
                    )
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (searchQuery.trim().length >= 2) {
            // Show timestamped search hits
            if (searchHits.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Sin coincidencias para \"$searchQuery\"",
                        color = TextSecondary
                    )
                }
            } else {
                Text(
                    text = "${searchHits.size} coincidencias encontradas — toca para saltar al segundo exacto",
                    style = MaterialTheme.typography.labelMedium,
                    color = TealPrimary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(searchHits) { hit ->
                        Card(
                            onClick = { onOpenSession(hit.sessionId, hit.timestampMs) },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                            border = BorderStroke(1.dp, OutlineSubtle)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = hit.sessionTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        color = if (hit.isBookmark) BookmarkAmberSoft else TealSoft,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = formatCompactDuration(hit.timestampMs),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (hit.isBookmark) BookmarkAmber else TealPrimary
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = hit.snippet,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        } else if (filteredSessions.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Tu biblioteca privada está vacía",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Graba una reunión o clase en la pestaña Grabar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filteredSessions, key = { it.id }) { session ->
                    SessionCard(
                        session = session,
                        onClick = { onOpenSession(session.id, null) },
                        onDeleteClick = { pendingDelete = session }
                    )
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Eliminar grabación") },
            text = { Text("Se borrarán permanentemente el audio, marcadores y transcripción de \"${target.title}\".") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteSession(target)
                        pendingDelete = null
                    }
                ) {
                    Text("Eliminar", color = RecordCoral)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun SessionCard(
    session: RecordingSession,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, OutlineSubtle)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = session.category.accentColor().copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = session.category.icon(),
                            contentDescription = null,
                            tint = session.category.accentColor(),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = session.category.labelEs(),
                            style = MaterialTheme.typography.labelMedium,
                            color = session.category.accentColor()
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                if (session.status == RecordingStatus.RECOVERED) {
                    Surface(
                        color = BookmarkAmberSoft,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = BookmarkAmber,
                                modifier = Modifier.size(13.dp)
                            )
                            Text("Recuperada", style = MaterialTheme.typography.labelMedium, color = BookmarkAmber)
                        }
                    }
                } else if (session.isImported) {
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            "Importado",
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                IconButton(onClick = onDeleteClick, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Eliminar",
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = session.title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = "${formatDateShort(session.startedAtMillis)}  ·  ${formatCompactDuration(session.estimatedDurationMs)}  ·  ${formatBytes(session.totalBytes)}",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            if (!session.transcriptPreview.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = session.transcriptPreview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                when (session.transcriptStatus) {
                    TranscriptStatus.TRANSCRIBING -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = TealPrimary)
                            Text("Transcribiendo offline…", style = MaterialTheme.typography.labelMedium, color = TealPrimary)
                        }
                    }
                    TranscriptStatus.READY -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = TealPrimary, modifier = Modifier.size(15.dp))
                            Text(
                                text = "${session.transcriptWordCount} palabras · ${(session.transcriptLanguage ?: "es").uppercase()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = TealPrimary
                            )
                        }
                    }
                    else -> {
                        Text(
                            text = "Sin transcribir aún · Toca para transcribir",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                }

                if (session.bookmarks.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = BookmarkAmber, modifier = Modifier.size(14.dp))
                        Text(
                            text = "${session.bookmarks.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = BookmarkAmber
                        )
                    }
                }
            }
        }
    }
}
