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
import com.example.ui.theme.OledHairlineStrong
import com.example.ui.theme.OledTileActive
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningAmber
import kotlin.math.sin

/**
 * OLED Precision Telemetry BC547 Stepped Water Tank Visualizer:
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
    modifier: Modifier = Modifier
) {
    val clampedLevel = levelPercent.coerceIn(0, 100)

    // Draw-phase read: keep as State<Float> so only Canvas redraws on animation frames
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

    // Gate wave animation strictly on active flow to save GPU/battery and communicate motion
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

    // Pre-allocated Path objects to eliminate per-frame allocations
    val tankPath = remember { Path() }
    val primaryWavePath = remember { Path() }
    val secondaryWavePath = remember { Path() }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

    val checkpoints = remember(useFiveProbes) {
        if (useFiveProbes) listOf(10, 20, 40, 75, 100) else listOf(20, 40, 75, 100)
    }
    val borderColor = if (isProbeFault) ErrorRed else OledHairlineStrong

    Box(
        modifier = modifier.size(width = 138.dp, height = 212.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val tankWidth = w * 0.78f
            val tankHeight = h * 0.90f
            val left = (w - tankWidth) / 2f
            val top = (h - tankHeight) / 2f
            val cornerPx = 16.dp.toPx()

            tankPath.reset()
            tankPath.addRoundRect(
                RoundRect(
                    rect = Rect(left, top, left + tankWidth, top + tankHeight),
                    cornerRadius = CornerRadius(cornerPx)
                )
            )

            // Recessed OLED tank vessel backdrop
            drawPath(
                path = tankPath,
                color = OledTileActive.copy(alpha = 0.7f)
            )

            val fillFraction = fillFractionState.value.coerceIn(0f, 1f)
            val wavePhase = wavePhaseState.value
            val fillY = top + tankHeight * (1f - fillFraction)

            clipPath(tankPath) {
                if (fillFraction > 0.005f) {
                    val amplitudePrimary = if (isFlowing) 3.5f else 0f
                    val amplitudeSecondary = if (isFlowing) 2.2f else 0f

                    // Secondary back wave (only drawn when flowing for depth)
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

                    // Primary liquid fill (calm horizontal plane when idle, smooth sine when flowing)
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
                                animatedLiquidColor.copy(alpha = 0.58f),
                                animatedLiquidColor.copy(alpha = 0.88f)
                            ),
                            startY = fillY,
                            endY = top + tankHeight
                        )
                    )

                    // Subtle liquid meniscus highlight
                    drawLine(
                        color = Color.White.copy(alpha = 0.35f),
                        start = Offset(left + 4.dp.toPx(), fillY),
                        end = Offset(left + tankWidth - 4.dp.toPx(), fillY),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                // Stepped BC547 checkpoint guide lines inside vessel
                checkpoints.forEach { cp ->
                    val cpY = top + tankHeight * (1f - cp / 100f)
                    val isSubmerged = clampedLevel >= cp
                    val tickColor = when {
                        cp == 100 && isSubmerged -> SuccessGreen.copy(alpha = 0.9f)
                        cp <= 20 && !isSubmerged -> ErrorRed.copy(alpha = 0.6f)
                        isSubmerged -> Color.White.copy(alpha = 0.45f)
                        else -> Color.White.copy(alpha = 0.18f)
                    }
                    drawLine(
                        color = tickColor,
                        start = Offset(left + 5.dp.toPx(), cpY),
                        end = Offset(left + tankWidth - 5.dp.toPx(), cpY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashEffect
                    )
                }
            }

            // External probe alignment ticks pointing toward ProbeStatusRail on right wall
            checkpoints.forEach { cp ->
                val cpY = top + tankHeight * (1f - cp / 100f)
                val active = clampedLevel >= cp
                drawLine(
                    color = if (active) animatedLiquidColor else Color.White.copy(alpha = 0.25f),
                    start = Offset(left + tankWidth + 2.dp.toPx(), cpY),
                    end = Offset(left + tankWidth + 11.dp.toPx(), cpY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Glass vertical reflection
            drawRoundRect(
                color = Color.White.copy(alpha = 0.09f),
                topLeft = Offset(left + 7.dp.toPx(), top + 10.dp.toPx()),
                size = Size(3.dp.toPx(), tankHeight - 20.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx())
            )

            // Vessel outline
            drawPath(
                path = tankPath,
                color = borderColor,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // 3-Second Full Stability Check Progress Ring Overlay
            if (fullStabilitySec in 1..2) {
                val ringRadius = 42.dp.toPx()
                val ringTopLeft = Offset(center.x - ringRadius, center.y - ringRadius)
                val ringSize = Size(ringRadius * 2f, ringRadius * 2f)

                drawArc(
                    color = WarningAmber.copy(alpha = 0.2f),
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

        // Exact Stepped BC547 Level Readout (Tabular JetBrains Mono)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (isProbeFault) "ERR" else "$clampedLevel%",
                style = MaterialTheme.typography.displaySmall,
                color = if (isProbeFault) ErrorRed else TextPrimary
            )
            Text(
                text = when {
                    isProbeFault -> "PROBE FAULT"
                    fullStabilitySec in 1..2 -> "STABLE $fullStabilitySec/3s"
                    isFlowing -> "FLOW ACTIVE"
                    else -> "BC547 STEP"
                },
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = when {
                    isProbeFault -> ErrorRed
                    fullStabilitySec in 1..2 -> WarningAmber
                    isFlowing -> ElectricCyan
                    else -> TextMuted
                }
            )
        }
    }
}
