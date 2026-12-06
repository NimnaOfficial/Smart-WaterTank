package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TelemetrySnapshot
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

/**
 * Fixed 0–100% stepped-level & YF-S201 flow chart aligned to BC547 probe checkpoints
 * (0%, 20%, 40%, 75%, 100%). Avoids deceptive max-level auto-scaling.
 */
@Composable
fun ConsumptionChart(
    snapshots: List<TelemetrySnapshot>,
    modifier: Modifier = Modifier
) {
    if (snapshots.isEmpty()) {
        Box(
            modifier = modifier
                .height(180.dp)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Awaiting telemetry snapshots...",
                color = TextMuted,
                fontSize = 13.sp
            )
        }
        return
    }

    val data = snapshots.reversed().takeLast(24)
    val maxFlow = data.maxOf { it.flowRateLpm }.coerceAtLeast(6f)
    val guideSteps = listOf(100, 75, 40, 20, 0)

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Canvas(modifier = Modifier.size(9.dp)) { drawCircle(ElectricCyan, radius = size.minDimension / 2f) }
                Text(
                    text = "Probe Level (Fixed 0–100%)",
                    fontSize = 11.sp,
                    color = TextSecondary,
                    fontWeight = FontWeight.Medium
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Canvas(modifier = Modifier.size(9.dp)) { drawCircle(NeonGreen, radius = size.minDimension / 2f) }
                Text(
                    text = "YF-S201 Flow (L/min)",
                    fontSize = 11.sp,
                    color = TextSecondary,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Fixed Y-axis BC547 step labels
            Column(
                modifier = Modifier
                    .width(34.dp)
                    .fillMaxHeight()
                    .padding(end = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text("100%", fontSize = 9.sp, color = SuccessGreen, fontWeight = FontWeight.Bold)
                Text("75%", fontSize = 9.sp, color = TextSecondary)
                Text("40%", fontSize = 9.sp, color = TextSecondary)
                Text("20%", fontSize = 9.sp, color = ErrorRed, fontWeight = FontWeight.Bold)
                Text("0%", fontSize = 9.sp, color = TextMuted)
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                val w = size.width
                val h = size.height
                val stepX = if (data.size > 1) w / (data.size - 1) else w
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                // Horizontal checkpoint reference gridlines (fixed 0–100%)
                guideSteps.forEach { pct ->
                    val y = h * (1f - pct / 100f)
                    val lineColor = when (pct) {
                        100 -> SuccessGreen.copy(alpha = 0.35f)
                        20 -> ErrorRed.copy(alpha = 0.35f)
                        else -> CyberBorder
                    }
                    drawLine(
                        color = lineColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = if (pct == 0 || pct == 100) null else dash
                    )
                }

                // Flow bars (YF-S201 L/min)
                val barWidth = (stepX * 0.34f).coerceIn(4f, 12f)
                data.forEachIndexed { i, snap ->
                    val x = i * stepX - barWidth / 2f
                    val barH = (snap.flowRateLpm / maxFlow).coerceIn(0f, 1f) * h * 0.65f
                    if (barH > 1f) {
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                listOf(NeonGreen.copy(alpha = 0.55f), NeonGreen.copy(alpha = 0.12f))
                            ),
                            topLeft = Offset(x.coerceIn(0f, w - barWidth), h - barH),
                            size = Size(barWidth, barH),
                            cornerRadius = CornerRadius(3f)
                        )
                    }
                }

                // Stepped probe level polyline (fixed 0–100% Y-axis)
                if (data.size >= 2) {
                    val levelPath = Path().apply {
                        data.forEachIndexed { i, snap ->
                            val x = i * stepX
                            val y = h * (1f - snap.levelPercent.coerceIn(0, 100) / 100f)
                            if (i == 0) {
                                moveTo(x, y)
                            } else {
                                // Stepped transition reflects discrete conductive probes
                                val prevY = h * (1f - data[i - 1].levelPercent.coerceIn(0, 100) / 100f)
                                lineTo(x, prevY)
                                lineTo(x, y)
                            }
                        }
                    }
                    drawPath(levelPath, ElectricCyan, style = Stroke(width = 2.5.dp.toPx()))
                } else {
                    val y = h * (1f - data.first().levelPercent.coerceIn(0, 100) / 100f)
                    drawCircle(ElectricCyan, radius = 4.dp.toPx(), center = Offset(w / 2f, y))
                }
            }
        }
    }
}
