package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.ProbeChannel
import com.example.data.models.ProbeStates
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Live per-channel diagnostic rail for the 4-channel (or optional 5-channel)
 * 3.3V pulsed BC547 NPN conductive probe array, ordered top-to-bottom (P4 -> P1/P0).
 */
@Composable
fun ProbeStatusRail(
    probes: ProbeStates,
    useFiveProbes: Boolean,
    modifier: Modifier = Modifier
) {
    // Display top-down (100% at top, 20%/10% at bottom) matching physical tank elevation
    val channels = probes.orderedChannels(useFiveProbes).reversed()

    Column(
        modifier = modifier.testTag("probe_status_rail"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = if (useFiveProbes) "BC547 PROBES (5-CH)" else "BC547 PROBES (4-CH)",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            letterSpacing = 0.8.sp
        )

        channels.forEach { channel ->
            ProbeChannelRow(channel = channel)
        }
    }
}

@Composable
private fun ProbeChannelRow(channel: ProbeChannel) {
    val accent = when {
        channel.isFault -> ErrorRed
        channel.isWet && channel.thresholdPct == 100 -> SuccessGreen
        channel.isWet -> ElectricCyan
        else -> TextMuted
    }
    val statusText = when {
        channel.isFault && channel.isWet -> "FAULT·WET"
        channel.isFault && !channel.isWet -> "FAULT·DRY"
        channel.isWet -> "WET"
        else -> "DRY"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = if (channel.isFault) ErrorRed.copy(alpha = 0.14f) else accent.copy(alpha = 0.08f),
                shape = RoundedCornerShape(8.dp)
            )
            .border(
                width = 1.dp,
                color = if (channel.isFault) ErrorRed.copy(alpha = 0.7f) else CyberBorder,
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("probe_${channel.id.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(accent, CircleShape)
            )
            Column {
                Text(
                    text = "${channel.id} · ${channel.label}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (channel.isFault) ErrorRed else TextPrimary
                )
                Text(
                    text = channel.gpioLabel,
                    fontSize = 9.sp,
                    color = TextMuted
                )
            }
        }

        Text(
            text = statusText,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            color = accent,
            letterSpacing = 0.5.sp
        )
    }
}
