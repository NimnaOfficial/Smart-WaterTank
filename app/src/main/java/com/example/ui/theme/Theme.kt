package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val AquaObsidianColorScheme = darkColorScheme(
    primary = LuminousCyan,
    onPrimary = OledCanvas,
    primaryContainer = DeepSeaBlue,
    onPrimaryContainer = TextPrimary,
    secondary = ProPurple,
    onSecondary = Color.White,
    secondaryContainer = ProPurpleDark,
    onSecondaryContainer = TextPrimary,
    tertiary = SuccessGreen,
    onTertiary = OledCanvas,
    background = OledCanvas,
    onBackground = TextPrimary,
    surface = ObsidianGlass,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianGlassStrong,
    onSurfaceVariant = TextSecondary,
    outline = GlassBorder,
    outlineVariant = GlassBorder,
    error = BloodRed,
    onError = Color.White,
    errorContainer = BloodRedDark,
    onErrorContainer = TextPrimary
)

private val AquaShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(999.dp)
)

@Composable
fun AquaIntelTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AquaObsidianColorScheme,
        typography = AquaTypography,
        shapes = AquaShapes,
        content = content
    )
}
