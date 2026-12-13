package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TelemetrySnapshot
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ProPurple
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

/**
 * Dual-series continuous ultrasonic tank level (%) and YF-S201 flow rate (L/min) chart.
 */
@Composable
fun ConsumptionChart(
    snapshots: List<TelemetrySnapshot>,
    modifier: Modifier = Modifier
) {
    val ordered = snapshots.asReversed()

    GlassmorphicCard(
        modifier = modifier,
        accentGlow = ProPurple
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "LEVEL % & FLOW TELEMETRY",
                style = MaterialTheme.typography.labelLarge,
                color = ProPurple,
                letterSpacing = 0.8.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("● Level %", color = LuminousCyan, fontSize = 11.sp)
                Text("● Flow L/m", color = ProPurple, fontSize = 11.sp)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (ordered.size < 2) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Collecting continuous AJ-SR04T ultrasonic samples...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Text(
                    text = "Connect ESP32 or launch Bench Simulator in Settings to plot live curves.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
            ) {
                val w = size.width
                val h = size.height
                val padY = 8.dp.toPx()
                val usableH = (h - padY * 2f).coerceAtLeast(10f)

                // Horizontal grid lines (25%, 50%, 75%)
                listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
                    val y = padY + usableH * (1f - frac)
                    drawLine(
                        color = GlassBorder,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                val stepX = w / (ordered.size - 1).coerceAtLeast(1)
                val maxFlow = ordered.maxOf { it.flowRateLpm }.coerceAtLeast(6f)

                val levelPath = Path()
                val areaPath = Path()
                val flowPath = Path()

                ordered.forEachIndexed { i, snap ->
                    val x = i * stepX
                    val ly = padY + usableH * (1f - (snap.levelPercent.coerceIn(0f, 100f) / 100f))
                    val fy = padY + usableH * (1f - (snap.flowRateLpm.coerceIn(0f, maxFlow) / maxFlow))

                    if (i == 0) {
                        levelPath.moveTo(x, ly)
                        areaPath.moveTo(x, h)
                        areaPath.lineTo(x, ly)
                        flowPath.moveTo(x, fy)
                    } else {
                        levelPath.lineTo(x, ly)
                        areaPath.lineTo(x, ly)
                        flowPath.lineTo(x, fy)
                    }
                }
                areaPath.lineTo(w, h)
                areaPath.close()

                drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(LuminousCyan.copy(alpha = 0.25f), Color.Transparent),
                        startY = 0f,
                        endY = h
                    )
                )
                drawPath(
                    path = levelPath,
                    color = LuminousCyan,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
                drawPath(
                    path = flowPath,
                    color = ProPurple,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
    }
}
