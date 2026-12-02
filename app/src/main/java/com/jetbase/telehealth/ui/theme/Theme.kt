package com.jetbase.telehealth.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class TeleHealthExtendedColors(
    val primaryDark: Color,
    val primarySoft: Color,
    val secondarySoft: Color,
    val surfaceSecondary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textDisabled: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val error: Color,
    val errorContainer: Color,
    val isDark: Boolean
)

private val LightExtendedColors = TeleHealthExtendedColors(
    primaryDark = TealPrimaryDark,
    primarySoft = TealPrimaryLight,
    secondarySoft = BlueSecondaryLight,
    surfaceSecondary = SurfaceSecondaryLight,
    textPrimary = TextPrimaryLight,
    textSecondary = TextSecondaryLight,
    textDisabled = TextDisabledLight,
    success = Success,
    successContainer = SuccessContainerLight,
    warning = Warning,
    warningContainer = WarningContainerLight,
    error = ErrorRed,
    errorContainer = ErrorContainerLight,
    isDark = false
)

private val DarkExtendedColors = TeleHealthExtendedColors(
    primaryDark = TealPrimaryDark,
    primarySoft = TealDarkContainer,
    secondarySoft = BlueDarkContainer,
    surfaceSecondary = SurfaceSecondaryDark,
    textPrimary = TextPrimaryDark,
    textSecondary = TextSecondaryDark,
    textDisabled = TextDisabledDark,
    success = Color(0xFF2DD48F),
    successContainer = SuccessContainerDark,
    warning = Color(0xFFFBBF49),
    warningContainer = WarningContainerDark,
    error = Color(0xFFF46B70),
    errorContainer = ErrorContainerDark,
    isDark = true
)

val LocalTeleHealthColors = staticCompositionLocalOf { LightExtendedColors }

private val LightColorScheme = lightColorScheme(
    primary = TealPrimary,
    onPrimary = Color.White,
    primaryContainer = TealPrimaryLight,
    onPrimaryContainer = TealPrimaryDark,
    secondary = BlueSecondary,
    onSecondary = Color.White,
    secondaryContainer = BlueSecondaryLight,
    onSecondaryContainer = BlueSecondaryDark,
    tertiary = Warning,
    onTertiary = Color.White,
    tertiaryContainer = WarningContainerLight,
    onTertiaryContainer = Color(0xFF7A4B00),
    background = BackgroundLight,
    onBackground = TextPrimaryLight,
    surface = SurfaceLight,
    onSurface = TextPrimaryLight,
    surfaceVariant = SurfaceSecondaryLight,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = SurfaceLight,
    surfaceContainerLow = BackgroundLight,
    surfaceContainer = SurfaceSecondaryLight,
    surfaceContainerHigh = Color(0xFFE6ECF4),
    surfaceContainerHighest = Color(0xFFDCE4EE),
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    error = ErrorRed,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = Color(0xFF8C1D22)
)

private val DarkColorScheme = darkColorScheme(
    primary = TealPrimaryMuted,
    onPrimary = Color(0xFF03282D),
    primaryContainer = TealDarkContainer,
    onPrimaryContainer = TealPrimaryLight,
    secondary = Color(0xFF7BB3F0),
    onSecondary = Color(0xFF0A2544),
    secondaryContainer = BlueDarkContainer,
    onSecondaryContainer = BlueSecondaryLight,
    tertiary = Color(0xFFFBBF49),
    onTertiary = Color(0xFF332000),
    tertiaryContainer = WarningContainerDark,
    onTertiaryContainer = WarningContainerLight,
    background = BackgroundDark,
    onBackground = TextPrimaryDark,
    surface = SurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = SurfaceSecondaryDark,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = Color(0xFF091015),
    surfaceContainerLow = SurfaceDark,
    surfaceContainer = SurfaceSecondaryDark,
    surfaceContainerHigh = Color(0xFF22323E),
    surfaceContainerHighest = Color(0xFF2B3D4B),
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    error = Color(0xFFF46B70),
    onError = Color(0xFF420A0D),
    errorContainer = ErrorContainerDark,
    onErrorContainer = ErrorContainerLight
)

val TeleHealthShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

object TeleHealthThemeTokens {
    val colors: TeleHealthExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalTeleHealthColors.current
}

@Composable
fun TeleHealthTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalTeleHealthColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = TeleHealthShapes,
            content = content
        )
    }
}
