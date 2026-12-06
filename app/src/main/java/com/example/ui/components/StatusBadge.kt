package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.FsmState
import com.example.data.models.LedStatus
import com.example.data.models.WatchdogState
import com.example.network.ConnectionState
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledHairline
import com.example.ui.theme.OledTileLocked
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber

@Composable
fun StatusBadge(
    connectionState: ConnectionState,
    watchdogState: WatchdogState,
    simulationMode: Boolean,
    modifier: Modifier = Modifier
) {
    val (color, label, icon) = when {
        watchdogState.isOffline -> Triple(ErrorRed, "OFFLINE", Icons.Default.WifiOff)
        simulationMode -> Triple(ElectricCyan, "SIM v13.0", Icons.Default.Science)
        connectionState == ConnectionState.CONNECTED -> Triple(SuccessGreen, "LIVE ESP32", Icons.Default.Wifi)
        connectionState == ConnectionState.CONNECTING -> Triple(WarningAmber, "CONNECTING", Icons.Default.Sync)
        else -> Triple(ErrorRed, "OFFLINE", Icons.Default.WifiOff)
    }

    val pulseAlpha = rememberInfiniteTransition(label = "status_pulse").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "status_alpha"
    )

    Row(
        modifier = modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
            .border(1.dp, color.copy(alpha = 0.42f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag("connection_status_badge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = color,
            modifier = Modifier
                .size(12.dp)
                .graphicsLayer { alpha = pulseAlpha.value }
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

@Composable
fun FsmStateBadge(
    fsmState: FsmState,
    modifier: Modifier = Modifier
) {
    val color by animateColorAsState(
        targetValue = fsmStateColor(fsmState),
        animationSpec = tween(durationMillis = 300),
        label = "fsmBadgeColor"
    )

    AnimatedContent(
        targetState = fsmState,
        transitionSpec = {
            (fadeIn(tween(220)) + slideInVertically { it / 3 }) togetherWith
                (fadeOut(tween(160)) + slideOutVertically { -it / 3 })
        },
        label = "fsmBadgeTransition",
        modifier = modifier
    ) { state ->
        Row(
            modifier = Modifier
                .background(color.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                .border(1.dp, color.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp)
                .testTag("fsm_state_badge"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = fsmStateIcon(state),
                contentDescription = state.shortLabel,
                tint = color,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = state.shortLabel,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = color
            )
        }
    }
}

fun fsmStateColor(fsmState: FsmState): Color = when (fsmState) {
    FsmState.STATE_BOOT -> TextSecondary
    FsmState.STATE_IDLE -> ElectricCyan
    FsmState.STATE_FILLING -> AccentBlue
    FsmState.STATE_THROTTLING -> WarningAmber
    FsmState.STATE_FULL -> SuccessGreen
    FsmState.STATE_CRITICAL_LOW -> ErrorRed
    FsmState.STATE_DRY_RUN_FAULT -> ErrorRed
    FsmState.STATE_MANUAL_OVERRIDE -> WarningAmber
}

fun fsmStateIcon(fsmState: FsmState): ImageVector = when (fsmState) {
    FsmState.STATE_BOOT -> Icons.Default.Memory
    FsmState.STATE_IDLE -> Icons.Default.CheckCircle
    FsmState.STATE_FILLING -> Icons.Default.WaterDrop
    FsmState.STATE_THROTTLING -> Icons.Default.Speed
    FsmState.STATE_FULL -> Icons.Default.Verified
    FsmState.STATE_CRITICAL_LOW -> Icons.Default.Warning
    FsmState.STATE_DRY_RUN_FAULT -> Icons.Default.Error
    FsmState.STATE_MANUAL_OVERRIDE -> Icons.Default.Build
}

/**
 * Mirrors the physical ESP32 hardware indicators using strictly mutually exclusive LedStatus
 * (Red > Green > Blue) + Active-LOW Piezo Buzzer semantic alarm boolean, with smooth 300ms glow transitions.
 */
@Composable
fun HardwareLedMirrorRow(
    ledStatus: LedStatus,
    alarmActive: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.testTag("hardware_led_mirror"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LedDotPill(label = "FULL", color = SuccessGreen, active = ledStatus.green)
        LedDotPill(label = "NOM", color = AccentBlue, active = ledStatus.blue)
        LedDotPill(label = "FAULT", color = ErrorRed, active = ledStatus.red)

        val alarmColor by animateColorAsState(
            targetValue = if (alarmActive) ErrorRed else TextMuted,
            animationSpec = tween(300),
            label = "alarmColor"
        )
        val alarmBg by animateColorAsState(
            targetValue = if (alarmActive) ErrorRed.copy(alpha = 0.18f) else OledTileLocked,
            animationSpec = tween(300),
            label = "alarmBg"
        )
        val alarmBorder by animateColorAsState(
            targetValue = if (alarmActive) ErrorRed.copy(alpha = 0.65f) else OledHairline,
            animationSpec = tween(300),
            label = "alarmBorder"
        )

        Row(
            modifier = Modifier
                .background(color = alarmBg, shape = RoundedCornerShape(999.dp))
                .border(width = 1.dp, color = alarmBorder, shape = RoundedCornerShape(999.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (alarmActive) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                contentDescription = if (alarmActive) "Alarm Sounding" else "Alarm Silent",
                tint = alarmColor,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = if (alarmActive) "BUZZER ON" else "SILENT",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = alarmColor
            )
        }
    }
}

@Composable
private fun LedDotPill(label: String, color: Color, active: Boolean) {
    val bgColor by animateColorAsState(
        targetValue = if (active) color.copy(alpha = 0.16f) else OledTileLocked,
        animationSpec = tween(300),
        label = "ledBg_$label"
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) color.copy(alpha = 0.65f) else OledHairline,
        animationSpec = tween(300),
        label = "ledBorder_$label"
    )
    val dotColor by animateColorAsState(
        targetValue = if (active) color else TextMuted.copy(alpha = 0.4f),
        animationSpec = tween(300),
        label = "ledDot_$label"
    )
    val textColor by animateColorAsState(
        targetValue = if (active) color else TextMuted,
        animationSpec = tween(300),
        label = "ledText_$label"
    )

    Row(
        modifier = Modifier
            .background(color = bgColor, shape = RoundedCornerShape(999.dp))
            .border(width = 1.dp, color = borderColor, shape = RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(dotColor, CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = textColor
        )
    }
}
