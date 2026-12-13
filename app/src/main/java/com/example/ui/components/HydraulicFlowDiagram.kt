package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.TelemetryData
import com.example.ui.theme.BloodRed
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.ProPurple
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Pro Mode Interactive Animated Hydraulic Flow Schematic:
 * Inlet Valve (GPIO 26) -> 12V Pump (GPIO 4) -> Tank [AJ-SR04T] -> Flow Sensor [YF-S201 GPIO 13] -> Outlet Valve (GPIO 27)
 */
@Composable
fun HydraulicFlowDiagram(
    telemetry: TelemetryData,
    isFault: Boolean,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "hydraulicFlow")
    val flowPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 36f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pipeDashPhase"
    )

    val intakeFlowing = telemetry.relays.inValve && telemetry.relays.pump && !isFault
    val outletFlowing = telemetry.relays.outValve && !isFault

    GlassmorphicCard(
        modifier = modifier,
        accentGlow = if (isFault) BloodRed else ProPurple
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LIVE HYDRAULIC SCHEMATIC",
                style = MaterialTheme.typography.labelLarge,
                color = ProPurple,
                letterSpacing = 1.sp
            )
            Text(
                text = "${"%.1f".format(telemetry.flowRateLpm)} L/min",
                style = MaterialTheme.typography.labelLarge,
                color = if (telemetry.flowRateLpm > 0.2f) LuminousCyan else TextSecondary,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(86.dp)
        ) {
            val w = size.width
            val midY = size.height * 0.44f
            val nodeW = w * 0.16f
            val nodeH = 40.dp.toPx()
            val xs = listOf(
                w * 0.08f,
                w * 0.29f,
                w * 0.50f,
                w * 0.71f,
                w * 0.92f
            )

            // Draw connecting hydraulic pipes
            fun drawPipe(x1: Float, x2: Float, active: Boolean, color: Color) {
                drawLine(
                    color = GlassBorder,
                    start = Offset(x1, midY),
                    end = Offset(x2, midY),
                    strokeWidth = 5.dp.toPx()
                )
                if (active) {
                    drawLine(
                        color = color,
                        start = Offset(x1, midY),
                        end = Offset(x2, midY),
                        strokeWidth = 3.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 12f), -flowPhase)
                    )
                }
            }

            drawPipe(xs[0] + nodeW / 2f, xs[1] - nodeW / 2f, telemetry.relays.inValve, LuminousCyan)
            drawPipe(xs[1] + nodeW / 2f, xs[2] - nodeW / 2f, intakeFlowing, LuminousCyan)
            drawPipe(xs[2] + nodeW / 2f, xs[3] - nodeW / 2f, outletFlowing || intakeFlowing, ProPurple)
            drawPipe(xs[3] + nodeW / 2f, xs[4] - nodeW / 2f, outletFlowing, SuccessGreen)

            // Draw 5 hardware nodes
            val nodeActive = listOf(
                telemetry.relays.inValve,
                telemetry.relays.pump,
                !isFault,
                telemetry.flowRateLpm >= 0.2f,
                telemetry.relays.outValve
            )
            val nodeColors = listOf(
                LuminousCyan,
                if (isFault) BloodRed else LuminousCyan,
                if (isFault) BloodRed else ProPurple,
                ProPurple,
                SuccessGreen
            )

            xs.forEachIndexed { idx, cx ->
                val active = nodeActive[idx]
                val tint = if (active) nodeColors[idx] else GlassBorder
                val left = cx - nodeW / 2f
                val top = midY - nodeH / 2f

                drawRoundRect(
                    color = if (active) tint.copy(alpha = 0.18f) else ObsidianGlassStrong,
                    topLeft = Offset(left, top),
                    size = Size(nodeW, nodeH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(left, top),
                    size = Size(nodeW, nodeH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                    style = Stroke(width = if (active) 1.5.dp.toPx() else 1.dp.toPx())
                )

                // Center tank mini fill indicator
                if (idx == 2) {
                    val fillFrac = (telemetry.levelPercent / 100f).coerceIn(0f, 1f)
                    val fh = (nodeH - 6.dp.toPx()) * fillFrac
                    drawRoundRect(
                        color = if (isFault) BloodRed.copy(alpha = 0.65f) else LuminousCyan.copy(alpha = 0.55f),
                        topLeft = Offset(left + 3.dp.toPx(), top + nodeH - 3.dp.toPx() - fh),
                        size = Size(nodeW - 6.dp.toPx(), fh),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            NodeCaption("IN1", "GPIO 26", telemetry.relays.inValve)
            NodeCaption("PUMP", "GPIO 4", telemetry.relays.pump)
            NodeCaption("AJ-SR04T", "${"%.0f".format(telemetry.levelPercent)}%", !isFault)
            NodeCaption("YF-S201", "GPIO 13", telemetry.flowRateLpm >= 0.2f)
            NodeCaption("OUT2", "GPIO 27", telemetry.relays.outValve)
        }
    }
}

@Composable
private fun NodeCaption(title: String, sub: String, active: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) TextPrimary else TextSecondary
        )
        Text(
            text = sub,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            color = TextMuted
        )
    }
}
