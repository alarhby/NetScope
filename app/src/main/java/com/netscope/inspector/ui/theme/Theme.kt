package com.netscope.inspector.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.netscope.inspector.analysis.DomainClassifier
import com.netscope.inspector.analysis.MediaDetector
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object NetColors {
    val Bg = Color(0xFF0F1420)
    val Surface = Color(0xFF171E2E)
    val SurfaceElevated = Color(0xFF1F293D)
    val Border = Color(0xFF2B3852)
    val Primary = Color(0xFF3DDC97)
    val Secondary = Color(0xFF5AB0FF)
    val Warning = Color(0xFFFFC857)
    val Danger = Color(0xFFFF6B6B)
    val Purple = Color(0xFFA78BFA)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)

    fun categoryColor(category: String): Color = when (category) {
        DomainClassifier.AD -> Danger
        DomainClassifier.TRACKER -> Warning
        DomainClassifier.MEDIA -> Purple
        DomainClassifier.CDN -> Secondary
        DomainClassifier.SOCIAL -> Color(0xFF38BDF8)
        DomainClassifier.API -> Primary
        else -> TextSecondary
    }

    fun mediaColor(mediaType: String): Color = when (mediaType) {
        MediaDetector.HLS -> Danger
        MediaDetector.DASH -> Warning
        MediaDetector.VIDEO -> Purple
        MediaDetector.AUDIO -> Primary
        MediaDetector.IMAGE -> Secondary
        else -> TextSecondary
    }
}

private val DarkPalette = darkColorScheme(
    primary = NetColors.Primary,
    onPrimary = Color(0xFF062016),
    secondary = NetColors.Secondary,
    onSecondary = Color(0xFF061B2E),
    background = NetColors.Bg,
    onBackground = NetColors.TextPrimary,
    surface = NetColors.Surface,
    onSurface = NetColors.TextPrimary,
    surfaceVariant = NetColors.SurfaceElevated,
    onSurfaceVariant = NetColors.TextSecondary,
    error = NetColors.Danger
)

@Composable
fun NetScopeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        content = content
    )
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

fun formatTime(timestamp: Long): String {
    return SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestamp))
}
