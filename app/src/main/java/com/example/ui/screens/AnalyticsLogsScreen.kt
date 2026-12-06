package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ActivityLog
import com.example.data.local.TelemetrySnapshot
import com.example.data.models.SmartTankAdvisor
import com.example.ui.components.ConsumptionChart
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.OledSoftFill
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LogFilterCategory(val proLabel: String, val simpleLabel: String) {
    ALL("ALL", "All"),
    FAULTS("FAULTS", "Alerts"),
    COMMANDS("COMMANDS", "Actions"),
    FSM("FSM", "Tank")
}

/**
 * 3.0 Pure-Black Borderless History & Analytics Screen:
 * - Frameless floating consumption chart with gentle aquatic glow on #000000
 * - Borderless filter pills and open airy event timeline rows (zero card boxes or borders)
 */
@Composable
fun AnalyticsLogsScreen(
    snapshots: List<TelemetrySnapshot>,
    activityLogs: List<ActivityLog>,
    onClearLogs: () -> Unit,
    isProMode: Boolean = false,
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
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "chart_card", contentType = "chart_section") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ElectricCyan.copy(alpha = 0.10f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.5f, size.height * 0.45f),
                                radius = size.width * 0.72f
                            )
                        )
                    }
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (isProMode) {
                        "BC547 STEPPED LEVEL & YF-S201 FLOW"
                    } else {
                        "WATER LEVEL & FLOW TRENDS"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 1.2.sp,
                    color = TextMuted
                )
                ConsumptionChart(snapshots = snapshots)
            }
        }

        item(key = "log_header_card", contentType = "log_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (isProMode) "SCADA & OLED EVENT LOG" else "RECENT TANK ACTIVITY",
                            style = MaterialTheme.typography.labelMedium,
                            letterSpacing = 1.2.sp,
                            color = TextMuted
                        )
                        Text(
                            text = if (isProMode) {
                                "${filteredLogs.size} events shown · Room auto-pruned"
                            } else {
                                "${filteredLogs.size} recent updates saved on this phone"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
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
                                    text = if (isProMode) category.proLabel else category.simpleLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = chipAccent.copy(alpha = 0.20f),
                                selectedLabelColor = chipAccent,
                                containerColor = OledSoftFill,
                                labelColor = TextSecondary
                            ),
                            border = null,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("filter_log_${category.proLabel.lowercase()}")
                        )
                    }
                }

                if (filteredLogs.isEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    val filterLabel = if (isProMode) selectedFilter.proLabel else selectedFilter.simpleLabel
                    Text(
                        text = if (activityLogs.isEmpty()) {
                            if (isProMode) "No SCADA events recorded yet." else "No tank activity recorded yet."
                        } else {
                            "No $filterLabel updates yet."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
        }

        items(
            items = filteredLogs,
            key = { it.id },
            contentType = { "log_row" }
        ) { log ->
            LogItem(log = log, isProMode = isProMode)
        }

        item(key = "analytics_bottom_spacer", contentType = "spacer") {
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LogItem(log: ActivityLog, isProMode: Boolean) {
    val upperType = log.type.uppercase()
    val (typeColor, typeIcon, friendlyBadge) = when (upperType) {
        "COMMAND" -> Triple(ElectricCyan, Icons.Default.Terminal, "ACTION")
        "FSM" -> Triple(AccentBlue, Icons.Default.Sync, "TANK")
        "WARNING" -> Triple(WarningAmber, Icons.Default.WarningAmber, "NOTICE")
        "FAULT", "ERROR" -> Triple(ErrorRed, Icons.Default.ErrorOutline, "ALERT")
        else -> Triple(SuccessGreen, Icons.Default.Info, "INFO")
    }

    val timeStr = remember(log.timestamp) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(log.timestamp))
    }

    val displayMessage = remember(log.message, isProMode) {
        if (isProMode) log.message else SmartTankAdvisor.humanizeLogMessage(log.message)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .background(typeColor.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = typeIcon,
                contentDescription = log.type,
                tint = typeColor,
                modifier = Modifier.size(15.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (isProMode) log.type else friendlyBadge,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = typeColor
                )
                Text(
                    text = timeStr,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = TextMuted
                )
            }
            Text(
                text = displayMessage,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 13.sp,
                color = TextPrimary.copy(alpha = 0.92f)
            )
        }
    }
}
