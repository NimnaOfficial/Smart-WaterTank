package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val AquaOledColorScheme = darkColorScheme(
    primary = AccentBlue,
    onPrimary = Color.White,
    secondary = ElectricCyan,
    onSecondary = OledCanvas,
    tertiary = SuccessGreen,
    onTertiary = OledCanvas,
    background = OledCanvas,
    onBackground = TextPrimary,
    surface = OledSurfaceL1,
    onSurface = TextPrimary,
    surfaceVariant = OledTileActive,
    onSurfaceVariant = TextSecondary,
    outline = OledHairline,
    outlineVariant = OledHairlineStrong,
    error = ErrorRed,
    onError = Color.White
)

private val AquaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun AquaIntelTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AquaOledColorScheme,
        typography = AquaTypography,
        shapes = AquaShapes,
        content = content
    )
}
