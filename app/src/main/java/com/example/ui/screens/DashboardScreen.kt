package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ActivityLog
import com.example.data.models.FaultCode
import com.example.data.models.FsmState
import com.example.data.models.PendingControlKey
import com.example.data.models.SmartAdvisorTone
import com.example.data.models.SmartQuickAction
import com.example.data.models.SystemMode
import com.example.ui.components.Esp32PairingHealthCard
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.HydraulicFlowDiagram
import com.example.ui.components.WaterTankVisualizer
import com.example.ui.theme.BloodRed
import com.example.ui.theme.BloodRedDark
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.ObsidianGlassSubtle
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
fun DashboardScreen(
    uiState: DashboardUiState,
    activityLogs: List<ActivityLog>,
    onSetMode: (SystemMode) -> Unit,
    onStartFill: () -> Unit,
    onEmergencyStop: () -> Unit,
    onSmartAction: (SmartQuickAction) -> Unit,
    onOpenControls: () -> Unit,
    onOpenCalibration: () -> Unit,
    onSwitchToLan: (String) -> Unit
) {
    val telemetry = uiState.telemetry
    val isFilling = telemetry.fsmState == FsmState.FILLING || telemetry.relays.pump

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
            if (!uiState.isProMode) {
                // === SIMPLE MODE (CLEAN, MODERN, DAILY HOME USE) ===
                item(key = "simple_hero_tank") {
                    WaterTankVisualizer(
                        levelPercent = telemetry.smoothedLevelPercent,
                        volumeLiters = telemetry.volumeLiters,
                        calibration = uiState.calibration,
                        isFilling = isFilling,
                        isFault = uiState.activeFault.active,
                        isOffline = uiState.watchdog.isOffline,
                        etaLabel = uiState.smartAdvisor.etaLabel,
                        height = 246.dp,
                        modifier = Modifier.testTag("hero_water_tank")
                    )
                }

                item(key = "simple_smart_advisor") {
                    SmartStatusCard(
                        uiState = uiState,
                        onSmartAction = onSmartAction
                    )
                }

                item(key = "simple_mode_toggle") {
                    AutoManualToggleCard(
                        currentMode = telemetry.mode,
                        pendingControl = uiState.pendingControl,
                        isOffline = uiState.watchdog.isOffline,
                        isFaultLocked = telemetry.isSafeLock || uiState.activeFault.active,
                        onSetMode = onSetMode
                    )
                }

                item(key = "simple_quick_actions") {
                    SimpleQuickActionsCard(
                        uiState = uiState,
                        onStartFill = onStartFill,
                        onEmergencyStop = onEmergencyStop,
                        onOpenControls = onOpenControls
                    )
                }

                item(key = "simple_flow_strip") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MiniMetricGlassTile(
                            label = "FLOW RATE",
                            value = "${"%.1f".format(telemetry.flowRateLpm)} L/m",
                            accent = LuminousCyan,
                            modifier = Modifier.weight(1f)
                        )
                        MiniMetricGlassTile(
                            label = "SESSION",
                            value = "${"%.1f".format(telemetry.sessionLiters)} L",
                            accent = ProPurple,
                            modifier = Modifier.weight(1f)
                        )
                        MiniMetricGlassTile(
                            label = "DAILY",
                            value = "${"%.0f".format(telemetry.dailyTotalLiters)} L",
                            accent = SuccessGreen,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                // === PRO MODE (FULL SCADA ENGINEERING VIEW) ===
                item(key = "pro_tank_gauge") {
                    WaterTankVisualizer(
                        levelPercent = telemetry.smoothedLevelPercent,
                        volumeLiters = telemetry.volumeLiters,
                        calibration = uiState.calibration,
                        isFilling = isFilling,
                        isFault = uiState.activeFault.active,
                        isOffline = uiState.watchdog.isOffline,
                        etaLabel = uiState.smartAdvisor.etaLabel,
                        height = 192.dp,
                        modifier = Modifier.testTag("pro_water_tank")
                    )
                }

                item(key = "pro_hydraulic_schematic") {
                    HydraulicFlowDiagram(
                        telemetry = telemetry,
                        isFault = uiState.activeFault.active
                    )
                }

                item(key = "pro_ultrasonic_card") {
                    UltrasonicEngineeringCard(
                        uiState = uiState,
                        onOpenCalibration = onOpenCalibration
                    )
                }

                item(key = "pro_flow_dryrun_card") {
                    FlowAndDryRunCard(uiState = uiState)
                }

                item(key = "pro_pairing_health_card") {
                    Esp32PairingHealthCard(
                        uiState = uiState,
                        onSwitchToLan = onSwitchToLan
                    )
                }

                item(key = "pro_esp32_system_card") {
                    Esp32SystemStripCard(uiState = uiState)
                }

                item(key = "pro_mini_console") {
                    ProMiniEventConsole(logs = activityLogs.take(5))
                }

                item(key = "pro_estop") {
                    EmergencyStopBar(
                        isSyncing = uiState.pendingControl == PendingControlKey.EMERGENCY_STOP,
                        onEmergencyStop = onEmergencyStop
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun SmartStatusCard(
    uiState: DashboardUiState,
    onSmartAction: (SmartQuickAction) -> Unit
) {
    val advisor = uiState.smartAdvisor
    val accent = when (advisor.tone) {
        SmartAdvisorTone.HEALTHY -> SuccessGreen
        SmartAdvisorTone.ACTIVE -> LuminousCyan
        SmartAdvisorTone.ATTENTION -> WarningAmber
        SmartAdvisorTone.CRITICAL -> BloodRed
    }

    GlassmorphicCard(
        accentGlow = accent,
        borderColor = if (advisor.tone == SmartAdvisorTone.CRITICAL) BloodRed.copy(alpha = 0.55f) else GlassBorder
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accent.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
            ) {
                Text(
                    text = advisor.statusPill,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Text(
                text = "MODE: ${uiState.telemetry.mode.label.uppercase()}",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = advisor.headline,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = advisor.explanation,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )

        if (advisor.primaryAction != null || advisor.secondaryAction != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                advisor.primaryAction?.let { action ->
                    val isDanger = action == SmartQuickAction.EMERGENCY_STOP
                    Button(
                        onClick = { onSmartAction(action) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isDanger) BloodRedDark else LuminousCyan,
                            contentColor = if (isDanger) Color.White else OledCanvas
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("advisor_primary_action")
                    ) {
                        Text(
                            text = action.label,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                advisor.secondaryAction?.let { action ->
                    OutlinedButton(
                        onClick = { onSmartAction(action) },
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("advisor_secondary_action")
                    ) {
                        Text(
                            text = action.label,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoManualToggleCard(
    currentMode: SystemMode,
    pendingControl: PendingControlKey?,
    isOffline: Boolean,
    isFaultLocked: Boolean,
    onSetMode: (SystemMode) -> Unit
) {
    val isSyncingAuto = pendingControl == PendingControlKey.MODE_AUTO
    val isSyncingManual = pendingControl == PendingControlKey.MODE_MANUAL
    val enabled = !isOffline && !isFaultLocked && pendingControl == null

    val autoBg by animateColorAsState(
        targetValue = if (currentMode == SystemMode.AUTO) LuminousCyan.copy(alpha = 0.22f) else Color.Transparent,
        animationSpec = tween(200),
        label = "autoModeBg"
    )
    val manualBg by animateColorAsState(
        targetValue = if (currentMode == SystemMode.MANUAL) WarningAmber.copy(alpha = 0.22f) else Color.Transparent,
        animationSpec = tween(200),
        label = "manualModeBg"
    )

    GlassmorphicCard(contentPadding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CONTROLLER MODE",
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary,
                letterSpacing = 0.8.sp
            )
            Text(
                text = if (isSyncingAuto || isSyncingManual) "SYNCING..." else currentMode.wireName,
                style = MaterialTheme.typography.labelSmall,
                color = if (isSyncingAuto || isSyncingManual) WarningAmber else LuminousCyan,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianGlassStrong)
                .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(autoBg)
                    .clickable(enabled = enabled && currentMode != SystemMode.AUTO) {
                        onSetMode(SystemMode.AUTO)
                    }
                    .testTag("dashboard_mode_auto"),
                contentAlignment = Alignment.Center
            ) {
                if (isSyncingAuto) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = LuminousCyan)
                        Text("SYNCING...", color = LuminousCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                } else {
                    Text(
                        text = "AUTO",
                        fontWeight = FontWeight.Bold,
                        color = if (currentMode == SystemMode.AUTO) LuminousCyan else TextSecondary
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(manualBg)
                    .clickable(enabled = enabled && currentMode != SystemMode.MANUAL) {
                        onSetMode(SystemMode.MANUAL)
                    }
                    .testTag("dashboard_mode_manual"),
                contentAlignment = Alignment.Center
            ) {
                if (isSyncingManual) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = WarningAmber)
                        Text("SYNCING...", color = WarningAmber, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                } else {
                    Text(
                        text = "MANUAL",
                        fontWeight = FontWeight.Bold,
                        color = if (currentMode == SystemMode.MANUAL) WarningAmber else TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun SimpleQuickActionsCard(
    uiState: DashboardUiState,
    onStartFill: () -> Unit,
    onEmergencyStop: () -> Unit,
    onOpenControls: () -> Unit
) {
    val canStartFill = !uiState.watchdog.isOffline &&
        !uiState.activeFault.active &&
        uiState.telemetry.levelPercent < 98f &&
        uiState.pendingControl == null

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onStartFill,
                enabled = canStartFill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LuminousCyan,
                    contentColor = OledCanvas,
                    disabledContainerColor = ObsidianGlassStrong,
                    disabledContentColor = TextMuted
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .testTag("quick_start_fill_button")
            ) {
                Icon(Icons.Default.WaterDrop, contentDescription = "Start Fill", modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Start Fill", fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = onOpenControls,
                border = BorderStroke(1.dp, GlassBorder),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .testTag("open_relays_button")
            ) {
                Icon(Icons.Default.Tune, contentDescription = "Relays", tint = TextPrimary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Relays", color = TextPrimary, fontWeight = FontWeight.SemiBold)
            }
        }

        EmergencyStopBar(
            isSyncing = uiState.pendingControl == PendingControlKey.EMERGENCY_STOP,
            onEmergencyStop = onEmergencyStop
        )
    }
}

@Composable
fun EmergencyStopBar(
    isSyncing: Boolean,
    onEmergencyStop: () -> Unit,
    testTagName: String = "emergency_stop_button"
) {
    Button(
        onClick = onEmergencyStop,
        enabled = !isSyncing,
        colors = ButtonDefaults.buttonColors(
            containerColor = BloodRedDark,
            contentColor = Color.White,
            disabledContainerColor = BloodRedDark.copy(alpha = 0.6f),
            disabledContentColor = Color.White
        ),
        border = BorderStroke(1.dp, BloodRed),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .testTag(testTagName)
    ) {
        if (isSyncing) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
            Spacer(modifier = Modifier.width(10.dp))
            Text("SENDING EMERGENCY STOP...", fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp)
        } else {
            Icon(Icons.Default.PowerSettingsNew, contentDescription = "Emergency Stop", modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("EMERGENCY STOP (ALL OFF)", fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp)
        }
    }
}

@Composable
private fun UltrasonicEngineeringCard(
    uiState: DashboardUiState,
    onOpenCalibration: () -> Unit
) {
    val tel = uiState.telemetry
    val cal = uiState.calibration
    val clearanceCm = (tel.distanceCm - cal.blindSpotCm).coerceAtLeast(0f)
    val clearanceFrac = (clearanceCm / cal.usableColumnCm).coerceIn(0f, 1f)
    val isBlindSpotFault = uiState.activeFault.active && uiState.activeFault.code == FaultCode.ULTRASONIC_BLIND_SPOT
    val isTimeoutFault = uiState.activeFault.active && uiState.activeFault.code == FaultCode.ULTRASONIC_TIMEOUT

    GlassmorphicCard(accentGlow = if (isBlindSpotFault || isTimeoutFault) BloodRed else LuminousCyan) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "AJ-SR04T ULTRASONIC TELEMETRY",
                style = MaterialTheme.typography.labelLarge,
                color = LuminousCyan,
                letterSpacing = 0.8.sp
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = ProPurple.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, ProPurple.copy(alpha = 0.4f)),
                modifier = Modifier
                    .clickable(onClick = onOpenCalibration)
                    .testTag("pro_calibrate_shortcut")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Build, contentDescription = "Calibrate", tint = ProPurple, modifier = Modifier.size(12.dp))
                    Text("Calibrate", fontSize = 11.sp, color = ProPurple, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MiniMetricGlassTile(
                label = "DISTANCE",
                value = "${"%.1f".format(tel.distanceCm)} cm",
                accent = if (isTimeoutFault || isBlindSpotFault) BloodRed else LuminousCyan,
                modifier = Modifier.weight(1f)
            )
            MiniMetricGlassTile(
                label = "DEPTH",
                value = "${"%.1f".format(tel.waterDepthCm)} cm",
                accent = LuminousCyan,
                modifier = Modifier.weight(1f)
            )
            MiniMetricGlassTile(
                label = "VOLUME",
                value = "${"%.1f".format(tel.volumeLiters)} L",
                accent = SuccessGreen,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Air-Gap Clearance above ${cal.blindSpotCm.toInt()} cm Blind Zone",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Text(
                text = "${"%.1f".format(clearanceCm)} cm",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (clearanceCm < 5f) BloodRed else LuminousCyan
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { clearanceFrac },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = if (clearanceCm < 5f) BloodRed else LuminousCyan,
            trackColor = ObsidianGlassStrong
        )

        if (isBlindSpotFault || isTimeoutFault) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = BloodRedDark.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, BloodRed.copy(alpha = 0.7f))
            ) {
                Text(
                    text = "${uiState.activeFault.code.wireName} · ${uiState.activeFault.displayMessage()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun FlowAndDryRunCard(uiState: DashboardUiState) {
    val tel = uiState.telemetry
    val isDryRunFault = uiState.activeFault.active && uiState.activeFault.code == FaultCode.DRY_RUN_FAULT
    val dryRunColor = when {
        isDryRunFault -> BloodRed
        tel.dryRunElapsedSec > 0 -> WarningAmber
        else -> SuccessGreen
    }
    val dryRunLabel = when {
        isDryRunFault -> "DRY_RUN_FAULT TRIPPED"
        tel.dryRunElapsedSec > 0 -> "LOW FLOW GUARD ${tel.dryRunElapsedSec}s / 5s"
        else -> "DRY-RUN GUARD ARMED (<0.2 L/m >5s)"
    }

    GlassmorphicCard(accentGlow = if (isDryRunFault) BloodRed else ProPurple) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "YF-S201 HALL FLOW (GPIO 13)",
                style = MaterialTheme.typography.labelLarge,
                color = ProPurple,
                letterSpacing = 0.8.sp
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = dryRunColor.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, dryRunColor.copy(alpha = 0.45f))
            ) {
                Text(
                    text = dryRunLabel,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = dryRunColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MiniMetricGlassTile("FLOW RATE", "${"%.2f".format(tel.flowRateLpm)} L/m", LuminousCyan, Modifier.weight(1f))
            MiniMetricGlassTile("SESSION", "${"%.1f".format(tel.sessionLiters)} L", ProPurple, Modifier.weight(1f))
            MiniMetricGlassTile("DAILY TOTAL", "${"%.1f".format(tel.dailyTotalLiters)} L", SuccessGreen, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Esp32SystemStripCard(uiState: DashboardUiState) {
    val sys = uiState.telemetry.system
    val ipDisplay = sys.localIp.ifBlank { uiState.appConfig.serverIp }
    val uptimeFormatted = remember(sys.uptimeSec) {
        val h = sys.uptimeSec / 3600L
        val m = (sys.uptimeSec % 3600L) / 60L
        val s = sys.uptimeSec % 60L
        "%02dh %02dm %02ds".format(h, m, s)
    }

    GlassmorphicCard(accentGlow = ProPurple) {
        Text(
            text = "ESP32 DUAL-CORE FREERTOS DIAGNOSTICS",
            style = MaterialTheme.typography.labelLarge,
            color = ProPurple,
            letterSpacing = 0.8.sp
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MiniMetricGlassTile("CORE 0", "${sys.core0LoadPct}%", LuminousCyan, Modifier.weight(1f))
            MiniMetricGlassTile("CORE 1", "${sys.core1LoadPct}%", ProPurple, Modifier.weight(1f))
            MiniMetricGlassTile("WI-FI RSSI", "${sys.rssiDbm} dBm", SuccessGreen, Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Uptime: $uptimeFormatted", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text("LAN IP: $ipDisplay", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(
                text = if (sys.oledOnline) "OLED: ON" else "HEADLESS",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun ProMiniEventConsole(logs: List<ActivityLog>) {
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    GlassmorphicCard(contentPadding = 14.dp) {
        Text(
            text = "LIVE FSM & EVENT CONSOLE",
            style = MaterialTheme.typography.labelLarge,
            color = TextSecondary,
            letterSpacing = 0.8.sp
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (logs.isEmpty()) {
            Text(
                text = "No events recorded yet.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                logs.forEach { log ->
                    val badgeColor = when (log.type.uppercase()) {
                        "FAULT" -> BloodRed
                        "WARNING" -> WarningAmber
                        "COMMAND" -> LuminousCyan
                        "FSM" -> ProPurple
                        else -> TextSecondary
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = timeFmt.format(Date(log.timestamp)),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = TextMuted
                        )
                        Text(
                            text = "[${log.type}]",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor
                        )
                        Text(
                            text = log.message,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MiniMetricGlassTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = ObsidianGlassSubtle,
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
