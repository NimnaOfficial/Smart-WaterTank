package com.example.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.PendingControlKey
import com.example.data.models.RelayChannel
import com.example.data.models.SystemMode
import com.example.ui.components.GlassmorphicCard
import com.example.ui.theme.BloodRed
import com.example.ui.theme.BloodRedDark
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

/**
 * 4-Channel Active-LOW Relay Deck & Hardware-Safe Interlocks:
 * - IN1 (GPIO 26): Inlet Valve
 * - IN2 (GPIO 27): Outlet Valve
 * - IN3 (GPIO 4):  12V Water Pump
 * - IN4 (GPIO 15): Aux / Spare Relay (customizable label)
 */
@Composable
fun ControlsScreen(
    uiState: DashboardUiState,
    highlightedFaultCode: String? = null,
    onSetMode: (SystemMode) -> Unit,
    onToggleRelay: (RelayChannel, Boolean) -> Unit,
    onEmergencyStop: () -> Unit,
    onResetFault: () -> Unit,
    onUpdateAuxLabel: (String) -> Unit
) {
    val telemetry = uiState.telemetry
    var showRenameAuxDialog by remember { mutableStateOf(false) }
    var auxDraft by remember(uiState.appConfig.auxRelayLabel) {
        mutableStateOf(uiState.appConfig.auxRelayLabel)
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
            // 1. AUTO / MANUAL Mode Selector with Hardware-Safe Lock Pill
            item(key = "controls_mode_card") {
                val isSyncingAuto = uiState.pendingControl == PendingControlKey.MODE_AUTO
                val isSyncingManual = uiState.pendingControl == PendingControlKey.MODE_MANUAL
                val canSwitchMode = !uiState.watchdog.isOffline &&
                    uiState.pendingControl == null &&
                    !telemetry.isSafeLock &&
                    !uiState.activeFault.active

                GlassmorphicCard(
                    accentGlow = if (telemetry.mode == SystemMode.MANUAL) WarningAmber else LuminousCyan
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "ACTUATOR MODE & INTERLOCKS",
                                style = MaterialTheme.typography.labelLarge,
                                color = LuminousCyan,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = "4-Channel Active-LOW Relay Module",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianGlassStrong)
                            .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ModeOptionButton(
                            label = "AUTO",
                            selected = telemetry.mode == SystemMode.AUTO,
                            syncing = isSyncingAuto,
                            enabled = canSwitchMode && telemetry.mode != SystemMode.AUTO,
                            accent = LuminousCyan,
                            testTagName = "controls_mode_auto",
                            onClick = { onSetMode(SystemMode.AUTO) },
                            modifier = Modifier.weight(1f)
                        )
                        ModeOptionButton(
                            label = "MANUAL",
                            selected = telemetry.mode == SystemMode.MANUAL,
                            syncing = isSyncingManual,
                            enabled = canSwitchMode && telemetry.mode != SystemMode.MANUAL,
                            accent = WarningAmber,
                            testTagName = "controls_mode_manual",
                            onClick = { onSetMode(SystemMode.MANUAL) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Mandatory lock pill when in AUTO or Offline
                    if (uiState.watchdog.isOffline || telemetry.mode != SystemMode.MANUAL) {
                        Spacer(modifier = Modifier.height(10.dp))
                        val pillTint = if (uiState.watchdog.isOffline) BloodRed else WarningAmber
                        val pillText = when {
                            uiState.watchdog.isOffline -> "Hardware Offline — relay switches locked"
                            telemetry.mode == SystemMode.SAFE_LOCK -> "Safe Lock active — reset fault below to restore"
                            else -> "Switch to MANUAL to override"
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = pillTint.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, pillTint.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("manual_lock_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = pillTint, modifier = Modifier.size(14.dp))
                                Text(
                                    text = pillText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = pillTint,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // 2. Explicit Reset Fault Lockout Card
            if (uiState.activeFault.active || telemetry.isSafeLock) {
                item(key = "controls_reset_fault") {
                    val isResetting = uiState.pendingControl == PendingControlKey.RESET_FAULT
                    val isDeepLinked = highlightedFaultCode != null &&
                        (highlightedFaultCode.equals(uiState.activeFault.code.wireName, ignoreCase = true) ||
                            highlightedFaultCode.equals("DRY_RUN_FAULT", ignoreCase = true))
                    GlassmorphicCard(
                        accentGlow = BloodRed,
                        borderColor = if (isDeepLinked) BloodRed else BloodRed.copy(alpha = 0.7f)
                    ) {
                        if (isDeepLinked) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = BloodRed.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, BloodRed)
                            ) {
                                Text(
                                    text = "LINKED FROM SAFETY ALERT • ${highlightedFaultCode.orEmpty()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = "Fault", tint = BloodRed, modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = uiState.activeFault.code.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = uiState.activeFault.displayMessage(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = onResetFault,
                            enabled = !uiState.watchdog.isOffline && !isResetting,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BloodRed,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("controls_reset_fault_button")
                        ) {
                            if (isResetting) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("SYNCING RESET...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Reset Fault Lockout", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // 3. 4-Channel Relay Deck
            item(key = "relay_in1") {
                RelayChannelCard(
                    channel = RelayChannel.IN_VALVE,
                    title = "Inlet Valve",
                    subtitle = if (uiState.isProMode) "Active-LOW · Solenoid Intake" else "Controls incoming water supply",
                    isOn = telemetry.relays.inValve,
                    isSyncing = uiState.pendingControl == PendingControlKey.IN_VALVE,
                    enabled = uiState.isManualUnlocked && uiState.pendingControl == null && !uiState.isInletCloseBlocked,
                    interlockBadge = if (uiState.isInletCloseBlocked) "Dead-Head Guard: Stop Pump (IN3) first" else null,
                    accent = LuminousCyan,
                    onToggle = { onToggleRelay(RelayChannel.IN_VALVE, it) }
                )
            }

            item(key = "relay_in2") {
                RelayChannelCard(
                    channel = RelayChannel.OUT_VALVE,
                    title = "Outlet Valve",
                    subtitle = if (uiState.isProMode) "Active-LOW · Distribution Line" else "Controls water distribution output",
                    isOn = telemetry.relays.outValve,
                    isSyncing = uiState.pendingControl == PendingControlKey.OUT_VALVE,
                    enabled = uiState.isManualUnlocked && uiState.pendingControl == null,
                    interlockBadge = null,
                    accent = SuccessGreen,
                    onToggle = { onToggleRelay(RelayChannel.OUT_VALVE, it) }
                )
            }

            item(key = "relay_in3") {
                val pumpOnBlocked = !telemetry.relays.pump && uiState.isPumpBlockedReason != null
                RelayChannelCard(
                    channel = RelayChannel.PUMP,
                    title = "12V Water Pump",
                    subtitle = if (telemetry.relays.pump) {
                        "Running · ${"%.1f".format(telemetry.flowRateLpm)} L/min live flow"
                    } else if (uiState.isProMode) {
                        "Active-LOW · Dry-Run & 98% Overflow Guard"
                    } else {
                        "High-pressure fill pump"
                    },
                    isOn = telemetry.relays.pump,
                    isSyncing = uiState.pendingControl == PendingControlKey.PUMP,
                    enabled = uiState.isManualUnlocked && uiState.pendingControl == null && !pumpOnBlocked,
                    interlockBadge = uiState.isPumpBlockedReason,
                    accent = LuminousCyan,
                    onToggle = { onToggleRelay(RelayChannel.PUMP, it) }
                )
            }

            item(key = "relay_in4") {
                RelayChannelCard(
                    channel = RelayChannel.AUX,
                    title = uiState.appConfig.auxRelayLabel,
                    subtitle = if (uiState.isProMode) "Active-LOW · Programmable Aux Relay" else "Spare / auxiliary channel",
                    isOn = telemetry.relays.aux,
                    isSyncing = uiState.pendingControl == PendingControlKey.AUX,
                    enabled = uiState.isManualUnlocked && uiState.pendingControl == null,
                    interlockBadge = null,
                    accent = ProPurple,
                    onToggle = { onToggleRelay(RelayChannel.AUX, it) },
                    trailingAction = {
                        IconButton(
                            onClick = {
                                auxDraft = uiState.appConfig.auxRelayLabel
                                showRenameAuxDialog = true
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("edit_aux_label_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Rename Aux Relay",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                )
            }

            // 4. Persistent 1-Tap Emergency Stop
            item(key = "controls_emergency_stop") {
                EmergencyStopBar(
                    isSyncing = uiState.pendingControl == PendingControlKey.EMERGENCY_STOP,
                    onEmergencyStop = onEmergencyStop,
                    testTagName = "controls_emergency_stop_button"
                )
            }

            item(key = "controls_bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showRenameAuxDialog) {
        AlertDialog(
            onDismissRequest = { showRenameAuxDialog = false },
            containerColor = ObsidianGlassStrong,
            title = { Text("Rename IN4 (GPIO 15) Relay", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = auxDraft,
                    onValueChange = { if (it.length <= 24) auxDraft = it },
                    label = { Text("Custom Relay Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateAuxLabel(auxDraft)
                        showRenameAuxDialog = false
                    }
                ) {
                    Text("Save", color = LuminousCyan, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameAuxDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun ModeOptionButton(
    label: String,
    selected: Boolean,
    syncing: Boolean,
    enabled: Boolean,
    accent: Color,
    testTagName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTagName),
        contentAlignment = Alignment.Center
    ) {
        if (syncing) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = accent)
                Text("SYNCING...", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Text(
                text = label,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else TextSecondary
            )
        }
    }
}

@Composable
private fun RelayChannelCard(
    channel: RelayChannel,
    title: String,
    subtitle: String,
    isOn: Boolean,
    isSyncing: Boolean,
    enabled: Boolean,
    interlockBadge: String?,
    accent: Color,
    onToggle: (Boolean) -> Unit,
    trailingAction: (@Composable () -> Unit)? = null
) {
    GlassmorphicCard(
        accentGlow = if (isOn) accent else null,
        borderColor = if (isOn) accent.copy(alpha = 0.45f) else GlassBorder
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (isOn) accent else TextMuted.copy(alpha = 0.4f))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = ObsidianGlassStrong,
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Text(
                            text = "${channel.channelLabel} · ${channel.gpioLabel}",
                            fontSize = 10.sp,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (isSyncing) "SYNCING WITH ESP32..." else subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSyncing) WarningAmber else TextSecondary
                )
            }

            if (trailingAction != null) {
                trailingAction()
            }

            if (isSyncing) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .size(22.dp),
                    strokeWidth = 2.2.dp,
                    color = WarningAmber
                )
            } else {
                Switch(
                    checked = isOn,
                    onCheckedChange = onToggle,
                    enabled = enabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = OledCanvas,
                        checkedTrackColor = accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = ObsidianGlassStrong
                    ),
                    modifier = Modifier.testTag("relay_switch_${channel.id}")
                )
            }
        }

        if (!interlockBadge.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = BloodRedDark.copy(alpha = 0.32f),
                border = BorderStroke(1.dp, BloodRed.copy(alpha = 0.55f))
            ) {
                Text(
                    text = interlockBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = BloodRed,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}
