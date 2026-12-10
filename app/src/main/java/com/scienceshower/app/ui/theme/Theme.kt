package com.scienceshower.app.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
    primary = Pink,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    secondary = DeepPink,
    background = BeigeWhite,
    onBackground = Ink,
    surface = WarmWhite,
    onSurface = Ink,
    surfaceVariant = SoftBeige,
    onSurfaceVariant = MutedInk
)

@Composable
fun ScienceShowerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = Typography(),
        content = content
    )
}
