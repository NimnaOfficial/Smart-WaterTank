package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SensorsOff
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.FsmState
import com.example.data.models.ProbeStates
import com.example.data.models.ScadaCommand
import com.example.data.models.SystemMetrics
import com.example.data.models.TelemetryData
import com.example.data.models.WatchdogState
import com.example.data.preferences.AppConfig
import com.example.network.ConnectionState
import com.example.ui.components.FsmStateBadge
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.HardwareLedMirrorRow
import com.example.ui.components.HysteresisBar
import com.example.ui.components.ProbeStatusRail
import com.example.ui.components.StatusBadge
import com.example.ui.components.WaterTankVisualizer
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AquaIntelTheme
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberCardBg
import com.example.ui.theme.CyberDarkBg
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber

@Preview(showBackground = true, backgroundColor = 0xFF000000)
@Composable
fun DashboardScreenPreview() {
    AquaIntelTheme {
        DashboardScreen(
            telemetry = TelemetryData(
                levelPercent = 40,
                probes = ProbeStates.forLevel(40, false),
                flowLPM = 4.6f,
                totalLiters = 142.5f,
                pulses = 64125,
                fsmState = FsmState.STATE_FILLING,
                inValve = true,
                outValve = true,
                pump = true,
                alarm = false
            ),
            connectionState = ConnectionState.CONNECTED,
            watchdogState = WatchdogState(isOffline = false),
            systemMetrics = SystemMetrics(latencyMs = 12),
            appConfig = AppConfig(simulationMode = true),
            pendingCommandName = null,
            onDispatchCommand = {},
            onReconnect = {},
            onEnableSimulator = {}
        )
    }
}

