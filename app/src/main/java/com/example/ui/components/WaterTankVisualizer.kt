package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningAmber
import kotlin.math.sin

/**
 * 3.0 Pure-Black Frameless Liquid Column Visualizer:
 * - Zero harsh outer vessel box borders (whisper-light translucent capsule silhouette on #000000)
 * - Spring-animated fill fraction read strictly inside Canvas draw phase (zero layout recomposition)
 * - Dual-sine wave animation ONLY runs while water is moving (pumpOn || flowLpm > 0.1f)
 * - Pre-allocated reusable Path objects (reset per frame, zero GC allocations)
 * - 3-second full stability progress ring overlay during fullStabilitySec in 1..2
 */
@Composable
fun WaterTankVisualizer(
    levelPercent: Int,
    useFiveProbes: Boolean = false,
    pumpOn: Boolean = false,
    flowLpm: Float = 0f,
    liquidColor: Color = ElectricCyan,
    isProbeFault: Boolean = false,
    fullStabilitySec: Int = 0,
    simpleMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val clampedLevel = levelPercent.coerceIn(0, 100)

    val fillFractionState: State<Float> = animateFloatAsState(
        targetValue = clampedLevel / 100f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "tankFillFraction"
    )

    val stabilityProgressState: State<Float> = animateFloatAsState(
        targetValue = (fullStabilitySec.coerceIn(0, 3)) / 3f,
        animationSpec = tween(durationMillis = 350),
        label = "fullStabilityRing"
    )

    val animatedLiquidColor by animateColorAsState(
        targetValue = liquidColor,
        animationSpec = tween(durationMillis = 300),
        label = "tankLiquidColor"
    )

    val isFlowing = pumpOn || flowLpm > 0.1f
    val wavePhaseState: State<Float> = if (isFlowing) {
        rememberInfiniteTransition(label = "wave").animateFloat(
            initialValue = 0f,
            targetValue = (2f * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "wavePhase"
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }

    val tankPath = remember { Path() }
    val primaryWavePath = remember { Path() }
    val secondaryWavePath = remember { Path() }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 7f), 0f) }

    val checkpoints = remember(useFiveProbes) {
        if (useFiveProbes) listOf(10, 20, 40, 75, 100) else listOf(20, 40, 75, 100)
    }

    Box(
        modifier = modifier.size(width = 138.dp, height = 212.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val tankWidth = w * 0.80f
            val tankHeight = h * 0.92f
            val left = (w - tankWidth) / 2f
            val top = (h - tankHeight) / 2f
            val cornerPx = 28.dp.toPx()

            tankPath.reset()
            tankPath.addRoundRect(
                RoundRect(
                    rect = Rect(left, top, left + tankWidth, top + tankHeight),
                    cornerRadius = CornerRadius(cornerPx)
                )
            )

            // Whisper-soft borderless glass vessel silhouette on #000000
            drawPath(
                path = tankPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.055f),
                        Color.White.copy(alpha = 0.025f),
                        animatedLiquidColor.copy(alpha = 0.06f)
                    ),
                    startY = top,
                    endY = top + tankHeight
                )
            )

            val fillFraction = fillFractionState.value.coerceIn(0f, 1f)
            val wavePhase = wavePhaseState.value
            val fillY = top + tankHeight * (1f - fillFraction)

            clipPath(tankPath) {
                if (fillFraction > 0.005f) {
                    val amplitudePrimary = if (isFlowing) 3.8f else 0f
                    val amplitudeSecondary = if (isFlowing) 2.4f else 0f

                    if (isFlowing) {
                        secondaryWavePath.reset()
                        secondaryWavePath.moveTo(left, fillY)
                        var x = left
                        val endX = left + tankWidth
                        while (x <= endX) {
                            val relX = x - left
                            val waveY = fillY + sin(relX * 0.045f - wavePhase + 1.2f) * amplitudeSecondary
                            secondaryWavePath.lineTo(x, waveY)
                            x += 6f
                        }
                        secondaryWavePath.lineTo(endX, top + tankHeight)
                        secondaryWavePath.lineTo(left, top + tankHeight)
                        secondaryWavePath.close()
                        drawPath(
                            path = secondaryWavePath,
                            color = animatedLiquidColor.copy(alpha = 0.28f)
                        )
                    }

                    primaryWavePath.reset()
                    primaryWavePath.moveTo(left, fillY)
                    if (isFlowing) {
                        var x = left
                        val endX = left + tankWidth
                        while (x <= endX) {
                            val relX = x - left
                            val waveY = fillY + sin(relX * 0.06f + wavePhase) * amplitudePrimary
                            primaryWavePath.lineTo(x, waveY)
                            x += 5f
                        }
                    } else {
                        primaryWavePath.lineTo(left + tankWidth, fillY)
                    }
                    primaryWavePath.lineTo(left + tankWidth, top + tankHeight)
                    primaryWavePath.lineTo(left, top + tankHeight)
                    primaryWavePath.close()

                    drawPath(
                        path = primaryWavePath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                animatedLiquidColor.copy(alpha = 0.62f),
                                animatedLiquidColor.copy(alpha = 0.90f)
                            ),
                            startY = fillY,
                            endY = top + tankHeight
                        )
                    )

                    // Luminous liquid meniscus highlight
                    drawLine(
                        color = Color.White.copy(alpha = 0.50f),
                        start = Offset(left + 6.dp.toPx(), fillY),
                        end = Offset(left + tankWidth - 6.dp.toPx(), fillY),
                        strokeWidth = 1.25.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Subtle internal level guide lines (only in Pro mode for clean Simple look)
                if (!simpleMode) {
                    checkpoints.forEach { cp ->
                        val cpY = top + tankHeight * (1f - cp / 100f)
                        val isSubmerged = clampedLevel >= cp
                        val tickColor = when {
                            cp == 100 && isSubmerged -> SuccessGreen.copy(alpha = 0.8f)
                            cp <= 20 && !isSubmerged -> ErrorRed.copy(alpha = 0.5f)
                            isSubmerged -> Color.White.copy(alpha = 0.32f)
                            else -> Color.White.copy(alpha = 0.12f)
                        }
                        drawLine(
                            color = tickColor,
                            start = Offset(left + 8.dp.toPx(), cpY),
                            end = Offset(left + tankWidth - 8.dp.toPx(), cpY),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dashEffect
                        )
                    }
                }
            }

            // External probe alignment ticks (Pro mode only — keeps Simple tank ultra-clean)
            if (!simpleMode) {
                checkpoints.forEach { cp ->
                    val cpY = top + tankHeight * (1f - cp / 100f)
                    val active = clampedLevel >= cp
                    drawLine(
                        color = if (active) animatedLiquidColor else Color.White.copy(alpha = 0.18f),
                        start = Offset(left + tankWidth + 3.dp.toPx(), cpY),
                        end = Offset(left + tankWidth + 10.dp.toPx(), cpY),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // Soft glass specular shimmer
            drawRoundRect(
                color = Color.White.copy(alpha = 0.08f),
                topLeft = Offset(left + 9.dp.toPx(), top + 16.dp.toPx()),
                size = Size(3.dp.toPx(), tankHeight - 32.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx())
            )

            // Only show fault alert rim when an actual probe wiring fault exists
            if (isProbeFault) {
                drawPath(
                    path = tankPath,
                    color = ErrorRed.copy(alpha = 0.75f),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }

            // 3-Second Full Stability Check Progress Ring Overlay
            if (fullStabilitySec in 1..2) {
                val ringRadius = 44.dp.toPx()
                val ringTopLeft = Offset(center.x - ringRadius, center.y - ringRadius)
                val ringSize = Size(ringRadius * 2f, ringRadius * 2f)

                drawArc(
                    color = WarningAmber.copy(alpha = 0.22f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = ringTopLeft,
                    size = ringSize,
                    style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = WarningAmber,
                    startAngle = -90f,
                    sweepAngle = 360f * stabilityProgressState.value,
                    useCenter = false,
                    topLeft = ringTopLeft,
                    size = ringSize,
                    style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        // Exact Stepped Level Readout (Crisp Tabular JetBrains Mono)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (isProbeFault) "!" else "$clampedLevel%",
                style = MaterialTheme.typography.displaySmall,
                fontSize = if (simpleMode) 44.sp else 36.sp,
                color = if (isProbeFault) ErrorRed else TextPrimary
            )
            Text(
                text = if (simpleMode) {
                    when {
                        isProbeFault -> "CHECK SENSOR"
                        fullStabilitySec in 1..2 -> "CONFIRMING $fullStabilitySec/3s"
                        isFlowing -> "FILLING"
                        clampedLevel >= 100 -> "FULL"
                        else -> "READY"
                    }
                } else {
                    when {
                        isProbeFault -> "PROBE FAULT"
                        fullStabilitySec in 1..2 -> "STABLE $fullStabilitySec/3s"
                        isFlowing -> "FLOW ACTIVE"
                        else -> "BC547 STEP"
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                color = when {
                    isProbeFault -> ErrorRed
                    fullStabilitySec in 1..2 -> WarningAmber
                    isFlowing -> ElectricCyan
                    clampedLevel >= 100 && simpleMode -> SuccessGreen
                    else -> TextMuted
                }
            )
        }
    }
}
