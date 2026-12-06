package com.example.ui.screens.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SensorsOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.ScadaCommand
import com.example.data.models.TransportMode
import com.example.data.models.WatchdogState
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.DashboardUiState

/**
 * 3.0 Pure-Black Borderless Safety Alert Stack:
 * - Zero box borders; urgent alerts glow via soft draw-phase radial washes directly on #000000
 * - Full-pill high-contrast action buttons preserve immediate recovery & auth clarity
 */
@Composable
fun SafetyBannerStack(
    uiState: DashboardUiState,
    onDispatchCommand: (String) -> Unit,
    onReconnect: () -> Unit,
    onEnableSimulator: () -> Unit,
    onGoogleSignIn: () -> Unit = {},
    onSwitchToLocalLan: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val telemetry = uiState.telemetry
    val isOffline = uiState.watchdog.isOffline
    val isAnyPending = uiState.pendingCommand != null

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 0. Selective Google Sign-In Gate Banner (ONLY shown in Firebase Cloud mode when signed out)
        AnimatedVisibility(
            visible = uiState.cloudAuthRequired,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            CloudAuthRequiredBanner(
                deviceId = uiState.appConfig.deviceId,
                isAuthLoading = uiState.isAuthLoading,
                onGoogleSignIn = onGoogleSignIn,
                onSwitchToLocalLan = onSwitchToLocalLan,
                onEnableSimulator = onEnableSimulator
            )
        }

        // 1. Offline Watchdog Banner
        AnimatedVisibility(
            visible = isOffline && !uiState.cloudAuthRequired,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            OfflineWatchdogBanner(
                watchdogState = uiState.watchdog,
                transportMode = uiState.transportMode,
                deviceId = uiState.appConfig.deviceId,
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
                enabled = !isOffline && !isAnyPending && !uiState.cloudAuthRequired,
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
                    .ambientAlertGlow(WarningAmber, alpha = 0.16f)
                    .padding(vertical = 8.dp)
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

private fun Modifier.ambientAlertGlow(color: Color, alpha: Float = 0.16f): Modifier =
    this.drawBehind {
        val radius = maxOf(size.width, size.height) * 0.68f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    color.copy(alpha = alpha),
                    color.copy(alpha = alpha * 0.3f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.15f, size.height * 0.35f),
                radius = radius.coerceAtLeast(1f)
            ),
            radius = radius,
            center = Offset(size.width * 0.15f, size.height * 0.35f)
        )
    }

@Composable
private fun CloudAuthRequiredBanner(
    deviceId: String,
    isAuthLoading: Boolean,
    onGoogleSignIn: () -> Unit,
    onSwitchToLocalLan: () -> Unit,
    onEnableSimulator: () -> Unit
) {
    val signInInteraction = remember { MutableInteractionSource() }
    val lanInteraction = remember { MutableInteractionSource() }
    val simInteraction = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .ambientAlertGlow(AccentBlue, alpha = 0.18f)
            .padding(vertical = 6.dp)
            .testTag("cloud_auth_required_banner"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = "Google Sign-In Required",
                tint = ElectricCyan,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "FIREBASE CLOUD · SIGN IN REQUIRED",
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ElectricCyan
                )
                Text(
                    text = "Sign in with Google to claim & control devices/$deviceId over the internet. Local LAN & Simulator remain open offline.",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    color = TextPrimary.copy(alpha = 0.88f)
                )
            }
        }

        Button(
            onClick = onGoogleSignIn,
            enabled = !isAuthLoading,
            interactionSource = signInInteraction,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .tactilePressScale(signInInteraction)
                .testTag("btn_banner_google_signin"),
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentBlue,
                contentColor = Color.White
            )
        ) {
            if (isAuthLoading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                Spacer(Modifier.width(8.dp))
                Text("Signing in...", style = MaterialTheme.typography.labelLarge)
            } else {
                Icon(Icons.AutoMirrored.Filled.Login, contentDescription = "Sign in with Google", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sign in with Google", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onSwitchToLocalLan,
                interactionSource = lanInteraction,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .tactilePressScale(lanInteraction)
                    .testTag("btn_fallback_local_lan"),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WarningAmber.copy(alpha = 0.16f),
                    contentColor = WarningAmber
                )
            ) {
                Icon(Icons.Default.Wifi, contentDescription = "Switch to Local LAN", modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("LOCAL LAN", style = MaterialTheme.typography.labelMedium, fontSize = 11.sp)
            }

            Button(
                onClick = onEnableSimulator,
                interactionSource = simInteraction,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .tactilePressScale(simInteraction)
                    .testTag("btn_fallback_simulator"),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan.copy(alpha = 0.16f),
                    contentColor = ElectricCyan
                )
            ) {
                Icon(Icons.Default.Science, contentDescription = "Use Simulator", modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("SIMULATOR", style = MaterialTheme.typography.labelMedium, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun OfflineWatchdogBanner(
    watchdogState: WatchdogState,
    transportMode: TransportMode,
    deviceId: String,
    endpoint: String,
    simulationMode: Boolean,
    onReconnect: () -> Unit,
    onEnableSimulator: () -> Unit
) {
    val reconnectInteraction = remember { MutableInteractionSource() }
    val simInteraction = remember { MutableInteractionSource() }
    val isCloud = transportMode == TransportMode.FIREBASE_CLOUD

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .ambientAlertGlow(ErrorRed, alpha = 0.18f)
            .padding(vertical = 6.dp)
            .testTag("offline_watchdog_banner"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isCloud) Icons.Default.CloudOff else Icons.Default.WifiOff,
                contentDescription = "ESP32 Offline",
                tint = ErrorRed,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "ESP32 OFFLINE · EDGE SAFETY ACTIVE",
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ErrorRed
                )
                val staleText = when {
                    watchdogState.staleSeconds > 0L ->
                        "No telemetry for ${watchdogState.staleSeconds}s · Core 1 running autonomously"
                    isCloud ->
                        "Waiting for ESP32 5s heartbeat on devices/$deviceId/live/telemetry · Controls locked"
                    else ->
                        "Awaiting heartbeat from ws://$endpoint · Remote controls locked"
                }
                Text(
                    text = staleText,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    color = TextPrimary.copy(alpha = 0.88f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onReconnect,
                interactionSource = reconnectInteraction,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .tactilePressScale(reconnectInteraction)
                    .testTag("btn_reconnect_watchdog"),
                shape = RoundedCornerShape(999.dp),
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
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan.copy(alpha = 0.16f),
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
            .ambientAlertGlow(ErrorRed, alpha = 0.22f)
            .padding(vertical = 6.dp)
            .testTag("dry_run_lockout_banner"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
                    fontSize = 12.sp,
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
            shape = RoundedCornerShape(999.dp),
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
            .ambientAlertGlow(accent, alpha = 0.18f)
            .padding(vertical = 8.dp)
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
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
