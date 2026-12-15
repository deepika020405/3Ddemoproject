package com.example.a3ddemoproject.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = AuraCyan,
    onPrimary = Color(0xFF031226),
    primaryContainer = Color(0xFF15295E),
    onPrimaryContainer = Color(0xFFDDF4FF),
    secondary = AuraMagenta,
    onSecondary = Color(0xFF2A0538),
    secondaryContainer = AuraDarkSurfaceHigh,
    onSecondaryContainer = AuraDarkText,
    tertiary = AuraViolet,
    background = AuraDarkBg,
    onBackground = AuraDarkText,
    surface = AuraDarkSurface,
    onSurface = AuraDarkText,
    surfaceVariant = AuraDarkSurfaceHigh,
    onSurfaceVariant = AuraDarkMuted,
    surfaceContainerLow = AuraDarkSurface,
    surfaceContainerHigh = AuraDarkSurfaceHigh,
    outline = AuraDarkBorder,
)

private val LightColorScheme = lightColorScheme(
    primary = AuraBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0ECFF),
    onPrimaryContainer = Color(0xFF0B2259),
    secondary = AuraMagenta,
    onSecondary = Color.White,
    secondaryContainer = AuraLightSurfaceHigh,
    onSecondaryContainer = AuraLightText,
    tertiary = Color(0xFF0099CC),
    background = AuraLightBg,
    onBackground = AuraLightText,
    surface = AuraLightSurface,
    onSurface = AuraLightText,
    surfaceVariant = AuraLightSurfaceHigh,
    onSurfaceVariant = AuraLightMuted,
    surfaceContainerLow = AuraLightSurface,
    surfaceContainerHigh = AuraLightSurfaceHigh,
    outline = AuraLightBorder,
)

@Composable
fun _3DdemoprojectTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}
