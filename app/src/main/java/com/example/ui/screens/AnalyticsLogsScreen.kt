package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ActivityLog
import com.example.data.local.TelemetrySnapshot
import com.example.ui.components.ConsumptionChart
import com.example.ui.components.GlassmorphicCard
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.OledHairline
import com.example.ui.theme.OledSurfaceL1
import com.example.ui.theme.OledTileLocked
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LogFilterCategory(val label: String) {
    ALL("ALL"),
    FAULTS("FAULTS"),
    COMMANDS("COMMANDS"),
    FSM("FSM")
}

@Composable
fun AnalyticsLogsScreen(
    snapshots: List<TelemetrySnapshot>,
    activityLogs: List<ActivityLog>,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf(LogFilterCategory.ALL) }

    val filteredLogs = remember(activityLogs, selectedFilter) {
        when (selectedFilter) {
            LogFilterCategory.ALL -> activityLogs
            LogFilterCategory.FAULTS -> activityLogs.filter {
                val t = it.type.uppercase()
                t == "FAULT" || t == "ERROR" || t == "WARNING"
            }
            LogFilterCategory.COMMANDS -> activityLogs.filter {
                it.type.equals("COMMAND", ignoreCase = true)
            }
            LogFilterCategory.FSM -> activityLogs.filter {
                it.type.equals("FSM", ignoreCase = true)
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(OledCanvas)
            .testTag("analytics_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "chart_card", contentType = "chart_section") {
            GlassmorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "BC547 STEPPED LEVEL & YF-S201 FLOW",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                    ConsumptionChart(snapshots = snapshots)
                }
            }
        }

        item(key = "log_header_card", contentType = "log_header") {
            GlassmorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "SCADA & OLED EVENT LOG",
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricCyan
                            )
                            Text(
                                text = "${filteredLogs.size} events shown · Room auto-pruned",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }

                        IconButton(
                            onClick = onClearLogs,
                            enabled = activityLogs.isNotEmpty(),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_clear_logs")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = "Clear Event Log",
                                tint = if (activityLogs.isNotEmpty()) TextSecondary else TextMuted
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LogFilterCategory.entries.forEach { category ->
                            val isSelected = selectedFilter == category
                            val chipAccent = when (category) {
                                LogFilterCategory.ALL -> ElectricCyan
                                LogFilterCategory.FAULTS -> ErrorRed
                                LogFilterCategory.COMMANDS -> SuccessGreen
                                LogFilterCategory.FSM -> AccentBlue
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedFilter = category },
                                shape = RoundedCornerShape(999.dp),
                                label = {
                                    Text(
                                        text = category.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = chipAccent.copy(alpha = 0.18f),
                                    selectedLabelColor = chipAccent,
                                    containerColor = OledTileLocked,
                                    labelColor = TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = OledHairline,
                                    selectedBorderColor = chipAccent
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("filter_log_${category.label.lowercase()}")
                            )
                        }
                    }

                    if (filteredLogs.isEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (activityLogs.isEmpty()) "No SCADA events recorded yet."
                            else "No ${selectedFilter.label} events recorded.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }
                }
            }
        }

        items(
            items = filteredLogs,
            key = { it.id },
            contentType = { "log_row" }
        ) { log ->
            LogItem(log = log)
        }
    }
}

@Composable
private fun LogItem(log: ActivityLog) {
    val upperType = log.type.uppercase()
    val (typeColor, typeIcon) = when (upperType) {
        "COMMAND" -> ElectricCyan to Icons.Default.Terminal
        "FSM" -> AccentBlue to Icons.Default.Sync
        "WARNING" -> WarningAmber to Icons.Default.WarningAmber
        "FAULT", "ERROR" -> ErrorRed to Icons.Default.ErrorOutline
        else -> SuccessGreen to Icons.Default.Info
    }

    val timeStr = remember(log.timestamp) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(log.timestamp))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(OledSurfaceL1, RoundedCornerShape(14.dp))
            .border(1.dp, typeColor.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = typeIcon,
            contentDescription = log.type,
            tint = typeColor,
            modifier = Modifier.size(16.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = log.type,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = typeColor,
                    modifier = Modifier
                        .background(typeColor.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Text(
                    text = timeStr,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = TextMuted
                )
            }
            Text(
                text = log.message,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 12.sp,
                color = TextPrimary
            )
        }
    }
}
