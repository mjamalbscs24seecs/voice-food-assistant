package com.hci.voicefood.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

// High-contrast palette (text on these backgrounds meets WCAG AA contrast).
private val Colors = lightColorScheme(
    primary = Color(0xFFB3261E),       // deep red: mic, add buttons
    onPrimary = Color.White,
    secondary = Color(0xFF00658E),     // blue: processing state
    onSecondary = Color.White,
    tertiary = Color(0xFF2E6B30),      // green: confirm
    onTertiary = Color.White,
    background = Color(0xFFFFFBFF),
    surface = Color(0xFFFFFBFF),
    surfaceVariant = Color(0xFFF5DDDA),
    onSurface = Color(0xFF1D1B1B),
    onSurfaceVariant = Color(0xFF3F3A39),
)

/** largeText scales all sp text by 1.3x on top of the system font size. */
@Composable
fun VoiceFoodTheme(largeText: Boolean, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val scaled = if (largeText) Density(density.density, density.fontScale * 1.3f) else density
    CompositionLocalProvider(LocalDensity provides scaled) {
        MaterialTheme(colorScheme = Colors, content = content)
    }
}
