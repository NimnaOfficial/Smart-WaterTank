package com.example.ui.screens.dashboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.FsmState
import com.example.data.models.TransportMode
import com.example.network.ConnectionState
import com.example.ui.components.WaterTankVisualizer
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledSoftFill
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.DashboardUiState

/**
 * 3.0 Pure-Black Borderless Simple Hero Tank Section:
 * - Floats directly on #000000 with zero boxes or borders
 * - Soft GPU draw-phase radial aquatic glow centered behind the live tank
 * - Open typographic telemetry strip directly below the liquid column
 */
@Composable
fun SimpleHeroTankCard(
    uiState: DashboardUiState,
    modifier: Modifier = Modifier
) {
    val telemetry = uiState.telemetry
    val rawGlowColor = when {
        uiState.hasProbeFault || uiState.hasDryRunFault || telemetry.levelPercent < 20 -> ErrorRed
        telemetry.levelPercent >= 100 -> SuccessGreen
        telemetry.fsmState == FsmState.STATE_THROTTLING || telemetry.fsmState == FsmState.STATE_MANUAL_OVERRIDE -> WarningAmber
        telemetry.fsmState == FsmState.STATE_FILLING -> AccentBlue
        else -> ElectricCyan
    }

    val aquaticGlow by animateColorAsState(
        targetValue = rawGlowColor,
        animationSpec = tween(durationMillis = 480),
        label = "simpleHeroAquaticGlow"
    )

    val friendlyStateLabel = when {
        uiState.hasDryRunFault -> "Safety Pause"
        uiState.hasProbeFault -> "Sensor Check"
        telemetry.fsmState == FsmState.STATE_FULL -> "Tank Full"
        telemetry.fsmState == FsmState.STATE_FILLING -> "Refilling"
        telemetry.fsmState == FsmState.STATE_THROTTLING -> "Nearly Full"
        telemetry.fsmState == FsmState.STATE_CRITICAL_LOW -> "Very Low"
        telemetry.fsmState == FsmState.STATE_MANUAL_OVERRIDE -> "Manual Mode"
        telemetry.fsmState == FsmState.STATE_BOOT -> "Starting Up"
        else -> "Healthy Reserve"
    }

    val (connLabel, connColor, connIcon) = when {
        uiState.cloudAuthRequired -> Triple("Sign In Needed", WarningAmber, Icons.Default.CloudOff)
        uiState.watchdog.isOffline -> Triple("Offline", ErrorRed, Icons.Default.CloudOff)
        uiState.transportMode == TransportMode.SIMULATOR -> Triple("Demo Mode", ElectricCyan, Icons.Default.Science)
        uiState.transportMode == TransportMode.FIREBASE_CLOUD && uiState.connectionState == ConnectionState.CONNECTED ->
            Triple("Cloud Live", SuccessGreen, Icons.Default.CloudDone)
        uiState.connectionState == ConnectionState.CONNECTED -> Triple("Local Wi-Fi", SuccessGreen, Icons.Default.Wifi)
        else -> Triple("Connecting", WarningAmber, Icons.Default.CloudDone)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                // Soft ambient aquatic halo floating directly on pure #000000
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            aquaticGlow.copy(alpha = 0.24f),
                            aquaticGlow.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.45f),
                        radius = size.width * 0.68f
                    )
                )
            }
            .padding(vertical = 4.dp)
            .testTag("simple_hero_tank_card"),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Floating borderless status line
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(aquaticGlow, CircleShape)
                )
                Text(
                    text = friendlyStateLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = aquaticGlow
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = connIcon,
                    contentDescription = connLabel,
                    tint = connColor,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = connLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = connColor
                )
            }
        }

        // Centered Frameless Hero Water Tank Graphic
        WaterTankVisualizer(
            levelPercent = telemetry.levelPercent,
            useFiveProbes = uiState.useFiveProbes,
            pumpOn = telemetry.pump,
            flowLpm = telemetry.flowLPM,
            liquidColor = aquaticGlow,
            isProbeFault = uiState.hasProbeFault,
            fullStabilitySec = telemetry.fullStabilitySec,
            simpleMode = true,
            modifier = Modifier.size(width = 178.dp, height = 236.dp)
        )

        // Open 2-stat typographic strip directly on #000000 (zero boxes)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            SimpleOpenMetric(
                icon = Icons.Default.Speed,
                label = "Water Flow",
                value = if (telemetry.flowLPM > 0.05f) "${"%.1f".format(telemetry.flowLPM)} L/min" else "Resting",
                accent = if (telemetry.flowLPM > 0.05f) ElectricCyan else TextSecondary,
                modifier = Modifier.weight(1f)
            )
            SimpleOpenMetric(
                icon = Icons.Default.WaterDrop,
                label = "Total Pumped",
                value = "${"%.1f".format(telemetry.totalLiters)} L",
                accent = AccentBlue,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * 3.0 Pure-Black Borderless "At a Glance" Section:
 * - Zero outer card, zero dividers, zero nested bordered boxes
 * - Three floating glowing hardware indicators + soft borderless Pro-View pill
 */
@Composable
fun SimpleSystemOverviewCard(
    uiState: DashboardUiState,
    onSwitchToPro: () -> Unit,
    modifier: Modifier = Modifier
) {
    val telemetry = uiState.telemetry
    val isManual = telemetry.isManualOverrideConfirmed

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("simple_overview_card"),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SYSTEM AT A GLANCE",
                style = MaterialTheme.typography.labelMedium,
                letterSpacing = 1.2.sp,
                color = TextMuted
            )
            Text(
                text = if (isManual) "Manual Mode" else "Auto Care On",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (isManual) WarningAmber else SuccessGreen
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            SimpleFloatingStatusItem(
                icon = Icons.Default.Opacity,
                title = "Inlet",
                status = if (telemetry.inValve) "Open" else "Closed",
                active = telemetry.inValve,
                activeColor = ElectricCyan,
                modifier = Modifier.weight(1f)
            )
            SimpleFloatingStatusItem(
                icon = Icons.Default.PowerSettingsNew,
                title = "Pump",
                status = if (telemetry.pump) "Running" else "Resting",
                active = telemetry.pump,
                activeColor = SuccessGreen,
                modifier = Modifier.weight(1f)
            )
            SimpleFloatingStatusItem(
                icon = Icons.Default.Home,
                title = "Home Tap",
                status = if (telemetry.outValve) "Open" else "Paused",
                active = telemetry.outValve,
                activeColor = AccentBlue,
                modifier = Modifier.weight(1f)
            )
        }

        // Borderless soft-tinted pill to jump into Pro View
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(OledSoftFill)
                .clickable(onClick = onSwitchToPro)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag("btn_switch_to_pro_from_simple"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Build,
                    contentDescription = "Engineer Pro Controls",
                    tint = ElectricCyan,
                    modifier = Modifier.size(18.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "Need manual valves or sensor details?",
                        style = MaterialTheme.typography.labelLarge,
                        fontSize = 13.sp,
                        color = TextPrimary
                    )
                    Text(
                        text = "Switch to Pro View for full SCADA & GPIO controls",
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = TextMuted
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Open Pro View",
                tint = ElectricCyan,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SimpleOpenMetric(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(15.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = TextMuted,
                maxLines = 1
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SimpleFloatingStatusItem(
    icon: ImageVector,
    title: String,
    status: String,
    active: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier
) {
    val tint by animateColorAsState(
        targetValue = if (active) activeColor else TextMuted,
        animationSpec = tween(280),
        label = "simpleTileTint_$title"
    )
    val orbFill by animateColorAsState(
        targetValue = if (active) activeColor.copy(alpha = 0.16f) else OledSoftFill,
        animationSpec = tween(280),
        label = "simpleOrbFill_$title"
    )

    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .background(orbFill, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(20.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            color = TextSecondary,
            maxLines = 1
        )
        Text(
            text = status,
            style = MaterialTheme.typography.labelLarge,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = tint,
            maxLines = 1
        )
    }
}
