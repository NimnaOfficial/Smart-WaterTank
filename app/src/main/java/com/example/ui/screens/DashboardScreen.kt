package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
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
import com.example.data.models.SmartQuickAction
import com.example.data.models.SmartTankAdvisor
import com.example.data.models.SystemMetrics
import com.example.data.models.TelemetryData
import com.example.data.models.TransportMode
import com.example.data.models.WatchdogState
import com.example.data.preferences.AppConfig
import com.example.network.ConnectionState
import com.example.ui.screens.dashboard.FlowAndOledHudCard
import com.example.ui.screens.dashboard.HeroTankTelemetryCard
import com.example.ui.screens.dashboard.ManualActuatorGrid
import com.example.ui.screens.dashboard.MasterScadaBar
import com.example.ui.screens.dashboard.SafetyBannerStack
import com.example.ui.screens.dashboard.SimpleHeroTankCard
import com.example.ui.screens.dashboard.SimpleSystemOverviewCard
import com.example.ui.screens.dashboard.SmartAdvisorCard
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
                appConfig = AppConfig(simulationMode = true, isProMode = false),
                transportMode = TransportMode.SIMULATOR,
                simulationMode = true,
                isProMode = false,
                smartAdvisor = SmartTankAdvisor.evaluate(
                    telemetry = sampleTelemetry,
                    watchdog = WatchdogState(isOffline = false),
                    connectionState = ConnectionState.CONNECTED,
                    transportMode = TransportMode.SIMULATOR,
                    cloudAuthRequired = false,
                    useFiveProbes = false
                ),
                ledStatus = sampleTelemetry.ledStatus(false)
            ),
            onDispatchCommand = {},
            onReconnect = {},
            onEnableSimulator = {}
        )
    }
}

/**
 * Dual-Mode Virtualized Dashboard Orchestrator:
 * - Single @Immutable DashboardUiState input for Compose strong skipping
 * - Virtualized LazyColumn with stable keys & contentType for butter-smooth 60/120fps scrolling
 * - Smooth AnimatedContent switch between Simple Mode (non-technical default) & Pro Mode (full SCADA)
 * - Sticky bottom Emergency Stop dock always reachable in the thumb zone
 */
@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    onDispatchCommand: (String) -> Unit,
    onReconnect: () -> Unit,
    onEnableSimulator: () -> Unit,
    onGoogleSignIn: () -> Unit = {},
    onSwitchToLocalLan: () -> Unit = {},
    onSmartAction: (SmartQuickAction) -> Unit = {},
    onSwitchToPro: () -> Unit = {},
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
        AnimatedContent(
            targetState = uiState.isProMode,
            transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(160)) },
            label = "simpleProDashboardTransition",
            modifier = Modifier.weight(1f)
        ) { isPro ->
            if (!isPro) {
                // SIMPLE HOME VIEW (Everyday non-technical clarity, zero hardware jargon)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("simple_dashboard_list"),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(28.dp)
                ) {
                    item(key = "simple_hero_tank", contentType = "simple_hero") {
                        SimpleHeroTankCard(uiState = uiState)
                    }

                    item(key = "simple_smart_advisor", contentType = "smart_advisor") {
                        SmartAdvisorCard(
                            advisor = uiState.smartAdvisor,
                            isBusy = uiState.pendingCommand != null || uiState.smartAdvisor.activeMacroStatus != null,
                            isAuthLoading = uiState.isAuthLoading,
                            onActionClick = onSmartAction
                        )
                    }

                    item(key = "simple_overview", contentType = "simple_overview") {
                        SimpleSystemOverviewCard(
                            uiState = uiState,
                            onSwitchToPro = onSwitchToPro
                        )
                    }

                    item(key = "simple_bottom_spacer", contentType = "spacer") {
                        Spacer(Modifier.height(12.dp))
                    }
                }
            } else {
                // PRO SCADA VIEW (Full v13.0 Engineering Controls, Probes, Dead-Head Matrix & OLED)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("pro_dashboard_list"),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(26.dp)
                ) {
                    item(key = "pro_safety_banners", contentType = "safety_banners") {
                        SafetyBannerStack(
                            uiState = uiState,
                            onDispatchCommand = onDispatchCommand,
                            onReconnect = onReconnect,
                            onEnableSimulator = onEnableSimulator,
                            onGoogleSignIn = onGoogleSignIn,
                            onSwitchToLocalLan = onSwitchToLocalLan
                        )
                    }

                    item(key = "pro_hero_tank", contentType = "pro_hero") {
                        HeroTankTelemetryCard(uiState = uiState)
                    }

                    item(key = "pro_smart_advisor", contentType = "smart_advisor") {
                        SmartAdvisorCard(
                            advisor = uiState.smartAdvisor,
                            isBusy = uiState.pendingCommand != null || uiState.smartAdvisor.activeMacroStatus != null,
                            isAuthLoading = uiState.isAuthLoading,
                            onActionClick = onSmartAction
                        )
                    }

                    item(key = "pro_master_bar", contentType = "master_bar") {
                        MasterScadaBar(
                            uiState = uiState,
                            onDispatchCommand = onDispatchCommand
                        )
                    }

                    item(key = "pro_actuator_grid", contentType = "actuator_grid") {
                        ManualActuatorGrid(
                            uiState = uiState,
                            onDispatchCommand = onDispatchCommand
                        )
                    }

                    item(key = "pro_flow_oled", contentType = "flow_oled") {
                        FlowAndOledHudCard(uiState = uiState)
                    }

                    item(key = "pro_bottom_spacer", contentType = "spacer") {
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }

        // Fitts's Law: Always-reachable emergency kill switch in the thumb zone above bottom nav
        StickyStopAllDock(
            isOffline = uiState.watchdog.isOffline || uiState.cloudAuthRequired,
            isStopAllPending = uiState.pendingCommand == ScadaCommand.STOP_ALL,
            isProMode = uiState.isProMode,
            onStopAllClick = { onDispatchCommand(ScadaCommand.STOP_ALL) }
        )
    }
}
