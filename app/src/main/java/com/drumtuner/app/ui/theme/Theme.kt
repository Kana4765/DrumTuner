package com.drumtuner.app.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.drumtuner.app.session.AppTheme
import com.drumtuner.app.session.Severity

/** All colours a screen needs, for one theme. */
data class StagePalette(
    val isLight: Boolean,
    val background: Color,
    val surface: Color,
    /** Recessed well: meter tracks, drumhead, inactive rows. */
    val well: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val inTune: Color,
    val near: Color,
    val far: Color,
    val baseline: Color,
    val inactive: Color,
) {
    fun severity(s: Severity): Color = when (s) {
        Severity.OK -> inTune
        Severity.WARN -> near
        Severity.BAD -> far
        Severity.NEUTRAL -> baseline
    }

    /** Accent tinted into the surface, for highlighted rows. */
    val accentContainer: Color get() = lerp(surface, accent, 0.18f)
}

/** Default dark theme: graphite surfaces, warm brass-amber accent, matte status colours. */
val StageGraphite = StagePalette(
    isLight = false,
    background = Color(0xFF16181C),
    surface = Color(0xFF1F2228),
    well = Color(0xFF111317),
    border = Color(0xFF2E333D),
    textPrimary = Color(0xFFECEEF2),
    textSecondary = Color(0xFF9CA3AF),
    accent = Color(0xFFD99B26),
    onAccent = Color(0xFF141518),
    inTune = Color(0xFF3D9970),
    near = Color(0xFFD4943A),
    far = Color(0xFFC85A48),
    baseline = Color(0xFF4E89AE),
    inactive = Color(0xFF4B5563),
)

/** Outdoor / bright-stage theme: paper surfaces, burnt crimson-rust accent. */
val DaylightPaper = StagePalette(
    isLight = true,
    background = Color(0xFFF6F4EF),
    surface = Color(0xFFFFFFFF),
    well = Color(0xFFEAE6DD),
    border = Color(0xFFD1CCC0),
    textPrimary = Color(0xFF1B1D21),
    textSecondary = Color(0xFF4B5563),
    accent = Color(0xFFB8442F),
    onAccent = Color(0xFFFAF8F5),
    inTune = Color(0xFF2E7D5B),
    near = Color(0xFFB87314),
    far = Color(0xFFB8442F),
    baseline = Color(0xFF2B6CB0),
    inactive = Color(0xFF9CA3AF),
)

fun paletteFor(theme: AppTheme): StagePalette = when (theme) {
    AppTheme.STAGE_GRAPHITE -> StageGraphite
    AppTheme.DAYLIGHT_PAPER -> DaylightPaper
}

val LocalStagePalette = staticCompositionLocalOf { StageGraphite }

@Composable
fun DrumTunerTheme(theme: AppTheme, content: @Composable () -> Unit) {
    val p = paletteFor(theme)
    val scheme = if (p.isLight) {
        lightColorScheme(
            primary = p.accent, onPrimary = p.onAccent,
            primaryContainer = p.accentContainer, onPrimaryContainer = p.textPrimary,
            secondary = p.baseline, onSecondary = p.onAccent,
            background = p.background, onBackground = p.textPrimary,
            surface = p.surface, onSurface = p.textPrimary,
            surfaceVariant = p.well, onSurfaceVariant = p.textSecondary,
            outline = p.border, outlineVariant = p.border,
            error = p.far, onError = p.onAccent,
        )
    } else {
        darkColorScheme(
            primary = p.accent, onPrimary = p.onAccent,
            primaryContainer = p.accentContainer, onPrimaryContainer = p.textPrimary,
            secondary = p.baseline, onSecondary = p.onAccent,
            background = p.background, onBackground = p.textPrimary,
            surface = p.surface, onSurface = p.textPrimary,
            surfaceVariant = p.well, onSurfaceVariant = p.textSecondary,
            outline = p.border, outlineVariant = p.border,
            error = p.far, onError = p.onAccent,
        )
    }

    // Match the Android status and navigation bars to the active theme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = p.background.toArgb()
            window.navigationBarColor = p.surface.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = p.isLight
            controller.isAppearanceLightNavigationBars = p.isLight
        }
    }

    CompositionLocalProvider(LocalStagePalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
    }
}
