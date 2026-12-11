package com.scienceshower.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
    primary = Pink,
    onPrimary = Color.White,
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
    MaterialTheme(colorScheme = LightColors, typography = Typography(), content = content)
}
