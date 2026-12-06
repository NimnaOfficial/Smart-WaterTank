package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.data.models.FsmState
import com.example.data.models.ProbeStates
import com.example.data.models.ScadaCommand
import com.example.data.models.SystemMetrics
import com.example.data.models.TelemetryData
import com.example.data.models.WatchdogState
import com.example.data.preferences.AppConfig
import com.example.network.ConnectionState
import com.example.ui.screens.dashboard.FlowAndOledHudCard
import com.example.ui.screens.dashboard.HeroTankTelemetryCard
import com.example.ui.screens.dashboard.ManualActuatorGrid
import com.example.ui.screens.dashboard.MasterScadaBar
import com.example.ui.screens.dashboard.SafetyBannerStack
import com.example.ui.screens.dashboard.StickyStopAllDock
import com.example.ui.theme.AquaIntelTheme
import com.example.ui.theme.OledCanvas
import com.example.viewmodel.DashboardUiState

@Preview(showBackground = true, backgroundColor = 0xFF000000)
@Composable
fun DashboardScreenPreview() {
    AquaIntelTheme {
        val sampleTelemetry = TelemetryData(
            levelPercent = 40,
            probes = ProbeStates.forLevel(40, false),
            flowLPM = 4.6f,
            totalLiters = 142.5f,
            pulses = 64125,
            fsmState = FsmState.STATE_FILLING,
            inValve = true,
            outValve = true,
            pump = true,
            alarm = false
        )
        DashboardScreen(
            uiState = DashboardUiState(
                telemetry = sampleTelemetry,
                watchdog = WatchdogState(isOffline = false),
                connectionState = ConnectionState.CONNECTED,
                systemMetrics = SystemMetrics(latencyMs = 12),
                appConfig = AppConfig(simulationMode = true),
                simulationMode = true,
                ledStatus = sampleTelemetry.ledStatus(false)
            ),
            onDispatchCommand = {},
            onReconnect = {},
            onEnableSimulator = {}
        )
    }
}

/**
 * Modular SCADA Dashboard Orchestrator:
 * - Single @Immutable DashboardUiState input for Compose strong skipping
 * - Scrollable telemetry & actuator column above a sticky thumb-zone STOP ALL safety dock
 */
@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    onDispatchCommand: (String) -> Unit,
    onReconnect: () -> Unit,
    onEnableSimulator: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current

    // Tactile warning buzz when a hardware fault banner activates
    LaunchedEffect(uiState.hasDryRunFault, uiState.hasProbeFault) {
        if (uiState.hasDryRunFault || uiState.hasProbeFault) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OledCanvas)
            .testTag("dashboard_screen")
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(4.dp))

            SafetyBannerStack(
                uiState = uiState,
                onDispatchCommand = onDispatchCommand,
                onReconnect = onReconnect,
                onEnableSimulator = onEnableSimulator
            )

            HeroTankTelemetryCard(uiState = uiState)

            MasterScadaBar(
                uiState = uiState,
                onDispatchCommand = onDispatchCommand
            )

            ManualActuatorGrid(
                uiState = uiState,
                onDispatchCommand = onDispatchCommand
            )

            FlowAndOledHudCard(uiState = uiState)

            Spacer(Modifier.height(12.dp))
        }

        // Fitts's Law: Always-reachable emergency kill switch in the thumb zone above bottom nav
        StickyStopAllDock(
            isOffline = uiState.watchdog.isOffline,
            isStopAllPending = uiState.pendingCommand == ScadaCommand.STOP_ALL,
            onStopAllClick = { onDispatchCommand(ScadaCommand.STOP_ALL) }
        )
    }
}
