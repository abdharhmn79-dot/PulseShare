package com.pulseshare.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = PulseCyan,
    onPrimary = Color(0xFF04141D),
    secondary = PulseViolet,
    onSecondary = Color.White,
    tertiary = PulseEmerald,
    background = DarkBg,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkMuted,
    outline = DarkOutline,
    error = PulseError
)

private val LightColors = lightColorScheme(
    primary = PulseCyanDark,
    onPrimary = Color.White,
    secondary = PulseViolet,
    onSecondary = Color.White,
    tertiary = PulseEmerald,
    background = LightBg,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightMuted,
    outline = LightOutline,
    error = PulseError
)

@Composable
fun PulseShareTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = PulseTypography,
        content = content
    )
}
