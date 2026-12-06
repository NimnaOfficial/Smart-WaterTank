package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TelemetrySnapshot
import com.example.data.models.FsmState
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledHairline
import com.example.ui.theme.OledTileActive
import com.example.ui.theme.OledTileLocked
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Interactive OLED Precision Stepped-Level & YF-S201 Flow Chart:
 * - Fixed 0–100% Y-axis aligned to BC547 conductive probe checkpoints (0 / 20 / 40 / 75 / 100%)
 * - Zero per-frame Path allocations (pre-allocated remember { Path() } reset per draw)
 * - Touch & drag scrubbing crosshair displaying exact timestamp, level %, flow L/m, and FSM state
 */
@Composable
fun ConsumptionChart(
    snapshots: List<TelemetrySnapshot>,
    modifier: Modifier = Modifier
) {
    if (snapshots.isEmpty()) {
        Box(
            modifier = modifier
                .height(190.dp)
                .fillMaxWidth()
                .background(OledTileLocked, RoundedCornerShape(14.dp))
                .border(1.dp, OledHairline, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Awaiting telemetry snapshots...",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted
            )
        }
        return
    }

    val data = remember(snapshots) { snapshots.reversed().takeLast(24) }
    val maxFlow = remember(data) { data.maxOf { it.flowRateLpm }.coerceAtLeast(6f) }
    val guideSteps = remember { listOf(100, 75, 40, 20, 0) }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

    // Pre-allocated Path objects to prevent per-frame GC churn
    val levelPath = remember { Path() }
    val fillPath = remember { Path() }

    // -1 means no active scrub selection (show latest summary pill)
    var selectedIndex by remember { mutableIntStateOf(-1) }
    val clampedIndex = if (selectedIndex in data.indices) selectedIndex else -1
    val inspectedSnap = if (clampedIndex >= 0) data[clampedIndex] else data.last()

    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val formattedTime = remember(inspectedSnap.timestamp) {
        timeFormatter.format(Date(inspectedSnap.timestamp))
    }
    val inspectedFsm = remember(inspectedSnap.fsmState) {
        FsmState.fromWire(inspectedSnap.fsmState)
    }

    Column(
        modifier = modifier.testTag("consumption_chart"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Scrubbing Telemetry Inspection Pill (live latest or scrubbed point)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = if (clampedIndex >= 0) OledTileActive else OledTileLocked,
                    shape = RoundedCornerShape(12.dp)
                )
                .border(
                    width = 1.dp,
                    color = if (clampedIndex >= 0) ElectricCyan.copy(alpha = 0.5f) else OledHairline,
                    shape = RoundedCornerShape(12.dp)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("chart_scrub_tooltip"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (clampedIndex >= 0) "SCRUB $formattedTime" else "LATEST $formattedTime",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (clampedIndex >= 0) ElectricCyan else TextMuted
                )
                Text(
                    text = "${inspectedSnap.levelPercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TextPrimary
                )
                Text(
                    text = "${"%.1f".format(inspectedSnap.flowRateLpm)} L/m",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = SuccessGreen
                )
            }

            Text(
                text = inspectedFsm.shortLabel,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = fsmStateColor(inspectedFsm)
            )
        }

        // Legend row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Canvas(modifier = Modifier.size(8.dp)) {
                        drawCircle(ElectricCyan, radius = size.minDimension / 2f)
                    }
                    Text(
                        text = "Probe Level (0–100%)",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Canvas(modifier = Modifier.size(8.dp)) {
                        drawCircle(SuccessGreen, radius = size.minDimension / 2f)
                    }
                    Text(
                        text = "Flow (L/m)",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
            Text(
                text = "Drag to inspect",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                color = TextMuted
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Fixed Y-axis BC547 checkpoint labels
            Column(
                modifier = Modifier
                    .width(36.dp)
                    .fillMaxHeight()
                    .padding(end = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text("100%", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = SuccessGreen)
                Text("75%", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = TextSecondary)
                Text("40%", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = TextSecondary)
                Text("20%", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = ErrorRed)
                Text("0%", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = TextMuted)
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(data) {
                        detectTapGestures { offset ->
                            if (data.size <= 1) {
                                selectedIndex = 0
                            } else {
                                val stepX = size.width / (data.size - 1).toFloat()
                                val idx = (offset.x / stepX).roundToInt().coerceIn(0, data.lastIndex)
                                selectedIndex = if (selectedIndex == idx) -1 else idx
                            }
                        }
                    }
                    .pointerInput(data) {
                        detectHorizontalDragGestures(
                            onDragEnd = { /* Keep last inspected sample visible until tapped again */ },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                if (data.size <= 1) {
                                    selectedIndex = 0
                                } else {
                                    val stepX = size.width / (data.size - 1).toFloat()
                                    selectedIndex = (change.position.x / stepX)
                                        .roundToInt()
                                        .coerceIn(0, data.lastIndex)
                                }
                            }
                        )
                    }
            ) {
                val w = size.width
                val h = size.height
                val stepX = if (data.size > 1) w / (data.size - 1) else w

                // Horizontal checkpoint gridlines (fixed 0–100%)
                guideSteps.forEach { pct ->
                    val y = h * (1f - pct / 100f)
                    val lineColor = when (pct) {
                        100 -> SuccessGreen.copy(alpha = 0.35f)
                        20 -> ErrorRed.copy(alpha = 0.35f)
                        else -> OledHairline
                    }
                    drawLine(
                        color = lineColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = if (pct == 0 || pct == 100) null else dashEffect
                    )
                }

                // Flow bars (YF-S201 L/min)
                val barWidth = (stepX * 0.34f).coerceIn(4f, 12f)
                data.forEachIndexed { i, snap ->
                    val x = i * stepX - barWidth / 2f
                    val barH = (snap.flowRateLpm / maxFlow).coerceIn(0f, 1f) * h * 0.62f
                    if (barH > 1f) {
                        val isHighlighted = i == clampedIndex
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                listOf(
                                    SuccessGreen.copy(alpha = if (isHighlighted) 0.9f else 0.5f),
                                    SuccessGreen.copy(alpha = 0.12f)
                                )
                            ),
                            topLeft = Offset(x.coerceIn(0f, (w - barWidth).coerceAtLeast(0f)), h - barH),
                            size = Size(barWidth, barH),
                            cornerRadius = CornerRadius(3f)
                        )
                    }
                }

                // Stepped probe level polyline + subtle gradient under-fill (reused Path objects)
                if (data.size >= 2) {
                    levelPath.reset()
                    fillPath.reset()

                    data.forEachIndexed { i, snap ->
                        val x = i * stepX
                        val y = h * (1f - snap.levelPercent.coerceIn(0, 100) / 100f)
                        if (i == 0) {
                            levelPath.moveTo(x, y)
                            fillPath.moveTo(x, h)
                            fillPath.lineTo(x, y)
                        } else {
                            val prevY = h * (1f - data[i - 1].levelPercent.coerceIn(0, 100) / 100f)
                            levelPath.lineTo(x, prevY)
                            levelPath.lineTo(x, y)
                            fillPath.lineTo(x, prevY)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(w, h)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(ElectricCyan.copy(alpha = 0.16f), Color.Transparent),
                            startY = 0f,
                            endY = h
                        )
                    )
                    drawPath(
                        path = levelPath,
                        color = ElectricCyan,
                        style = Stroke(width = 2.25.dp.toPx())
                    )
                } else {
                    val y = h * (1f - data.first().levelPercent.coerceIn(0, 100) / 100f)
                    drawCircle(ElectricCyan, radius = 4.dp.toPx(), center = Offset(w / 2f, y))
                }

                // Active Scrubbing Crosshair & Node Highlight
                if (clampedIndex in data.indices) {
                    val selX = if (data.size > 1) clampedIndex * stepX else w / 2f
                    val selSnap = data[clampedIndex]
                    val selY = h * (1f - selSnap.levelPercent.coerceIn(0, 100) / 100f)

                    drawLine(
                        color = WarningAmber.copy(alpha = 0.85f),
                        start = Offset(selX, 0f),
                        end = Offset(selX, h),
                        strokeWidth = 1.25.dp.toPx(),
                        pathEffect = dashEffect
                    )
                    drawCircle(
                        color = WarningAmber.copy(alpha = 0.28f),
                        radius = 8.dp.toPx(),
                        center = Offset(selX, selY)
                    )
                    drawCircle(
                        color = ElectricCyan,
                        radius = 4.dp.toPx(),
                        center = Offset(selX, selY)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 1.8.dp.toPx(),
                        center = Offset(selX, selY)
                    )
                }
            }
        }
    }
}
