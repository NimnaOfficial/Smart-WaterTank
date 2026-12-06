package com.example.ui.screens.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.FsmState
import com.example.data.models.ScadaCommand
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledHairline
import com.example.ui.theme.OledTileActive
import com.example.ui.theme.OledTileLocked
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.DashboardUiState

/**
 * 2x2 Tactile Manual Actuator Matrix:
 * - Locked unless STATE_MANUAL_OVERRIDE is confirmed by ESP32 and device is online
 * - Preserves Bidirectional Dead-Head Pump Guard visual locks & amber hints on both IN VALVE and PUMP
 * - Smooth 300ms animateColorAsState glow transitions & zero-recomposition tactilePressScale
 */
@Composable
fun ManualActuatorGrid(
    uiState: DashboardUiState,
    onDispatchCommand: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val telemetry = uiState.telemetry
    val isManualUnlocked = uiState.isManualUnlocked
    val isAnyPending = uiState.pendingCommand != null
    val isPumpOnBlocked = uiState.isPumpOnBlocked
    val isInCloseBlocked = uiState.isInCloseBlocked
    val pendingCommand = uiState.pendingCommand

    GlassmorphicCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ACTUATOR MATRIX",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isManualUnlocked) WarningAmber else TextSecondary
                )
                Row(
                    modifier = Modifier
                        .background(
                            color = if (isManualUnlocked) WarningAmber.copy(alpha = 0.14f) else OledTileLocked,
                            shape = RoundedCornerShape(999.dp)
                        )
                        .border(
                            width = 1.dp,
                            color = if (isManualUnlocked) WarningAmber.copy(alpha = 0.5f) else OledHairline,
                            shape = RoundedCornerShape(999.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (isManualUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                        contentDescription = if (isManualUnlocked) "Manual Unlocked" else "Manual Locked",
                        tint = if (isManualUnlocked) WarningAmber else TextMuted,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (isManualUnlocked) "MANUAL UNLOCKED" else "LOCKED · AUTO",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isManualUnlocked) WarningAmber else TextMuted
                    )
                }
            }

            // Bidirectional Dead-Head Pump Guard Animated Warning Banner
            AnimatedVisibility(
                visible = isPumpOnBlocked || isInCloseBlocked,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                val guardMessage = if (isInCloseBlocked) {
                    "Dead-Head Guard: IN CLOSE is hard-blocked while PUMP is RUNNING. Stop PUMP first."
                } else {
                    "Dead-Head Guard: PUMP ON is hard-blocked while IN VALVE is CLOSED. Open IN VALVE first."
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WarningAmber.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                        .border(1.dp, WarningAmber.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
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
                        text = guardMessage,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = WarningAmber
                    )
                }
            }

            // Critical Low OUT-Valve Lock notice
            AnimatedVisibility(
                visible = telemetry.fsmState == FsmState.STATE_CRITICAL_LOW && !telemetry.outValve,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ErrorRed.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                        .border(1.dp, ErrorRed.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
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
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ErrorRed
                    )
                }
            }

            // Row 1: IN VALVE (GPIO 26) & SUBMERSIBLE PUMP (GPIO 27)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val inNextCmd = if (telemetry.inValve) ScadaCommand.IN_CLOSE else ScadaCommand.IN_OPEN
                val inCanClick = isManualUnlocked && !isAnyPending && !isInCloseBlocked
                ActuatorTile(
                    title = "IN VALVE",
                    gpio = "GPIO 26",
                    stateLabel = when {
                        isInCloseBlocked -> "OPEN · LOCKED"
                        telemetry.inValve -> "OPEN"
                        else -> "CLOSED"
                    },
                    actionLabel = when {
                        isInCloseBlocked -> "STOP PUMP 1ST"
                        telemetry.inValve -> "IN CLOSE"
                        else -> "IN OPEN"
                    },
                    helperHint = if (isInCloseBlocked) "Stop PUMP before closing IN" else null,
                    isActive = telemetry.inValve,
                    activeColor = ElectricCyan,
                    warningState = isInCloseBlocked,
                    icon = Icons.Default.Opacity,
                    enabled = inCanClick,
                    isPending = pendingCommand == ScadaCommand.IN_OPEN || pendingCommand == ScadaCommand.IN_CLOSE,
                    onClick = { onDispatchCommand(inNextCmd) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_actuator_in_valve")
                )

                val pumpNextCmd = if (telemetry.pump) ScadaCommand.PUMP_OFF else ScadaCommand.PUMP_ON
                val pumpCanClick = isManualUnlocked && !isAnyPending && (telemetry.pump || telemetry.inValve)
                ActuatorTile(
                    title = "PUMP",
                    gpio = "GPIO 27",
                    stateLabel = when {
                        telemetry.pump -> "RUNNING"
                        isPumpOnBlocked -> "BLOCKED"
                        else -> "OFF"
                    },
                    actionLabel = when {
                        telemetry.pump -> "PUMP OFF"
                        isPumpOnBlocked -> "OPEN IN 1ST"
                        else -> "PUMP ON"
                    },
                    helperHint = if (isPumpOnBlocked) "Open IN before starting PUMP" else null,
                    isActive = telemetry.pump,
                    activeColor = SuccessGreen,
                    warningState = isPumpOnBlocked,
                    icon = Icons.Default.PowerSettingsNew,
                    enabled = pumpCanClick,
                    isPending = pendingCommand == ScadaCommand.PUMP_ON || pendingCommand == ScadaCommand.PUMP_OFF,
                    onClick = { onDispatchCommand(pumpNextCmd) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_actuator_pump")
                )
            }

            // Row 2: OUT VALVE (GPIO 4) & PIEZO ALARM (GPIO 13)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val outNextCmd = if (telemetry.outValve) ScadaCommand.OUT_CLOSE else ScadaCommand.OUT_OPEN
                val outLockedLow = telemetry.fsmState == FsmState.STATE_CRITICAL_LOW && !telemetry.outValve
                ActuatorTile(
                    title = "OUT VALVE",
                    gpio = "GPIO 4",
                    stateLabel = when {
                        telemetry.outValve -> "OPEN"
                        outLockedLow -> "LOCKED"
                        else -> "CLOSED"
                    },
                    actionLabel = if (telemetry.outValve) "OUT CLOSE" else "OUT OPEN",
                    isActive = telemetry.outValve,
                    activeColor = AccentBlue,
                    warningState = outLockedLow,
                    icon = Icons.Default.WaterDrop,
                    enabled = isManualUnlocked && !isAnyPending,
                    isPending = pendingCommand == ScadaCommand.OUT_OPEN || pendingCommand == ScadaCommand.OUT_CLOSE,
                    onClick = { onDispatchCommand(outNextCmd) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_actuator_out_valve")
                )

                val alarmNextCmd = if (telemetry.alarm) ScadaCommand.ALARM_OFF else ScadaCommand.ALARM_ON
                ActuatorTile(
                    title = "PIEZO ALARM",
                    gpio = "GPIO 13",
                    stateLabel = if (telemetry.alarm) "SOUNDING" else "SILENT",
                    actionLabel = if (telemetry.alarm) "ALARM OFF" else "ALARM ON",
                    isActive = telemetry.alarm,
                    activeColor = ErrorRed,
                    icon = Icons.Default.NotificationsActive,
                    enabled = isManualUnlocked && !isAnyPending,
                    isPending = pendingCommand == ScadaCommand.ALARM_ON || pendingCommand == ScadaCommand.ALARM_OFF,
                    onClick = { onDispatchCommand(alarmNextCmd) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_actuator_alarm")
                )
            }
        }
    }
}

