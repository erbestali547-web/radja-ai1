package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val RadjaDarkColorScheme = darkColorScheme(
    primary = VioletPrimary,
    onPrimary = Color.White,
    primaryContainer = VioletContainer,
    onPrimaryContainer = OnVioletContainer,
    secondary = IndigoSecondary,
    onSecondary = Color.White,
    secondaryContainer = IndigoContainer,
    onSecondaryContainer = LavenderAccent,
    tertiary = VioletPrimaryBright,
    onTertiary = Color(0xFF1B0633),
    background = NoirBackground,
    onBackground = TextPrimaryDark,
    surface = NoirSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = NoirSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerHigh = NoirSurfaceElevated,
    outline = NoirOutline,
    outlineVariant = NoirOutlineSubtle,
    error = ErrorCoral,
    onError = Color.White,
    errorContainer = ErrorContainerDark,
    onErrorContainer = Color(0xFFFFE4E6)
)

private val RadjaLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = IndigoSecondary,
    onSecondary = Color.White,
    tertiary = VioletPrimaryDeep,
    background = LightBackground,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = LightOutline,
    error = Color(0xFFE11D48),
    onError = Color.White
)

val RadjaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun RadjaAiTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    // Radja AI defaults to its signature Violet & Noir dark identity rather than dynamic system overrides
    val colorScheme = if (darkTheme) RadjaDarkColorScheme else RadjaLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = RadjaTypography,
        shapes = RadjaShapes,
        content = content
    )
}
