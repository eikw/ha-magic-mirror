package com.example.hamagicmirror.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

object MirrorColors {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF141414)
    val SurfaceWarning = Color(0xFF2B0B0B)
    val Border = Color(0xFF333333)
    val BorderWarning = Color(0xFFFF5252)
    val Divider = Color(0xFF1A1A1A)
    val GraphGrid = Color(0xFF2A2A2A)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFAAAAAA)
    val TextMuted = Color(0xFF666666)
    val TextClose = Color(0xFF888888)
    val WarningIcon = Color(0xFFFF6B6B)
    val WarningClose = Color(0xFFFF8A8A)
    val AccentActive = Color(0xFFFFD54F)
}

object MirrorFonts {
    val Thin = FontFamily.SansSerif
    val ThinWeight = FontWeight.Thin
    val Light = FontFamily.SansSerif
    val LightWeight = FontWeight.Light
}

private val MirrorDarkColorScheme = darkColorScheme(
    primary = MirrorColors.TextPrimary,
    onPrimary = MirrorColors.Background,
    background = MirrorColors.Background,
    onBackground = MirrorColors.TextPrimary,
    surface = MirrorColors.Background,
    onSurface = MirrorColors.TextPrimary,
    surfaceVariant = MirrorColors.Surface,
    onSurfaceVariant = MirrorColors.TextSecondary,
    error = MirrorColors.BorderWarning,
    onError = MirrorColors.TextPrimary,
    outline = MirrorColors.Border,
    outlineVariant = MirrorColors.Divider
)

@Composable
fun MirrorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MirrorDarkColorScheme,
        content = content
    )
}
