package com.example.hamagicmirror.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.example.hamagicmirror.model.WidgetTheme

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

    // Colored mode semantic accents (used when LocalMonochromeMode.current == false)
    val ColorSun = Color(0xFFFFD54F)
    val ColorPartlyCloudy = Color(0xFFFFE082)
    val ColorRain = Color(0xFF4FC3F7)
    val ColorLightning = Color(0xFFFFB74D)
    val ColorSnow = Color(0xFFB3E5FC)
    val ColorNight = Color(0xFF90CAF9)
    val ColorCloud = Color(0xFFB0BEC5)
    val ColorLightOn = Color(0xFFFFD54F)
    val ColorAction = Color(0xFF4FC3F7)
    val ColorClimateHeat = Color(0xFFFF8A65)
    val ColorClimateCool = Color(0xFF4FC3F7)
    val ColorClimateOk = Color(0xFF81C784)
    val ColorCalendar = Color(0xFF81D4FA)
    val ColorTodo = Color(0xFF81C784)
    val ColorTimerActive = Color(0xFF4FC3F7)
    val ColorTimerPaused = Color(0xFFFFD54F)
    val ColorTimerUrgent = Color(0xFFFF7043)
    val ColorCamera = Color(0xFFA5D6A7)
    val ColorGraphLine = Color(0xFF4FC3F7)

    // Material 3 Expressive dark tonal surface tokens (mirror-friendly low glow)
    val ExpressiveSurface = Color(0xFF141414)
    val ExpressiveSurfaceElevated = Color(0xFF1F1F1F)
    val ExpressiveSurfaceBadge = Color(0xFF262626)
    val ExpressiveOutline = Color(0xFF2F2F2F)
    val ExpressiveMonoActiveSurface = Color(0xFF2D2D2D)
    val ExpressiveLightOnSurface = Color(0xFF2A2411)
    val ExpressiveLightOnBorder = Color(0xFF6B581E)
    val ExpressiveAccentBg = Color(0xFF132630)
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

/**
 * Indicates whether widgets should render in monochrome (black & white, current default)
 * or allow colored variants in the future.
 */
val LocalMonochromeMode = staticCompositionLocalOf { true }

/**
 * Provides the active widget visual theme (CLASSIC or MATERIAL_EXPRESSIVE).
 * Individual widgets may override this via `options["theme"]`.
 */
val LocalWidgetTheme = staticCompositionLocalOf { WidgetTheme.CLASSIC }

@Composable
fun MirrorTheme(
    monochromeMode: Boolean = true,
    widgetTheme: WidgetTheme = WidgetTheme.CLASSIC,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalMonochromeMode provides monochromeMode,
        LocalWidgetTheme provides widgetTheme
    ) {
        MaterialTheme(
            colorScheme = MirrorDarkColorScheme,
            content = content
        )
    }
}
