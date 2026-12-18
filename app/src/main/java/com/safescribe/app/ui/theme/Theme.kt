package com.safescribe.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val ObsidianBg = Color(0xFF0A0E17)
val SurfaceDark = Color(0xFF121826)
val SurfaceElevated = Color(0xFF1A2235)
val OutlineSubtle = Color(0xFF28344D)

val TealPrimary = Color(0xFF00D2B8)
val TealDark = Color(0xFF008F7D)
val TealSoft = Color(0x2200D2B8)

val RecordCoral = Color(0xFFFF4B5C)
val RecordCoralSoft = Color(0x26FF4B5C)

val BookmarkAmber = Color(0xFFFFB84D)
val BookmarkAmberSoft = Color(0x24FFB84D)

val IndigoPro = Color(0xFF7C8CFF)
val TextPrimary = Color(0xFFF3F6FC)
val TextSecondary = Color(0xFF94A3B8)

private val SafeScribeColorScheme = darkColorScheme(
    primary = TealPrimary,
    onPrimary = Color(0xFF03231E),
    primaryContainer = Color(0xFF0D3A37),
    onPrimaryContainer = TealPrimary,
    secondary = IndigoPro,
    onSecondary = Color(0xFF0B102E),
    secondaryContainer = Color(0xFF1E2652),
    onSecondaryContainer = Color(0xFFD6DCFF),
    tertiary = BookmarkAmber,
    onTertiary = Color(0xFF2C1B00),
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = OutlineSubtle,
    error = RecordCoral,
    onError = Color.White
)

private val SafeScribeTypography = Typography(
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun SafeScribeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SafeScribeColorScheme,
        typography = SafeScribeTypography,
        content = content
    )
}
