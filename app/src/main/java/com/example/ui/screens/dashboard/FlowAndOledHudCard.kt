package com.example.ui.screens.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.HysteresisBar
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OledBezel
import com.example.ui.theme.OledHairline
import com.example.ui.theme.OledTileLocked
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.DashboardUiState

/**
 * YF-S201 Hall-Effect Flow Telemetry + Authentic SSD1306 2-Line OLED HUD Mirror
 * + Collapsible Hardware Diagnostics & Stepped Thresholds (Hick's Law progressive disclosure).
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
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Primary Flow Metrics + Collapsible Diagnostics Drawer
        GlassmorphicCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "YF-S201 HALL FLOW TELEMETRY",
                        style = MaterialTheme.typography.labelMedium,
                        color = AccentBlue
                    )
                    Text(
                        text = "GPIO 15 · 450 P/L",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FlowMetricTile(
                        icon = Icons.Default.Speed,
                        label = "FLOW RATE",
                        value = "${"%.1f".format(telemetry.flowLPM)} L/m",
                        color = SuccessGreen,
                        modifier = Modifier.weight(1f)
                    )
                    FlowMetricTile(
                        icon = Icons.Default.WaterDrop,
                        label = "TOTAL PUMPED",
                        value = "${"%.1f".format(telemetry.totalLiters)} L",
                        color = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    FlowMetricTile(
                        icon = Icons.Default.ElectricBolt,
                        label = "HALL PULSES",
                        value = "${telemetry.pulses}",
                        color = AccentBlue,
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider(color = OledHairline)

                // Progressive Disclosure Toggle (48.dp touch target)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { diagnosticsExpanded = !diagnosticsExpanded }
                        .testTag("btn_toggle_diagnostics"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "BC547 THRESHOLDS & DIAGNOSTICS",
                            style = MaterialTheme.typography.labelMedium,
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                        Text(
                            text = if (diagnosticsExpanded) "Tap to collapse" else "Thresholds · Endpoint · Boot Session",
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 10.sp,
                            color = TextMuted
                        )
                    }
                    Icon(
                        imageVector = if (diagnosticsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (diagnosticsExpanded) "Collapse Diagnostics" else "Expand Diagnostics",
                        tint = TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                AnimatedVisibility(
                    visible = diagnosticsExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HysteresisBar(
                            levelPercent = telemetry.levelPercent,
                            useFiveProbes = uiState.useFiveProbes,
                            fullStabilitySec = telemetry.fullStabilitySec
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(OledTileLocked, RoundedCornerShape(12.dp))
                                .border(1.dp, OledHairline, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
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
        }

        // 2. Authentic 0.96" SSD1306 OLED 2-Line HUD Mirror
        GlassmorphicCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SSD1306 OLED HUD MIRROR",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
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
                        .background(OledBezel, RoundedCornerShape(12.dp))
                        .border(1.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("oled_hud_mirror"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val line1 = telemetry.oledLines.getOrElse(0) { "AQUAINTEL v13.0" }
                    val line2 = telemetry.oledLines.getOrElse(1) { "CORE 1 READY" }
                    Text(
                        text = "> $line1",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = ElectricCyan,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        text = "> $line2",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = SuccessGreen,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun FlowMetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(OledTileLocked, RoundedCornerShape(12.dp))
            .border(1.dp, OledHairline, RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = color,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontSize = 15.sp,
            color = TextPrimary,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 8.sp,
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
            fontSize = 8.sp,
            color = TextMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
    }
}
