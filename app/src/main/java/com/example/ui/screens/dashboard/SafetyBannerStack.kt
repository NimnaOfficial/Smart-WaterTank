package com.example.ui.screens.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SensorsOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.ScadaCommand
import com.example.data.models.WatchdogState
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.DashboardUiState

@Composable
fun SafetyBannerStack(
    uiState: DashboardUiState,
    onDispatchCommand: (String) -> Unit,
    onReconnect: () -> Unit,
    onEnableSimulator: () -> Unit,
    modifier: Modifier = Modifier
) {
    val telemetry = uiState.telemetry
    val isOffline = uiState.watchdog.isOffline
    val isAnyPending = uiState.pendingCommand != null

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Offline Watchdog Banner (>6s stale or disconnected)
        AnimatedVisibility(
            visible = isOffline,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            OfflineWatchdogBanner(
                watchdogState = uiState.watchdog,
                endpoint = "${uiState.appConfig.serverIp}:${uiState.appConfig.serverPort}",
                simulationMode = uiState.simulationMode,
                onReconnect = onReconnect,
                onEnableSimulator = onEnableSimulator
            )
        }

        // 2. Dry-Run Fault Lockout Banner
        AnimatedVisibility(
            visible = uiState.hasDryRunFault,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            DryRunLockoutBanner(
                dryRunSec = telemetry.dryRunSec,
                flowLpm = telemetry.flowLPM,
                enabled = !isOffline && !isAnyPending,
                isPending = uiState.pendingCommand == ScadaCommand.RESET,
                onResetClick = { onDispatchCommand(ScadaCommand.RESET) }
            )
        }

        // 3. Probe Wiring Fault Banner (with 2-step hardware recovery awareness)
        AnimatedVisibility(
            visible = uiState.hasProbeFault,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            val probesPhysicallyValid = !telemetry.probes.hasImpossibleWiringFault(uiState.useFiveProbes)
            ProbeWiringFaultBanner(
                conflictSummary = if (probesPhysicallyValid) {
                    "Valid probe readings restored — tap RESET to clear fault latch."
                } else {
                    telemetry.probes.conflictingSummary(uiState.useFiveProbes)
                },
                readyForReset = probesPhysicallyValid
            )
        }

        // 4. Live Dry-Run Countdown Banner (1..59s)
        AnimatedVisibility(
            visible = !uiState.hasDryRunFault && telemetry.pump && telemetry.dryRunSec in 1..59,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WarningAmber.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .border(1.dp, WarningAmber.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("dry_run_countdown_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "No Flow Countdown",
                    tint = WarningAmber,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "NO FLOW DETECTED — Dry-Run trip in ${60 - telemetry.dryRunSec}s (${telemetry.dryRunSec}/60s)",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = WarningAmber
                )
            }
        }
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
    val reconnectInteraction = remember { MutableInteractionSource() }
    val simInteraction = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ErrorRed.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
            .border(1.25.dp, ErrorRed.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("offline_watchdog_banner"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "ESP32 OFFLINE · EDGE SAFETY ACTIVE",
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ErrorRed
                )
                val staleText = if (watchdogState.staleSeconds > 0L) {
                    "No telemetry for ${watchdogState.staleSeconds}s · Core 1 running autonomously"
                } else {
                    "Awaiting heartbeat from ws://$endpoint · Remote controls locked"
                }
                Text(
                    text = staleText,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal,
                    color = TextPrimary.copy(alpha = 0.88f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onReconnect,
                interactionSource = reconnectInteraction,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .tactilePressScale(reconnectInteraction)
                    .testTag("btn_reconnect_watchdog"),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ErrorRed.copy(alpha = 0.24f),
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Reconnect", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (watchdogState.simulatedOffline) "RESTORE WI-FI" else "RECONNECT",
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 11.sp
                )
            }

            if (!simulationMode) {
                Button(
                    onClick = onEnableSimulator,
                    interactionSource = simInteraction,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .tactilePressScale(simInteraction)
                        .testTag("btn_quick_simulator"),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan.copy(alpha = 0.2f),
                        contentColor = ElectricCyan
                    )
                ) {
                    Icon(Icons.Default.Science, contentDescription = "Use Simulator", modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "USE SIMULATOR",
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 11.sp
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
    val resetInteraction = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ErrorRed.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
            .border(1.5.dp, ErrorRed, RoundedCornerShape(16.dp))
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "STATE_DRY_RUN_FAULT · PUMP LOCKED OUT",
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ErrorRed
                )
                Text(
                    text = "Pump ran ${dryRunSec.coerceAtLeast(60)}s with flow ${"%.1f".format(flowLpm)} L/min (<0.1 L/min). Inspect intake line, then tap RESET.",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal,
                    color = TextPrimary.copy(alpha = 0.92f)
                )
            }
        }

        Button(
            onClick = onResetClick,
            enabled = enabled,
            interactionSource = resetInteraction,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .tactilePressScale(resetInteraction)
                .testTag("btn_dry_run_reset"),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White,
                contentColor = ErrorRed,
                disabledContainerColor = Color.White.copy(alpha = 0.25f),
                disabledContentColor = ErrorRed.copy(alpha = 0.5f)
            )
        ) {
            if (isPending) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ErrorRed)
            } else {
                Icon(Icons.Default.Refresh, contentDescription = "Reset Dry-Run Fault", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "RESET DRY-RUN FAULT & SILENCE ALARM",
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun ProbeWiringFaultBanner(
    conflictSummary: String,
    readyForReset: Boolean
) {
    val accent = if (readyForReset) WarningAmber else ErrorRed
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(accent.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
            .border(1.25.dp, accent, RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("probe_wiring_fault_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.SensorsOff,
            contentDescription = "Probe Wiring Fault",
            tint = accent,
            modifier = Modifier.size(24.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (readyForReset) {
                    "PROBE_WIRING_FAULT · READY FOR RESET"
                } else {
                    "PROBE_WIRING_FAULT · ALL ACTUATORS LOCKED"
                },
                style = MaterialTheme.typography.labelLarge,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                color = accent
            )
            Text(
                text = if (readyForReset) {
                    conflictSummary
                } else {
                    "Impossible level detected: $conflictSummary. Inspect probe electrodes before tapping RESET."
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary.copy(alpha = 0.9f)
            )
        }
    }
}
