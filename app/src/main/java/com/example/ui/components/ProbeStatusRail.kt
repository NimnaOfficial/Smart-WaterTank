package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.ProbeChannel
import com.example.data.models.ProbeStates
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledHairline
import com.example.ui.theme.OledTileActive
import com.example.ui.theme.OledTileLocked
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Dual-coded BC547 Conductive Probe Diagnostic Rail aligned vertically to the tank vessel's
 * 100% / 75% / 40% / 20% / (optional 10% P0) checkpoints.
 * - Uses graphicsLayer for fault pulsing (zero layout recomposition per frame)
 * - Unreported P0 renders cleanly as "N/A" with RemoveCircleOutline icon
 */
@Composable
fun ProbeStatusRail(
    probes: ProbeStates,
    useFiveProbes: Boolean,
    modifier: Modifier = Modifier
) {
    val channels = remember(probes, useFiveProbes) {
        probes.orderedChannels(useFiveProbes).reversed()
    }
    val hasAnyFault = remember(channels) { channels.any { it.isFault } }

    // Only run infinite pulse animation when an active wiring fault exists
    val pulseAlphaState: State<Float> = if (hasAnyFault) {
        rememberInfiniteTransition(label = "probe_fault_pulse").animateFloat(
            initialValue = 0.50f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 550, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "probe_fault_alpha"
        )
    } else {
        remember { mutableFloatStateOf(1f) }
    }

    Column(
        modifier = modifier
            .height(212.dp)
            .testTag("probe_status_rail"),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = if (useFiveProbes) "BC547 PROBES · 5-CH" else "BC547 PROBES · 4-CH",
            style = MaterialTheme.typography.labelMedium,
            fontSize = 10.sp,
            color = TextSecondary
        )

        Column(
            modifier = Modifier.weight(1f).padding(top = 6.dp),
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            channels.forEach { channel ->
                ProbeChannelRow(
                    channel = channel,
                    pulseAlphaState = pulseAlphaState
                )
            }
        }
    }
}

@Composable
private fun ProbeChannelRow(
    channel: ProbeChannel,
    pulseAlphaState: State<Float>
) {
    val targetAccent = when {
        !channel.isReported -> TextMuted
        channel.isFault -> ErrorRed
        channel.isWet && channel.thresholdPct == 100 -> SuccessGreen
        channel.isWet -> ElectricCyan
        else -> TextMuted
    }
    val accent by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = tween(durationMillis = 280),
        label = "probeAccent_${channel.id}"
    )

    val statusText = when {
        !channel.isReported -> "N/A"
        channel.isFault && channel.isWet -> "FAULT·WET"
        channel.isFault && !channel.isWet -> "FAULT·DRY"
        channel.isWet -> "WET"
        else -> "DRY"
    }

    val statusIcon = when {
        !channel.isReported -> Icons.Default.RemoveCircleOutline
        channel.isFault -> Icons.Default.ErrorOutline
        channel.isWet -> Icons.Default.WaterDrop
        else -> Icons.Default.RadioButtonUnchecked
    }

    val bgColor = when {
        !channel.isReported -> OledTileLocked
        channel.isFault -> ErrorRed.copy(alpha = 0.16f)
        channel.isWet -> OledTileActive
        else -> OledTileLocked
    }
    val borderColor = when {
        channel.isFault -> ErrorRed.copy(alpha = 0.85f)
        channel.isWet -> accent.copy(alpha = 0.35f)
        else -> OledHairline
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = if (channel.isFault) pulseAlphaState.value else 1f
            }
            .background(color = bgColor, shape = RoundedCornerShape(10.dp))
            .border(
                width = if (channel.isFault) 1.25.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag("probe_${channel.id.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = statusIcon,
                contentDescription = "${channel.id} $statusText",
                tint = accent,
                modifier = Modifier.size(13.dp)
            )
            Column {
                Text(
                    text = "${channel.id} · ${channel.label}",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        !channel.isReported -> TextSecondary
                        channel.isFault -> ErrorRed
                        else -> TextPrimary
                    }
                )
                Text(
                    text = channel.gpioLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    color = TextMuted
                )
            }
        }

        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            color = accent
        )
    }
}
