package com.example.ui.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.models.FsmState
import com.example.ui.components.FsmStateBadge
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.HardwareLedMirrorRow
import com.example.ui.components.ProbeStatusRail
import com.example.ui.components.StatusBadge
import com.example.ui.components.WaterTankVisualizer
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.DashboardUiState

@Composable
fun HeroTankTelemetryCard(
    uiState: DashboardUiState,
    modifier: Modifier = Modifier
) {
    val telemetry = uiState.telemetry
    val liquidColor = when {
        uiState.hasProbeFault || uiState.hasDryRunFault || telemetry.levelPercent < 20 -> ErrorRed
        telemetry.levelPercent >= 100 -> SuccessGreen
        telemetry.fsmState == FsmState.STATE_THROTTLING -> WarningAmber
        telemetry.fsmState == FsmState.STATE_FILLING -> AccentBlue
        else -> ElectricCyan
    }

    GlassmorphicCard(
        modifier = modifier.fillMaxWidth(),
        ambientGlowColor = liquidColor,
        ambientGlowAlpha = 0.14f
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FsmStateBadge(fsmState = telemetry.fsmState)
                StatusBadge(
                    connectionState = uiState.connectionState,
                    watchdogState = uiState.watchdog,
                    simulationMode = uiState.simulationMode,
                    transportMode = uiState.transportMode
                )
            }

            Text(
                text = telemetry.fsmState.description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            HardwareLedMirrorRow(
                ledStatus = uiState.ledStatus,
                alarmActive = telemetry.alarm
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                WaterTankVisualizer(
                    levelPercent = telemetry.levelPercent,
                    useFiveProbes = uiState.useFiveProbes,
                    pumpOn = telemetry.pump,
                    flowLpm = telemetry.flowLPM,
                    liquidColor = liquidColor,
                    isProbeFault = uiState.hasProbeFault,
                    fullStabilitySec = telemetry.fullStabilitySec
                )

                ProbeStatusRail(
                    probes = telemetry.probes,
                    useFiveProbes = uiState.useFiveProbes,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
