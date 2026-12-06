package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 3.0 Pure-Black Borderless Section Container:
 * - Zero box boundaries, zero hairline strokes, zero elevated card frames.
 * - Sections float directly on #000000 separated by generous whitespace and
 *   optional draw-phase radial ambient aquatic glow (zero layout recomposition).
 */
@Composable
fun GlassmorphicCard(
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Transparent,
    borderColor: Color = Color.Transparent,
    cornerRadius: Dp = 0.dp,
    contentPadding: PaddingValues = PaddingValues(vertical = 2.dp),
    ambientGlowColor: Color = Color.Transparent,
    ambientGlowAlpha: Float = 0.12f,
    content: @Composable () -> Unit
) {
    val effectiveGlow = when {
        ambientGlowColor != Color.Transparent -> ambientGlowColor
        borderColor != Color.Transparent && borderColor.alpha > 0.25f -> borderColor
        else -> Color.Transparent
    }

    Box(
        modifier = modifier
            .drawBehind {
                if (effectiveGlow != Color.Transparent) {
                    val radius = maxOf(size.width, size.height) * 0.72f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                effectiveGlow.copy(alpha = ambientGlowAlpha),
                                effectiveGlow.copy(alpha = ambientGlowAlpha * 0.35f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.35f),
                            radius = radius.coerceAtLeast(1f)
                        ),
                        radius = radius,
                        center = Offset(size.width * 0.5f, size.height * 0.35f)
                    )
                }
            }
            .padding(contentPadding)
    ) {
        content()
    }
}

/**
 * Zero-recomposition tactile press scale using graphicsLayer (draw/render phase only).
 */
@Composable
fun Modifier.tactilePressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "tactilePressScale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
