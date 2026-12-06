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
    surface = OledCanvas,
    onSurface = TextPrimary,
    surfaceVariant = OledPillFill,
    onSurfaceVariant = TextSecondary,
    outline = Color.Transparent,
    outlineVariant = Color.Transparent,
    error = ErrorRed,
    onError = Color.White
)

private val AquaShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(999.dp)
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
