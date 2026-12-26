package com.kinestretch.editor.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import java.util.Locale

object EditorColors {
    val Background = Color(0xFF121216)
    val Surface = Color(0xFF1C1C22)
    val SurfaceElevated = Color(0xFF262630)
    val Border = Color(0xFF343442)
    val AccentRed = Color(0xFFFF3B30)
    val MarkerYellow = Color(0xFFFFD60A)
    val ClipSelected = Color(0xFFFFD60A)
    val WavePeak = Color(0xFF38BDF8)
    val WaveRms = Color(0xFF0EA5E9)
    val VoicePeak = Color(0xFF34D399)
    val VoiceRms = Color(0xFF059669)
    val PauseHighlight = Color(0x59FF3B30)
    val TextTrackPill = Color(0xFF8B5CF6)
    val TextPrimary = Color(0xFFF4F4F8)
    val TextSecondary = Color(0xFF9E9EB0)
}

private val StudioColorScheme = darkColorScheme(
    primary = EditorColors.AccentRed,
    secondary = EditorColors.MarkerYellow,
    background = EditorColors.Background,
    surface = EditorColors.Surface,
    surfaceVariant = EditorColors.SurfaceElevated,
    onPrimary = Color.White,
    onBackground = EditorColors.TextPrimary,
    onSurface = EditorColors.TextPrimary,
    onSurfaceVariant = EditorColors.TextSecondary
)

@Composable
fun EditorTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = StudioColorScheme, content = content)
}

fun formatTimecode(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val minutes = safe / 60_000L
    val seconds = (safe % 60_000L) / 1_000L
    val millis = safe % 1_000L
    return String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis)
}
