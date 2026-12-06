package com.example.ui.screens.dashboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.ScadaCommand
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.OledSoftFill
import com.example.ui.theme.OledTileLocked
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.DashboardUiState

/**
 * 3.0 Borderless Master SCADA Mode selector (AUTO / OVERRIDE / RESET) floating directly on #000000.
 */
@Composable
fun MasterScadaBar(
    uiState: DashboardUiState,
    onDispatchCommand: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val telemetry = uiState.telemetry
    val isOffline = uiState.watchdog.isOffline
    val isAnyPending = uiState.pendingCommand != null
    val isAutoActive = !telemetry.isManualOverrideConfirmed && !uiState.hasDryRunFault

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "MASTER SCADA MODE",
                style = MaterialTheme.typography.labelMedium,
                letterSpacing = 1.2.sp,
                color = TextMuted
            )
            Text(
                text = if (isOffline) "OFFLINE · LOCKED" else "CORE 1 READY",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (isOffline) ErrorRed else SuccessGreen
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ScadaModeButton(
                text = "AUTO",
                icon = Icons.Default.Tune,
                color = if (isAutoActive) SuccessGreen else ElectricCyan,
                selected = isAutoActive,
                enabled = !isOffline && !isAnyPending,
                isPending = uiState.pendingCommand == ScadaCommand.AUTO,
                onClick = { onDispatchCommand(ScadaCommand.AUTO) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("btn_master_auto")
            )

            ScadaModeButton(
                text = "OVERRIDE",
                icon = Icons.Default.Build,
                color = WarningAmber,
                selected = telemetry.isManualOverrideConfirmed,
                enabled = !isOffline && !isAnyPending,
                isPending = uiState.pendingCommand == ScadaCommand.OVERRIDE_ON,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDispatchCommand(ScadaCommand.OVERRIDE_ON)
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("btn_master_override")
            )

            ScadaModeButton(
                text = "RESET",
                icon = Icons.Default.Refresh,
                color = if (uiState.hasDryRunFault || uiState.hasProbeFault || telemetry.alarm) ErrorRed else AccentBlue,
                selected = uiState.hasDryRunFault || uiState.hasProbeFault,
                enabled = !isOffline && !isAnyPending,
                isPending = uiState.pendingCommand == ScadaCommand.RESET,
                onClick = { onDispatchCommand(ScadaCommand.RESET) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("btn_master_reset")
            )
        }
    }
}

/**
 * Fitts's Law Borderless Sticky Bottom Safety Dock:
 * Floats cleanly above the bottom navigation over a soft pitch-black gradient fade (zero dividers).
 */
@Composable
fun StickyStopAllDock(
    isOffline: Boolean,
    isStopAllPending: Boolean,
    onStopAllClick: () -> Unit,
    isProMode: Boolean = true,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        OledCanvas.copy(alpha = 0f),
                        OledCanvas
                    )
                )
            )
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("sticky_stop_all_dock")
    ) {
        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onStopAllClick()
            },
            enabled = !isOffline && !isStopAllPending,
            interactionSource = interactionSource,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .tactilePressScale(interactionSource, pressedScale = 0.97f)
                .testTag("btn_stop_all"),
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ErrorRed,
                contentColor = Color.White,
                disabledContainerColor = ErrorRed.copy(alpha = 0.20f),
                disabledContentColor = Color.White.copy(alpha = 0.45f)
            )
        ) {
            if (isStopAllPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.5.dp,
                    color = Color.White
                )
            } else {
                Icon(
                    imageVector = Icons.Default.StopCircle,
                    contentDescription = "Emergency Stop All",
                    modifier = Modifier.size(21.dp)
                )
                Spacer(Modifier.width(8.dp))
                val labelText = when {
                    isOffline && isProMode -> "STOP ALL · ESP32 OFFLINE"
                    isOffline -> "EMERGENCY STOP · OFFLINE"
                    isProMode -> "STOP ALL  ·  EMERGENCY KILL SWITCH"
                    else -> "EMERGENCY STOP  ·  SHUT OFF ALL"
                }
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp
                )
            }
        }
    }
}

@Composable
private fun ScadaModeButton(
    text: String,
    icon: ImageVector,
    color: Color,
    selected: Boolean,
    enabled: Boolean,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val containerColor by animateColorAsState(
        targetValue = if (selected) color.copy(alpha = 0.22f) else OledSoftFill,
        animationSpec = tween(280),
        label = "modeContainer_$text"
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) color else color.copy(alpha = 0.85f),
        animationSpec = tween(280),
        label = "modeLabel_$text"
    )

    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .tactilePressScale(interactionSource),
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = labelColor,
            disabledContainerColor = OledTileLocked,
            disabledContentColor = TextMuted
        )
    ) {
        if (isPending) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = color)
        } else {
            Icon(icon, contentDescription = text, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}
