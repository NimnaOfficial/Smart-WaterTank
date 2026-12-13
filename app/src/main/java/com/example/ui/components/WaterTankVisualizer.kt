package com.example.ui.components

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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.TankCalibration
import com.example.ui.theme.BloodRed
import com.example.ui.theme.BloodRedDark
import com.example.ui.theme.DeepSeaBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import kotlin.math.PI
import kotlin.math.sin

/**
 * Continuous 0.0–100.0% AJ-SR04T ultrasonic water tank gauge with 60fps dual-wave physics,
 * spring interpolation (zero ripple jitter), blind-spot danger zone marker, and auto-fill ticks.
 */
@Composable
fun WaterTankVisualizer(
    levelPercent: Float,
    volumeLiters: Float,
    calibration: TankCalibration,
    isFilling: Boolean,
    isFault: Boolean,
    isOffline: Boolean,
    etaLabel: String? = null,
    height: Dp = 228.dp,
    modifier: Modifier = Modifier
) {
    val animatedLevel by animateFloatAsState(
        targetValue = levelPercent.coerceIn(0f, 100f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "continuousWaterLevel"
    )

    val infinite = rememberInfiniteTransition(label = "waterWaves")
    val phasePrimary by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isFilling) 2100 else 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhasePrimary"
    )
    val phaseSecondary by infinite.animateFloat(
        initialValue = (2.0 * PI).toFloat(),
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isFilling) 3100 else 5000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhaseSecondary"
    )

    val topLiquidColor = when {
        isFault -> BloodRed
        animatedLevel >= 98f -> WarningAmber
        else -> LuminousCyan
    }
    val bottomLiquidColor = when {
        isFault -> BloodRedDark
        else -> DeepSeaBlue
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .alpha(if (isOffline) 0.55f else 1f),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val corner = 24.dp.toPx()

            // Tank vessel background
            drawRoundRect(
                color = ObsidianGlassStrong,
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(corner, corner)
            )

            val clipShape = Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        left = 0f,
                        top = 0f,
                        right = w,
                        bottom = h,
                        cornerRadius = CornerRadius(corner, corner)
                    )
                )
            }

            clipPath(clipShape) {
                // Top ultrasonic blind-spot safety zone (~14% top band visual cue)
                val blindZoneHeight = (calibration.blindSpotCm / calibration.tankHeightCm).coerceIn(0.08f, 0.25f) * h
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            BloodRed.copy(alpha = if (isFault) 0.24f else 0.10f),
                            Color.Transparent
                        )
                    ),
                    topLeft = Offset.Zero,
                    size = Size(w, blindZoneHeight)
                )

                // Continuous liquid body mapped across usable tank height below blind spot
                val usableHeight = (h - blindZoneHeight).coerceAtLeast(h * 0.65f)
                val waterSurfaceY = h - (animatedLevel / 100f) * usableHeight
                val waveAmp = if (isFilling) 7.5.dp.toPx() else 4.dp.toPx()

                // Back secondary wave
                val backPath = Path().apply {
                    moveTo(0f, h)
                    val step = 10f
                    var x = 0f
                    while (x <= w + step) {
                        val rad = (x / w) * 2.4f * PI.toFloat() + phaseSecondary
                        val y = waterSurfaceY + sin(rad) * (waveAmp * 0.72f)
                        lineTo(x, y)
                        x += step
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(
                    path = backPath,
                    color = topLiquidColor.copy(alpha = 0.28f)
                )

                // Front primary luminous liquid wave
                val frontPath = Path().apply {
                    moveTo(0f, h)
                    val step = 8f
                    var x = 0f
                    while (x <= w + step) {
                        val rad = (x / w) * 2.0f * PI.toFloat() + phasePrimary
                        val y = waterSurfaceY + sin(rad) * waveAmp
                        lineTo(x, y)
                        x += step
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(
                    path = frontPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            topLiquidColor.copy(alpha = 0.78f),
                            bottomLiquidColor.copy(alpha = 0.92f)
                        ),
                        startY = waterSurfaceY,
                        endY = h
                    )
                )

                // Luminous surface crest highlight
                val crestPath = Path().apply {
                    val step = 8f
                    var x = 0f
                    var started = false
                    while (x <= w + step) {
                        val rad = (x / w) * 2.0f * PI.toFloat() + phasePrimary
                        val y = waterSurfaceY + sin(rad) * waveAmp
                        if (!started) {
                            moveTo(x, y)
                            started = true
                        } else {
                            lineTo(x, y)
                        }
                        x += step
                    }
                }
                drawPath(
                    path = crestPath,
                    color = Color.White.copy(alpha = 0.45f),
                    style = Stroke(width = 2.dp.toPx())
                )

                // Auto-fill Stop & Start dashed guide lines
                val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                val stopY = h - (calibration.autoFillStopPct / 100f) * usableHeight
                val startY = h - (calibration.autoFillStartPct / 100f) * usableHeight
                drawLine(
                    color = LuminousCyan.copy(alpha = 0.45f),
                    start = Offset(0f, stopY),
                    end = Offset(w, stopY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash
                )
                drawLine(
                    color = WarningAmber.copy(alpha = 0.40f),
                    start = Offset(0f, startY),
                    end = Offset(w, startY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash
                )
            }

            // Outer glass bezel stroke
            drawRoundRect(
                color = if (isFault) BloodRed.copy(alpha = 0.55f) else GlassBorder,
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(width = 1.2.dp.toPx())
            )
        }

        // Crisp foreground telemetry overlay
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "AJ-SR04T · BLIND ZONE ${calibration.blindSpotCm.toInt()} CM",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isFault) BloodRed else TextSecondary,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "STOP ${calibration.autoFillStopPct.toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = LuminousCyan,
                    fontSize = 10.sp
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${"%.1f".format(animatedLevel)}%",
                    style = MaterialTheme.typography.displayMedium,
                    fontSize = 52.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TextPrimary
                )
                Text(
                    text = "${"%.1f".format(volumeLiters)} L / ${calibration.tankCapacityLiters.toInt()} L",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary.copy(alpha = 0.90f),
                    fontWeight = FontWeight.SemiBold
                )
                if (!etaLabel.isNullOrBlank()) {
                    Text(
                        text = etaLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = LuminousCyan,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "AUTO FILL <= ${calibration.autoFillStartPct.toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = WarningAmber.copy(alpha = 0.9f),
                    fontSize = 10.sp
                )
                Text(
                    text = if (isOffline) "LAST KNOWN" else "LIVE ULTRASONIC",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
        }
    }
}
