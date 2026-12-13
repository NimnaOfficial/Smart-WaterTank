package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ActivityLog
import com.example.data.local.TelemetrySnapshot
import com.example.data.models.SmartTankAdvisor
import com.example.ui.components.ConsumptionChart
import com.example.ui.components.GlassmorphicCard
import com.example.ui.theme.BloodRed
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.ProPurple
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.DashboardUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AnalyticsLogsScreen(
    uiState: DashboardUiState,
    snapshots: List<TelemetrySnapshot>,
    activityLogs: List<ActivityLog>,
    onClearLogs: () -> Unit
) {
    val tel = uiState.telemetry
    var selectedFilter by remember { mutableStateOf("ALL") }
    val filters = remember { listOf("ALL", "FAULT", "COMMAND", "FSM") }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val filteredLogs = remember(activityLogs, selectedFilter) {
        if (selectedFilter == "ALL") activityLogs
        else activityLogs.filter { it.type.equals(selectedFilter, ignoreCase = true) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OledCanvas),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "analytics_metrics_row1") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniMetricGlassTile(
                        label = "SESSION VOLUME",
                        value = "${"%.1f".format(tel.sessionLiters)} L",
                        accent = ProPurple,
                        modifier = Modifier.weight(1f)
                    )
                    MiniMetricGlassTile(
                        label = "DAILY TOTAL",
                        value = "${"%.1f".format(tel.dailyTotalLiters)} L",
                        accent = SuccessGreen,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item(key = "analytics_metrics_row2") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniMetricGlassTile(
                        label = "LIVE FLOW",
                        value = "${"%.2f".format(tel.flowRateLpm)} L/m",
                        accent = LuminousCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MiniMetricGlassTile(
                        label = "TANK RESERVE",
                        value = "${"%.1f".format(tel.volumeLiters)} L",
                        accent = LuminousCyan,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item(key = "analytics_chart") {
                ConsumptionChart(snapshots = snapshots)
            }

            item(key = "analytics_log_header") {
                GlassmorphicCard(contentPadding = 14.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = if (uiState.isProMode) "FSM & SCADA EVENT LOGS" else "ACTIVITY HISTORY",
                                style = MaterialTheme.typography.labelLarge,
                                color = ProPurple,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = "${filteredLogs.size} events recorded",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        IconButton(
                            onClick = onClearLogs,
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("clear_logs_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Clear Logs",
                                tint = TextSecondary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        filters.forEach { filter ->
                            val selected = selectedFilter == filter
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) ProPurple.copy(alpha = 0.24f) else ObsidianGlassStrong,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) ProPurple else GlassBorder
                                ),
                                modifier = Modifier
                                    .clickable { selectedFilter = filter }
                                    .testTag("log_filter_${filter.lowercase()}")
                            ) {
                                Text(
                                    text = filter,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) ProPurple else TextSecondary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (filteredLogs.isEmpty()) {
                item(key = "empty_logs") {
                    GlassmorphicCard {
                        Text(
                            text = "No matching events yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(items = filteredLogs, key = { it.id }) { log ->
                    val badgeColor = when (log.type.uppercase()) {
                        "FAULT" -> BloodRed
                        "WARNING" -> WarningAmber
                        "COMMAND" -> LuminousCyan
                        "FSM" -> ProPurple
                        else -> SuccessGreen
                    }
                    val displayMessage = if (uiState.isProMode) {
                        log.message
                    } else {
                        SmartTankAdvisor.humanizeLogMessage(log.message)
                    }

                    GlassmorphicCard(
                        cornerRadius = 14.dp,
                        contentPadding = 12.dp,
                        borderColor = if (log.type.equals("FAULT", ignoreCase = true)) BloodRed.copy(alpha = 0.45f) else GlassBorder
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = badgeColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = log.type.uppercase(),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = timeFmt.format(Date(log.timestamp)),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = displayMessage,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = if (uiState.isProMode) FontFamily.Monospace else FontFamily.Default,
                            color = TextPrimary
                        )
                    }
                }
            }

            item(key = "analytics_bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
