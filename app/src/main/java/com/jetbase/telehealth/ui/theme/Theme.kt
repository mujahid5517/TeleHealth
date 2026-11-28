package com.jetbase.telehealth.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = Teal300,
    onPrimary = Teal900,
    primaryContainer = Teal900,
    onPrimaryContainer = Teal100,
    secondary = Blue100,
    onSecondary = Blue700,
    secondaryContainer = Color(0xFF193258),
    onSecondaryContainer = Blue100,
    tertiary = Amber,
    background = NeutralDark,
    surface = Color(0xFF172424),
    surfaceVariant = Color(0xFF233232),
    onSurface = Color(0xFFE8F0EF),
    onSurfaceVariant = Neutral70,
    error = Coral,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = Teal700,
    onPrimary = Color.White,
    primaryContainer = Teal100,
    onPrimaryContainer = Teal900,
    secondary = Blue700,
    onSecondary = Color.White,
    secondaryContainer = Blue100,
    onSecondaryContainer = Blue700,
    tertiary = Amber,
    background = Neutral95,
    surface = Color.White,
    surfaceVariant = Neutral90,
    onSurface = Neutral10,
    onSurfaceVariant = Neutral40,
    error = Coral,
    onError = Color.White
)

@Composable
fun TeleHealthTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        content = content
    )
}
