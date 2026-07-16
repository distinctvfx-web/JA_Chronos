package com.routineplanner.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnBackground,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutline,
    // Popup/menu/dialog backgrounds — neutral greys (not blue-tinted).
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEDEFF3),
    surfaceContainer = Color(0xFFE4E7ED),
    surfaceContainerHigh = Color(0xFFDCE0E7),
    surfaceContainerHighest = Color(0xFFD3D8E0)
)

private val DarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnBackground,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutline,
    // Popup/menu/dialog backgrounds — darker neutral greys (not blue-tinted).
    surfaceContainerLowest = Color(0xFF101216),
    surfaceContainerLow = Color(0xFF1B1E23),
    surfaceContainer = Color(0xFF212429),
    surfaceContainerHigh = Color(0xFF272B31),
    surfaceContainerHighest = Color(0xFF31353C)
)

/** Theme modes the user can pick in Settings. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Composable
fun RoutinePlannerTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (dark) DarkColors else LightColors

    // ── NOTE: no SideEffect writing window.statusBarColor here. ──
    //
    // This used to set window.statusBarColor / navigationBarColor on EVERY
    // recomposition. That directly contradicted enableEdgeToEdge() in
    // MainActivity, which sets those to transparent and manages the bar scrims
    // itself — so the two fought over the same window attributes many times a
    // second while typing or scrolling.
    //
    // Every write to statusBarColor is a window-attribute change, which forces
    // WindowManager to re-lay-out the window. On an edge-to-edge window, the
    // undrawn region composites BLACK during that relayout — the flashes.
    //
    // It also meant every window fix applied in MainActivity was silently undone
    // on the next frame, which is why they appeared to do nothing.
    //
    // Bar appearance (light/dark icons) is now driven ONCE from MainActivity via
    // enableEdgeToEdge's SystemBarStyle, which is the supported path.

    MaterialTheme(
        colorScheme = colors,
        typography = AppTypography
    ) {
        // Opaque root surface. Without this the app had NO background of its own:
        // during IME show/hide and the relayout that follows a scroll, the system
        // briefly showed its own backdrop — the black flashes.
        androidx.compose.material3.Surface(
            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
            color = colors.background,
            content = content
        )
    }
}
