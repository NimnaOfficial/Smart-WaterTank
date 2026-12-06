package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.FsmState
import com.example.data.models.TelemetryData
import com.example.data.models.WatchdogState
import com.example.network.ConnectionState
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.NeonGreen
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
    val (color, label) = when {
        watchdogState.isOffline -> ErrorRed to "OFFLINE"
        simulationMode -> ElectricCyan to "SIM v13.0"
        connectionState == ConnectionState.CONNECTED -> NeonGreen to "LIVE ESP32"
        connectionState == ConnectionState.CONNECTING -> WarningAmber to "CONNECTING"
        else -> ErrorRed to "OFFLINE"
    }

    val infiniteTransition = rememberInfiniteTransition(label = "badge_pulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "badge_alpha"
    )

    Row(
        modifier = modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag("connection_status_badge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color.copy(alpha = alpha), CircleShape)
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            letterSpacing = 0.6.sp
        )
    }
}

@Composable
fun FsmStateBadge(
    fsmState: FsmState,
    modifier: Modifier = Modifier
) {
    val color = fsmStateColor(fsmState)
    Row(
        modifier = modifier
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
            .border(1.dp, color.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag("fsm_state_badge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Text(
            text = fsmState.shortLabel,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            color = color,
            letterSpacing = 0.7.sp
        )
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

/**
 * Mirrors the physical ESP32 hardware indicators:
 * - 3 Status LEDs: Green (Full), Blue (Nominal), Red (Low/Fault)
 * - Active-LOW Piezo Buzzer (GPIO 13, semantic alarm boolean)
 */
@Composable
fun HardwareLedMirrorRow(
    telemetry: TelemetryData,
    useFiveProbes: Boolean,
    modifier: Modifier = Modifier
) {
    val redActive = telemetry.isRedLedOn || telemetry.hasEffectiveProbeFault(useFiveProbes)
    val greenActive = telemetry.isGreenLedOn && !redActive
    val blueActive = telemetry.isBlueLedOn && !redActive && !greenActive

    Row(
        modifier = modifier.testTag("hardware_led_mirror"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LedDotPill(label = "FULL", color = SuccessGreen, active = greenActive)
        LedDotPill(label = "NOM", color = AccentBlue, active = blueActive)
        LedDotPill(label = "FAULT", color = ErrorRed, active = redActive)

        // Piezo Buzzer mirror
        val alarmColor = if (telemetry.alarm) ErrorRed else TextMuted
        Row(
            modifier = Modifier
                .background(
                    color = if (telemetry.alarm) ErrorRed.copy(alpha = 0.16f) else CyberBorder.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(6.dp)
                )
                .border(
                    width = 1.dp,
                    color = if (telemetry.alarm) ErrorRed.copy(alpha = 0.6f) else CyberBorder,
                    shape = RoundedCornerShape(6.dp)
                )
                .padding(horizontal = 7.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (telemetry.alarm) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                contentDescription = if (telemetry.alarm) "Alarm Active" else "Alarm Silent",
                tint = alarmColor,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = if (telemetry.alarm) "BUZZER ON" else "SILENT",
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = alarmColor
            )
        }
    }
}

@Composable
private fun LedDotPill(label: String, color: Color, active: Boolean) {
    Row(
        modifier = Modifier
            .background(
                color = if (active) color.copy(alpha = 0.16f) else CyberBorder.copy(alpha = 0.4f),
                shape = RoundedCornerShape(6.dp)
            )
            .border(
                width = 1.dp,
                color = if (active) color.copy(alpha = 0.6f) else CyberBorder,
                shape = RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(if (active) color else TextMuted.copy(alpha = 0.4f), CircleShape)
        )
        Text(
            text = label,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) color else TextMuted
        )
    }
}