@Composable
fun DashboardScreen(
    telemetry: TelemetryData,
    connectionState: ConnectionState,
    watchdogState: WatchdogState,
    systemMetrics: SystemMetrics,
    appConfig: AppConfig,
    pendingCommandName: String?,
    onDispatchCommand: (String) -> Unit,
    onReconnect: () -> Unit,
    onEnableSimulator: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isOffline = watchdogState.isOffline
    val isAnyPending = pendingCommandName != null
    val hasProbeFault = telemetry.hasEffectiveProbeFault(appConfig.useFiveProbes)
    val hasDryRunFault = telemetry.hasEffectiveDryRunFault
    val isManualUnlocked = telemetry.isManualOverrideConfirmed && !isOffline
    val isDeadHeadBlocked = isManualUnlocked && !telemetry.inValve && !telemetry.pump

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CyberDarkBg)
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState())
            .testTag("dashboard_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(Modifier.height(4.dp))

        // 1. CONDITIONAL SAFETY & WATCHDOG BANNERS
        if (isOffline) {
            OfflineWatchdogBanner(
                watchdogState = watchdogState,
                endpoint = "${appConfig.serverIp}:${appConfig.serverPort}",
                simulationMode = appConfig.simulationMode,
                onReconnect = onReconnect,
                onEnableSimulator = onEnableSimulator
            )
        }

        if (hasDryRunFault) {
            DryRunLockoutBanner(
                dryRunSec = telemetry.dryRunSec,
                flowLpm = telemetry.flowLPM,
                enabled = !isOffline && !isAnyPending,
                isPending = pendingCommandName == ScadaCommand.RESET,
                onResetClick = { onDispatchCommand(ScadaCommand.RESET) }
            )
        }

        if (hasProbeFault) {
            ProbeWiringFaultBanner(
                conflictSummary = telemetry.probes.conflictingSummary(appConfig.useFiveProbes)
            )
        }

        // 2. TANK & BC547 PROBE TELEMETRY CARD
        GlassmorphicCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FsmStateBadge(fsmState = telemetry.fsmState)
                    StatusBadge(
                        connectionState = connectionState,
                        watchdogState = watchdogState,
                        simulationMode = appConfig.simulationMode
                    )
                }

                Text(
                    text = telemetry.fsmState.description,
                    fontSize = 12.sp,
                    color = TextSecondary
                )

                HardwareLedMirrorRow(
                    telemetry = telemetry,
                    useFiveProbes = appConfig.useFiveProbes
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WaterTankVisualizer(
                        levelPercent = telemetry.levelPercent,
                        useFiveProbes = appConfig.useFiveProbes,
                        isProbeFault = hasProbeFault,
                        fullStabilitySec = telemetry.fullStabilitySec,
                        liquidColor = when {
                            hasProbeFault || hasDryRunFault || telemetry.levelPercent < 20 -> ErrorRed
                            telemetry.levelPercent >= 100 -> SuccessGreen
                            telemetry.fsmState == FsmState.STATE_FILLING -> AccentBlue
                            else -> ElectricCyan
                        }
                    )

                    ProbeStatusRail(
                        probes = telemetry.probes,
                        useFiveProbes = appConfig.useFiveProbes,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 3. MASTER SCADA CONTROLS (Always accessible when online)
        GlassmorphicCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "MASTER SCADA CONTROLS",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentBlue,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = if (isOffline) "LOCKED (OFFLINE)" else "READY",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isOffline) ErrorRed else NeonGreen
                    )
                }

                // Single-Tap Prominent Red STOP ALL Emergency Kill Switch
                Button(
                    onClick = { onDispatchCommand(ScadaCommand.STOP_ALL) },
                    enabled = !isOffline && pendingCommandName != ScadaCommand.STOP_ALL,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("btn_stop_all"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ErrorRed,
                        contentColor = Color.White,
                        disabledContainerColor = ErrorRed.copy(alpha = 0.22f),
                        disabledContentColor = Color.White.copy(alpha = 0.45f)
                    )
                ) {
                    if (pendingCommandName == ScadaCommand.STOP_ALL) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.StopCircle,
                            contentDescription = "Emergency Stop All",
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "STOP ALL  ·  EMERGENCY KILL SWITCH",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.7.sp
                        )
                    }
                }

                // AUTO / OVERRIDE ON / RESET Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isAutoActive = !telemetry.isManualOverrideConfirmed && !hasDryRunFault
                    ScadaActionButton(
                        text = "AUTO",
                        icon = Icons.Default.Tune,
                        color = if (isAutoActive) NeonGreen else ElectricCyan,
                        selected = isAutoActive,
                        enabled = !isOffline && !isAnyPending,
                        isPending = pendingCommandName == ScadaCommand.AUTO,
                        onClick = { onDispatchCommand(ScadaCommand.AUTO) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_master_auto")
                    )

                    ScadaActionButton(
                        text = "OVERRIDE",
                        icon = Icons.Default.Build,
                        color = WarningAmber,
                        selected = telemetry.isManualOverrideConfirmed,
                        enabled = !isOffline && !isAnyPending,
                        isPending = pendingCommandName == ScadaCommand.OVERRIDE_ON,
                        onClick = { onDispatchCommand(ScadaCommand.OVERRIDE_ON) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_master_override")
                    )

                    ScadaActionButton(
                        text = "RESET",
                        icon = Icons.Default.Refresh,
                        color = if (hasDryRunFault || telemetry.alarm) ErrorRed else AccentBlue,
                        selected = hasDryRunFault,
                        enabled = !isOffline && !isAnyPending,
                        isPending = pendingCommandName == ScadaCommand.RESET,
                        onClick = { onDispatchCommand(ScadaCommand.RESET) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_master_reset")
                    )
                }
            }
        }

        // 4. MANUAL OVERRIDE ACTUATOR MATRIX (Locked unless STATE_MANUAL_OVERRIDE confirmed)
        GlassmorphicCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ACTUATOR MATRIX (SEMANTIC)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isManualUnlocked) WarningAmber else TextSecondary,
                        letterSpacing = 1.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isManualUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                            contentDescription = if (isManualUnlocked) "Manual Unlocked" else "Manual Locked",
                            tint = if (isManualUnlocked) WarningAmber else TextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isManualUnlocked) "MANUAL UNLOCKED" else "LOCKED (AUTO)",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isManualUnlocked) WarningAmber else TextMuted
                        )
                    }
                }

                // Dead-Head Pump Guard Hard-Block Warning Banner
                if (isDeadHeadBlocked) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WarningAmber.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                            .border(1.dp, WarningAmber.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("dead_head_warning_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Dead-Head Pump Guard",
                            tint = WarningAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Dead-Head Pump Guard: PUMP ON is hard-blocked while IN VALVE is CLOSED. Open IN VALVE first.",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = WarningAmber
                        )
                    }
                }

                // Critical Low OUT-Valve Lock notice
                if (telemetry.fsmState == FsmState.STATE_CRITICAL_LOW && !telemetry.outValve) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ErrorRed.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                            .border(1.dp, ErrorRed.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "OUT Valve Locked",
                            tint = ErrorRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "OUT VALVE LOCKED CLOSED — Tank below 20% Critical Low reserve.",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ErrorRed
                        )
                    }
                }

                // Row 1: IN_VALVE (GPIO 26) & PUMP (GPIO 27)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val inNextCmd = if (telemetry.inValve) ScadaCommand.IN_CLOSE else ScadaCommand.IN_OPEN
                    ActuatorControlCard(
                        title = "IN VALVE",
                        gpio = "GPIO 26",
                        stateLabel = if (telemetry.inValve) "OPEN" else "CLOSED",
                        actionLabel = if (telemetry.inValve) "IN CLOSE" else "IN OPEN",
                        isActive = telemetry.inValve,
                        activeColor = ElectricCyan,
                        icon = Icons.Default.Opacity,
                        enabled = isManualUnlocked && !isAnyPending,
                        isPending = pendingCommandName == ScadaCommand.IN_OPEN || pendingCommandName == ScadaCommand.IN_CLOSE,
                        onClick = { onDispatchCommand(inNextCmd) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_actuator_in_valve")
                    )

                    val pumpNextCmd = if (telemetry.pump) ScadaCommand.PUMP_OFF else ScadaCommand.PUMP_ON
                    val pumpCanClick = isManualUnlocked && !isAnyPending && (telemetry.pump || telemetry.inValve)
                    ActuatorControlCard(
                        title = "SUBMERSIBLE PUMP",
                        gpio = "GPIO 27",
                        stateLabel = when {
                            telemetry.pump -> "RUNNING"
                            isDeadHeadBlocked -> "BLOCKED"
                            else -> "OFF"
                        },
                        actionLabel = when {
                            telemetry.pump -> "PUMP OFF"
                            isDeadHeadBlocked -> "IN CLOSED"
                            else -> "PUMP ON"
                        },
                        isActive = telemetry.pump,
                        activeColor = SuccessGreen,
                        warningState = isDeadHeadBlocked,
                        icon = Icons.Default.PowerSettingsNew,
                        enabled = pumpCanClick,
                        isPending = pendingCommandName == ScadaCommand.PUMP_ON || pendingCommandName == ScadaCommand.PUMP_OFF,
                        onClick = { onDispatchCommand(pumpNextCmd) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_actuator_pump")
                    )
                }

                // Row 2: OUT_VALVE (GPIO 4) & ALARM BUZZER (GPIO 13)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val outNextCmd = if (telemetry.outValve) ScadaCommand.OUT_CLOSE else ScadaCommand.OUT_OPEN
                    val outLockedLow = telemetry.fsmState == FsmState.STATE_CRITICAL_LOW && !telemetry.outValve
                    ActuatorControlCard(
                        title = "OUT VALVE",
                        gpio = "GPIO 4",
                        stateLabel = when {
                            telemetry.outValve -> "OPEN"
                            outLockedLow -> "LOCKED CLOSED"
                            else -> "CLOSED"
                        },
                        actionLabel = if (telemetry.outValve) "OUT CLOSE" else "OUT OPEN",
                        isActive = telemetry.outValve,
                        activeColor = AccentBlue,
                        warningState = outLockedLow,
                        icon = Icons.Default.WaterDrop,
                        enabled = isManualUnlocked && !isAnyPending,
                        isPending = pendingCommandName == ScadaCommand.OUT_OPEN || pendingCommandName == ScadaCommand.OUT_CLOSE,
                        onClick = { onDispatchCommand(outNextCmd) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_actuator_out_valve")
                    )

                    val alarmNextCmd = if (telemetry.alarm) ScadaCommand.ALARM_OFF else ScadaCommand.ALARM_ON
                    ActuatorControlCard(
                        title = "PIEZO ALARM",
                        gpio = "GPIO 13",
                        stateLabel = if (telemetry.alarm) "SOUNDING" else "SILENT",
                        actionLabel = if (telemetry.alarm) "ALARM OFF" else "ALARM ON",
                        isActive = telemetry.alarm,
                        activeColor = ErrorRed,
                        icon = Icons.Default.NotificationsActive,
                        enabled = isManualUnlocked && !isAnyPending,
                        isPending = pendingCommandName == ScadaCommand.ALARM_ON || pendingCommandName == ScadaCommand.ALARM_OFF,
                        onClick = { onDispatchCommand(alarmNextCmd) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_actuator_alarm")
                    )
                }
            }
        }

        // 5. YF-S201 HALL-EFFECT FLOW ANALYTICS (Real hardware telemetry — zero placeholders)
        GlassmorphicCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "YF-S201 HALL FLOW TELEMETRY",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentBlue,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "GPIO 15 · 450 P/L",
                        fontSize = 10.sp,
                        color = TextMuted,
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricTile(
                        icon = Icons.Default.Speed,
                        label = "Flow Rate",
                        value = "${"%.1f".format(telemetry.flowLPM)} L/m",
                        color = NeonGreen,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        icon = Icons.Default.WaterDrop,
                        label = "Total Pumped",
                        value = "${"%.1f".format(telemetry.totalLiters)} L",
                        color = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        icon = Icons.Default.ElectricBolt,
                        label = "Hall Pulses",
                        value = "${telemetry.pulses}",
                        color = AccentBlue,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 6. BC547 STEPPED THRESHOLD REFERENCE BAR
        GlassmorphicCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                Text(
                    text = "BC547 STEPPED THRESHOLDS",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentBlue,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(10.dp))
                HysteresisBar(
                    levelPercent = telemetry.levelPercent,
                    useFiveProbes = appConfig.useFiveProbes,
                    fullStabilitySec = telemetry.fullStabilitySec
                )
            }
        }

        // 7. LIVE 0.96" SSD1306 OLED 2-LINE HUD MIRROR
        GlassmorphicCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SSD1306 OLED HUD MIRROR",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = ElectricCyan,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = if (appConfig.simulationMode) "SIM · ${systemMetrics.latencyMs}ms"
                        else "ws://${appConfig.serverIp}:${appConfig.serverPort}",
                        fontSize = 10.sp,
                        color = TextMuted
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF040B12), RoundedCornerShape(10.dp))
                        .border(1.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("oled_hud_mirror"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val line1 = telemetry.oledLines.getOrElse(0) { "AQUAINTEL v13.0" }
                    val line2 = telemetry.oledLines.getOrElse(1) { "CORE 1 READY" }
                    Text(
                        text = "> $line1",
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = ElectricCyan
                    )
                    Text(
                        text = "> $line2",
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        color = NeonGreen
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun OfflineWatchdogBanner(
    watchdogState: WatchdogState,
    endpoint: String,
    simulationMode: Boolean,
    onReconnect: () -> Unit,
    onEnableSimulator: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ErrorRed.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
            .border(1.5.dp, ErrorRed, RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag("offline_watchdog_banner"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.WifiOff,
                contentDescription = "ESP32 Offline",
                tint = ErrorRed,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ESP32 OFFLINE (Edge Safety Active)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ErrorRed
                )
                val staleText = if (watchdogState.staleSeconds > 0L) {
                    "No telemetry for ${watchdogState.staleSeconds}s · Core 1 running autonomously"
                } else {
                    "Waiting for heartbeat from ws://$endpoint · Remote controls locked"
                }
                Text(
                    text = staleText,
                    fontSize = 11.sp,
                    color = TextPrimary.copy(alpha = 0.85f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onReconnect,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("btn_reconnect_watchdog"),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ErrorRed.copy(alpha = 0.25f),
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Reconnect", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (watchdogState.simulatedOffline) "RESTORE WI-FI" else "RECONNECT",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (!simulationMode) {
                Button(
                    onClick = onEnableSimulator,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_quick_simulator"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan.copy(alpha = 0.2f),
                        contentColor = ElectricCyan
                    )
                ) {
                    Text(
                        text = "USE SIMULATOR",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun DryRunLockoutBanner(
    dryRunSec: Int,
    flowLpm: Float,
    enabled: Boolean,
    isPending: Boolean,
    onResetClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ErrorRed.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
            .border(1.5.dp, ErrorRed, RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag("dry_run_lockout_banner"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Error,
                contentDescription = "Dry-Run Fault",
                tint = ErrorRed,
                modifier = Modifier.size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "STATE_DRY_RUN_FAULT — PUMP LOCKED OUT",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ErrorRed
                )
                Text(
                    text = "Pump ran ${dryRunSec.coerceAtLeast(60)}s with flow ${"%.1f".format(flowLpm)} L/min (<0.1 L/min). Inspect water supply line, then tap RESET.",
                    fontSize = 11.sp,
                    color = TextPrimary.copy(alpha = 0.9f)
                )
            }
        }

        Button(
            onClick = onResetClick,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("btn_dry_run_reset"),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White,
                contentColor = ErrorRed,
                disabledContainerColor = Color.White.copy(alpha = 0.3f),
                disabledContentColor = ErrorRed.copy(alpha = 0.5f)
            )
        ) {
            if (isPending) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ErrorRed)
            } else {
                Icon(Icons.Default.Refresh, contentDescription = "Reset Dry-Run Fault", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("RESET DRY-RUN FAULT & SILENCE ALARM", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun ProbeWiringFaultBanner(conflictSummary: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(WarningAmber.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .border(1.5.dp, ErrorRed, RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag("probe_wiring_fault_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.SensorsOff,
            contentDescription = "Probe Wiring Fault",
            tint = ErrorRed,
            modifier = Modifier.size(24.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "PROBE_WIRING_FAULT — CHECK BC547 PROBES",
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                color = ErrorRed
            )
            Text(
                text = "Physically impossible level detected: $conflictSummary. Inspect probe electrodes and GPIO pull-downs.",
                fontSize = 11.sp,
                color = TextPrimary.copy(alpha = 0.9f)
            )
        }
    }
}

@Composable
private fun ScadaActionButton(
    text: String,
    icon: ImageVector,
    color: Color,
    selected: Boolean,
    enabled: Boolean,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) color else CyberBorder,
                shape = RoundedCornerShape(12.dp)
            ),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color.copy(alpha = if (selected) 0.22f else 0.10f),
            contentColor = color,
            disabledContainerColor = CyberCardBg,
            disabledContentColor = TextMuted
        )
    ) {
        if (isPending) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = color)
        } else {
            Icon(icon, contentDescription = text, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(text = text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun ActuatorControlCard(
    title: String,
    gpio: String,
    stateLabel: String,
    actionLabel: String,
    isActive: Boolean,
    activeColor: Color,
    icon: ImageVector,
    enabled: Boolean,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    warningState: Boolean = false
) {
    val badgeColor = when {
        warningState -> WarningAmber
        isActive -> activeColor
        else -> TextMuted
    }
    val borderColor = when {
        warningState -> WarningAmber.copy(alpha = 0.7f)
        isActive -> activeColor.copy(alpha = 0.65f)
        else -> CyberBorder
    }

    Column(
        modifier = modifier
            .background(
                color = if (isActive) activeColor.copy(alpha = 0.08f) else CyberCardBg,
                shape = RoundedCornerShape(12.dp)
            )
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    maxLines = 1
                )
                Text(
                    text = gpio,
                    fontSize = 9.sp,
                    color = TextMuted
                )
            }
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = badgeColor,
                modifier = Modifier.size(18.dp)
            )
        }

        Text(
            text = stateLabel,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = badgeColor
        )

        Button(
            onClick = onClick,
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isActive) ErrorRed.copy(alpha = 0.18f) else activeColor.copy(alpha = 0.18f),
                contentColor = if (isActive) ErrorRed else activeColor,
                disabledContainerColor = CyberBorder.copy(alpha = 0.45f),
                disabledContentColor = TextMuted
            )
        ) {
            if (isPending) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = activeColor)
            } else {
                Text(
                    text = actionLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun MetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(text = value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        Text(text = label, fontSize = 10.sp, color = TextMuted)
    }
}
