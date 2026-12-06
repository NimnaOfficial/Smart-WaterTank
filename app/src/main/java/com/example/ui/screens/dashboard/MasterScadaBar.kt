package com.example.ui.screens.dashboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.ScadaCommand
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.OledHairline
import com.example.ui.theme.OledHairlineStrong
import com.example.ui.theme.OledTileLocked
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.DashboardUiState

/**
 * Master SCADA mode selector (AUTO / OVERRIDE / RESET) with tactile press scaling and scoped loading spinners.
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

    GlassmorphicCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MASTER SCADA MODE",
                    style = MaterialTheme.typography.labelMedium,
                    color = AccentBlue
                )
                Text(
                    text = if (isOffline) "OFFLINE · LOCKED" else "CORE 1 READY",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isOffline) ErrorRed else SuccessGreen
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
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
}

/**
 * Fitts's Law Sticky Bottom Safety Dock:
 * Always pinned in the thumb zone directly above the bottom navigation bar so the emergency
 * STOP ALL kill switch is reachable in <200ms regardless of vertical scroll position.
 */
@Composable
fun StickyStopAllDock(
    isOffline: Boolean,
    isStopAllPending: Boolean,
    onStopAllClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(OledCanvas)
            .testTag("sticky_stop_all_dock")
    ) {
        HorizontalDivider(thickness = 1.dp, color = OledHairlineStrong)
        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onStopAllClick()
            },
            enabled = !isOffline && !isStopAllPending,
            interactionSource = interactionSource,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .heightIn(min = 52.dp)
                .tactilePressScale(interactionSource, pressedScale = 0.97f)
                .testTag("btn_stop_all"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ErrorRed,
                contentColor = Color.White,
                disabledContainerColor = ErrorRed.copy(alpha = 0.22f),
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
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isOffline) "STOP ALL · ESP32 OFFLINE" else "STOP ALL  ·  EMERGENCY KILL SWITCH",
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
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
    val borderColor by animateColorAsState(
        targetValue = if (selected) color else OledHairline,
        animationSpec = tween(300),
        label = "modeBorder_$text"
    )
    val containerColor by animateColorAsState(
        targetValue = if (selected) color.copy(alpha = 0.2f) else color.copy(alpha = 0.08f),
        animationSpec = tween(300),
        label = "modeContainer_$text"
    )

    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .tactilePressScale(interactionSource)
            .border(
                width = if (selected) 1.25.dp else 1.dp,
                color = if (enabled || selected) borderColor else OledHairline,
                shape = RoundedCornerShape(14.dp)
            ),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = color,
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
                maxLines = 1
            )
        }
    }
}
