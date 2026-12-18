package com.safescribe.app.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.School
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.safescribe.app.R
import com.safescribe.app.storage.SessionCategory
import com.safescribe.app.ui.theme.BookmarkAmber
import com.safescribe.app.ui.theme.IndigoPro
import com.safescribe.app.ui.theme.RecordCoral
import com.safescribe.app.ui.theme.TealPrimary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SessionCategory.labelEs(): String = when (this) {
    SessionCategory.MEETING -> stringResource(R.string.cat_meeting)
    SessionCategory.CLASS -> stringResource(R.string.cat_class)
    SessionCategory.CONSULTATION -> stringResource(R.string.cat_consultation)
    SessionCategory.INTERVIEW -> stringResource(R.string.cat_interview)
    SessionCategory.NOTE -> stringResource(R.string.cat_note)
}

fun SessionCategory.icon(): ImageVector = when (this) {
    SessionCategory.MEETING -> Icons.Rounded.Groups
    SessionCategory.CLASS -> Icons.Rounded.School
    SessionCategory.CONSULTATION -> Icons.Rounded.MedicalServices
    SessionCategory.INTERVIEW -> Icons.Rounded.Mic
    SessionCategory.NOTE -> Icons.Rounded.Description
}

fun SessionCategory.accentColor(): Color = when (this) {
    SessionCategory.MEETING -> TealPrimary
    SessionCategory.CLASS -> IndigoPro
    SessionCategory.CONSULTATION -> RecordCoral
    SessionCategory.INTERVIEW -> BookmarkAmber
    SessionCategory.NOTE -> Color(0xFF60A5FA)
}

fun formatDurationTimer(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}

fun formatCompactDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%dh %02dm", h, m)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

fun formatDateShort(epochMs: Long): String =
    SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(epochMs))

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}
