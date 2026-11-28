package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class LifePathExtendedColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val accent: Color,
    val accentContainer: Color,
)

private val LightExtendedColors = LifePathExtendedColors(
    success = SemanticSuccess,
    successContainer = SemanticSuccessContainerLight,
    warning = SemanticWarning,
    warningContainer = SemanticWarningContainerLight,
    accent = BrandAccent,
    accentContainer = BrandAccentContainerLight,
)

private val DarkExtendedColors = LifePathExtendedColors(
    success = SemanticSuccess,
    successContainer = SemanticSuccessContainerDark,
    warning = SemanticWarning,
    warningContainer = SemanticWarningContainerDark,
    accent = BrandAccent,
    accentContainer = BrandAccentContainerDark,
)

val LocalLifePathColors = staticCompositionLocalOf { LightExtendedColors }

private val LifePathDarkColorScheme = darkColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    primaryContainer = BrandPrimaryContainerDark,
    onPrimaryContainer = Color(0xFFE5E2FF),
    secondary = BrandSecondary,
    onSecondary = Color.White,
    secondaryContainer = BrandSecondaryContainerDark,
    onSecondaryContainer = Color(0xFFFFD9E1),
    tertiary = BrandAccent,
    onTertiary = Color.White,
    tertiaryContainer = BrandAccentContainerDark,
    onTertiaryContainer = Color(0xFFECE9FF),
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = Color(0xFF282848),
    error = SemanticError,
    onError = Color.White,
    errorContainer = SemanticErrorContainerDark,
    onErrorContainer = Color(0xFFFFDADD),
)

private val LifePathLightColorScheme = lightColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    primaryContainer = BrandPrimaryContainerLight,
    onPrimaryContainer = Color(0xFF231D70),
    secondary = BrandSecondary,
    onSecondary = Color.White,
    secondaryContainer = BrandSecondaryContainerLight,
    onSecondaryContainer = Color(0xFF6B1329),
    tertiary = BrandAccent,
    onTertiary = Color.White,
    tertiaryContainer = BrandAccentContainerLight,
    onTertiaryContainer = Color(0xFF2B2073),
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = Color(0xFFE5E7F5),
    error = SemanticError,
    onError = Color.White,
    errorContainer = SemanticErrorContainerLight,
    onErrorContainer = Color(0xFF6B1620),
)

val LifePathShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun LifePathTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) LifePathDarkColorScheme else LifePathLightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalLifePathColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = LifePathShapes,
            content = content
        )
    }
}

// Keep template alias for previews/tests if referenced
@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) = LifePathTheme(darkTheme = darkTheme, content = content)