@Composable
private fun ActuatorTile(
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
    warningState: Boolean = false,
    helperHint: String? = null
) {
    val interactionSource = remember { MutableInteractionSource() }

    val badgeColor by animateColorAsState(
        targetValue = when {
            warningState -> WarningAmber
            isActive -> activeColor
            else -> TextMuted
        },
        animationSpec = tween(300),
        label = "tileBadge_$title"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            warningState -> WarningAmber.copy(alpha = 0.72f)
            isActive -> activeColor.copy(alpha = 0.62f)
            else -> OledHairline
        },
        animationSpec = tween(300),
        label = "tileBorder_$title"
    )
    val tileSurface by animateColorAsState(
        targetValue = when {
            isActive -> OledTileActive
            else -> OledTileLocked
        },
        animationSpec = tween(300),
        label = "tileSurface_$title"
    )

    Column(
        modifier = modifier
            .background(color = tileSurface, shape = RoundedCornerShape(14.dp))
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(12.dp),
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
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 10.sp,
                    color = TextSecondary,
                    maxLines = 1
                )
                Text(
                    text = gpio,
                    style = MaterialTheme.typography.labelSmall,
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
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.ExtraBold,
            color = badgeColor
        )

        if (helperHint != null) {
            Text(
                text = helperHint,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = WarningAmber
            )
        }

        Button(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interactionSource,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .tactilePressScale(interactionSource),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = badgeColor.copy(alpha = 0.2f),
                contentColor = badgeColor,
                disabledContainerColor = OledTileLocked,
                disabledContentColor = if (warningState) WarningAmber.copy(alpha = 0.8f) else TextMuted
            )
        ) {
            if (isPending) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = badgeColor)
            } else {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}
