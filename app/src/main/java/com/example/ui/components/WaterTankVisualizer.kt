package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

@Composable
fun WaterTankVisualizer(
    levelPercent: Int,
    useFiveProbes: Boolean = false,
    liquidColor: Color = ElectricCyan,
    isProbeFault: Boolean = false,
    fullStabilitySec: Int = 0,
    modifier: Modifier = Modifier
) {
    val clampedLevel = levelPercent.coerceIn(0, 100)
    val animatedPct by animateFloatAsState(
        targetValue = clampedLevel.toFloat(),
        animationSpec = tween(600, easing = FastOutSlowInEasing),
        label = "stepped_tank_pct"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "wave")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * Math.PI.toFloat(),
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "wave_phase"
    )

    val checkpoints = if (useFiveProbes) listOf(10, 20, 40, 75, 100) else listOf(20, 40, 75, 100)
    val activeBorderColor = if (isProbeFault) ErrorRed else Color.White.copy(alpha = 0.2f)

    Box(modifier = modifier.size(136.dp, 198.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val tankWidth = w * 0.78f
            val tankHeight = h * 0.90f
            val left = (w - tankWidth) / 2f
            val top = (h - tankHeight) / 2f

            val tankRect = Rect(left, top, left + tankWidth, top + tankHeight)
            val tankPath = Path().apply {
                addRoundRect(RoundRect(tankRect, CornerRadius(14.dp.toPx())))
            }

            // Tank vessel glass backdrop
            drawPath(
                path = tankPath,
                brush = Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.09f)),
                    startY = top,
                    endY = top + tankHeight
                )
            )

            // Stepped liquid fill
            clipPath(tankPath) {
                val fillY = top + tankHeight * (1f - animatedPct / 100f)

                if (animatedPct > 0f) {
                    val wavePath = Path().apply {
                        moveTo(left, fillY)
                        for (x in left.toInt()..(left + tankWidth).toInt() step 4) {
                            val relX = x - left
                            val waveY = fillY + sin(relX * 0.06f + wavePhase) * 2.8f
                            lineTo(x.toFloat(), waveY)
                        }
                        lineTo(left + tankWidth, top + tankHeight)
                        lineTo(left, top + tankHeight)
                        close()
                    }
                    drawPath(
                        path = wavePath,
                        brush = Brush.verticalGradient(
                            colors = listOf(liquidColor.copy(alpha = 0.62f), liquidColor.copy(alpha = 0.85f)),
                            startY = fillY,
                            endY = top + tankHeight
                        )
                    )
                }

                // Discrete BC547 probe checkpoint guide lines inside tank
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                checkpoints.forEach { cp ->
                    val cpY = top + tankHeight * (1f - cp / 100f)
                    val isSubmerged = clampedLevel >= cp
                    val tickColor = when {
                        cp == 100 && isSubmerged -> SuccessGreen.copy(alpha = 0.85f)
                        cp <= 20 && !isSubmerged -> ErrorRed.copy(alpha = 0.55f)
                        isSubmerged -> Color.White.copy(alpha = 0.55f)
                        else -> Color.White.copy(alpha = 0.22f)
                    }
                    drawLine(
                        color = tickColor,
                        start = Offset(left + 4.dp.toPx(), cpY),
                        end = Offset(left + tankWidth - 4.dp.toPx(), cpY),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = dash
                    )
                }
            }

            // External probe tick notches along right wall
            checkpoints.forEach { cp ->
                val cpY = top + tankHeight * (1f - cp / 100f)
                val active = clampedLevel >= cp
                drawLine(
                    color = if (active) liquidColor else Color.White.copy(alpha = 0.3f),
                    start = Offset(left + tankWidth + 2.dp.toPx(), cpY),
                    end = Offset(left + tankWidth + 8.dp.toPx(), cpY),
                    strokeWidth = 2.dp.toPx()
                )
            }

            // Specular highlight bar
            drawRoundRect(
                color = Color.White.copy(alpha = 0.12f),
                topLeft = Offset(left + 7.dp.toPx(), top + 10.dp.toPx()),
                size = Size(3.dp.toPx(), tankHeight - 20.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx())
            )

            // Tank vessel outline
            drawPath(
                path = tankPath,
                color = activeBorderColor,
                style = Stroke(width = 2.dp.toPx())
            )
        }

        // Exact stepped BC547 level readout
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (isProbeFault) "ERR" else "$clampedLevel%",
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (isProbeFault) ErrorRed else TextPrimary
            )
            Text(
                text = when {
                    isProbeFault -> "PROBE FAULT"
                    fullStabilitySec in 1..2 -> "STABLE $fullStabilitySec/3s"
                    else -> "BC547 STEP"
                },
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = when {
                    isProbeFault -> ErrorRed
                    fullStabilitySec in 1..2 -> WarningAmber
                    else -> TextMuted
                },
                letterSpacing = 0.8.sp
            )
        }
    }
}
