package com.example.ui.screens.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.HysteresisBar
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.DashboardUiState

/**
 * 3.0 Pure-Black Borderless Flow Telemetry + SSD1306 2-Line OLED HUD Mirror:
 * - Zero card frames, zero borders, zero dividers
 * - Open 3-column typographic telemetry strip and luminous floating monospace OLED lines
 */
@Composable
fun FlowAndOledHudCard(
    uiState: DashboardUiState,
    modifier: Modifier = Modifier
) {
    val telemetry = uiState.telemetry
    var diagnosticsExpanded by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(26.dp)
    ) {
        // 1. Primary Flow Metrics + Collapsible Diagnostics Drawer
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "YF-S201 HALL FLOW TELEMETRY",
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 1.2.sp,
                    color = TextMuted
                )
                Text(
                    text = "GPIO 15 · 450 P/L",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FlowOpenMetric(
                    icon = Icons.Default.Speed,
                    label = "FLOW RATE",
                    value = "${"%.1f".format(telemetry.flowLPM)} L/m",
                    color = SuccessGreen,
                    modifier = Modifier.weight(1f)
                )
                FlowOpenMetric(
                    icon = Icons.Default.WaterDrop,
                    label = "TOTAL PUMPED",
                    value = "${"%.1f".format(telemetry.totalLiters)} L",
                    color = ElectricCyan,
                    modifier = Modifier.weight(1f)
                )
                FlowOpenMetric(
                    icon = Icons.Default.ElectricBolt,
                    label = "HALL PULSES",
                    value = "${telemetry.pulses}",
                    color = AccentBlue,
                    modifier = Modifier.weight(1f)
                )
            }

            // Borderless Progressive Disclosure Toggle (48.dp touch target)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { diagnosticsExpanded = !diagnosticsExpanded }
                    .padding(vertical = 4.dp)
                    .testTag("btn_toggle_diagnostics"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "BC547 THRESHOLDS & DIAGNOSTICS",
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                    Text(
                        text = if (diagnosticsExpanded) "Tap to collapse" else "Thresholds · Endpoint · Boot Session",
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = TextMuted
                    )
                }
                Icon(
                    imageVector = if (diagnosticsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (diagnosticsExpanded) "Collapse Diagnostics" else "Expand Diagnostics",
                    tint = ElectricCyan,
                    modifier = Modifier.size(22.dp)
                )
            }

            AnimatedVisibility(
                visible = diagnosticsExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    HysteresisBar(
                        levelPercent = telemetry.levelPercent,
                        useFiveProbes = uiState.useFiveProbes,
                        fullStabilitySec = telemetry.fullStabilitySec
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DiagnosticCell(
                            label = "LATENCY",
                            value = "${uiState.systemMetrics.latencyMs} ms"
                        )
                        DiagnosticCell(
                            label = "DEVICE IP",
                            value = telemetry.deviceIp.ifEmpty { uiState.appConfig.serverIp }
                        )
                        DiagnosticCell(
                            label = "BOOT ID",
                            value = telemetry.bootSessionId.ifEmpty { "--" }
                        )
                    }
                }
            }
        }

        // 2. Frameless SSD1306 OLED 2-Line HUD Mirror floating directly on #000000
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SSD1306 OLED HUD MIRROR",
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 1.2.sp,
                    color = TextMuted
                )
                val endpointTag = when {
                    uiState.simulationMode -> "SIM · ${uiState.systemMetrics.latencyMs}ms"
                    telemetry.deviceIp.isNotEmpty() -> telemetry.deviceIp
                    else -> "${uiState.appConfig.serverIp}:${uiState.appConfig.serverPort}"
                }
                Text(
                    text = endpointTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ElectricCyan.copy(alpha = 0.12f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.25f, size.height * 0.5f),
                                radius = size.width * 0.65f
                            )
                        )
                    }
                    .padding(vertical = 8.dp)
                    .testTag("oled_hud_mirror"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val line1 = telemetry.oledLines.getOrElse(0) { "AQUAINTEL v13.0" }
                val line2 = telemetry.oledLines.getOrElse(1) { "CORE 1 READY" }
                Text(
                    text = "> $line1",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = ElectricCyan,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = "> $line2",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = SuccessGreen,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun FlowOpenMetric(
    icon: ImageVector,
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = color,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            color = TextMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun DiagnosticCell(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            color = TextMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
    }
}
