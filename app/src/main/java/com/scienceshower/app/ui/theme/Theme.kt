package com.scienceshower.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Pink,
    onPrimary = Color.White,
    secondary = DeepPink,
    background = BeigeWhite,
    onBackground = Ink,
    surface = WarmWhite,
    onSurface = Ink,
    surfaceVariant = SoftBeige,
    onSurfaceVariant = MutedInk,
    surfaceContainer = SoftBeige,
    surfaceContainerHighest = SoftBeige
)

private val DarkColors = darkColorScheme(
    primary = Pink,
    onPrimary = Color.White,
    secondary = DeepPink,
    background = Color(0xFF1A1618),
    onBackground = Color(0xFFF0E8E4),
    surface = Color(0xFF1A1618),
    onSurface = Color(0xFFF0E8E4),
    surfaceVariant = Color(0xFF3A3236),
    onSurfaceVariant = Color(0xFFCFC2C6),
    surfaceContainer = Color(0xFF241F21),
    surfaceContainerHighest = Color(0xFF2E2729)
)

@Composable
fun ScienceShowerTheme(darkTheme: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography(),
        content = content
    )
}
