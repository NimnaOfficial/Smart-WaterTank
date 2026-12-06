package com.example

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Water
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.models.WatchdogState
import com.example.network.ConnectionState
import com.example.ui.screens.AnalyticsLogsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.SettingsModal
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AquaIntelTheme
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.OledHairline
import com.example.ui.theme.OledTileActive
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.AquaIntelViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: AquaIntelViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            AquaIntelTheme {
                val context = LocalContext.current
                val snackbarHostState = remember { SnackbarHostState() }

                // Single @Immutable state collection for Compose strong skipping
                val uiState by viewModel.dashboardUiState.collectAsStateWithLifecycle()
                val snapshots by viewModel.recentSnapshots.collectAsStateWithLifecycle(initialValue = emptyList())
                val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle(initialValue = emptyList())

                // Remembered stable method references (zero lambda re-allocation per recomposition)
                val onDispatchCommand = remember(viewModel) { viewModel::dispatchCommand }
                val onReconnect = remember(viewModel) { viewModel::reconnectNow }
                val onEnableSimulator = remember(viewModel) { { viewModel.toggleSimulationMode(true) } }
                val onClearLogs = remember(viewModel) { viewModel::clearActivityLogs }
                val onSaveEndpoint = remember(viewModel) { viewModel::updateServerEndpoint }
                val onToggleSim = remember(viewModel) { viewModel::toggleSimulationMode }
                val onToggleFiveProbes = remember(viewModel) { viewModel::toggleUseFiveProbes }
                val onSelectSteppedLevel = remember(viewModel) { viewModel::setSimulatedSteppedLevel }
                val onTriggerQa = remember(viewModel) { viewModel::triggerQaScenario }
                val onRestoreWifi = remember(viewModel) { viewModel::restoreSimulatedWifi }

                var selectedTab by remember { mutableStateOf("DASHBOARD") }
                var isSettingsOpen by remember { mutableStateOf(false) }

                BackHandler(enabled = !isSettingsOpen && selectedTab != "DASHBOARD") {
                    selectedTab = "DASHBOARD"
                }

                LaunchedEffect(Unit) {
                    viewModel.toastEvents.collect { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = OledCanvas,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        AquaTopBar(
                            connectionState = uiState.connectionState,
                            watchdogState = uiState.watchdog,
                            simulationMode = uiState.simulationMode,
                            onOpenSettings = { isSettingsOpen = true }
                        )
                    },
                    bottomBar = {
                        AquaBottomBar(
                            selectedTab = selectedTab,
                            onTabSelected = { selectedTab = it }
                        )
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (selectedTab) {
                            "DASHBOARD" -> {
                                DashboardScreen(
                                    uiState = uiState,
                                    onDispatchCommand = onDispatchCommand,
                                    onReconnect = onReconnect,
                                    onEnableSimulator = onEnableSimulator
                                )
                            }

                            "ANALYTICS" -> {
                                AnalyticsLogsScreen(
                                    snapshots = snapshots,
                                    activityLogs = activityLogs,
                                    onClearLogs = onClearLogs
                                )
                            }
                        }

                        SettingsModal(
                            isOpen = isSettingsOpen,
                            config = uiState.appConfig,
                            connectionState = uiState.connectionState,
                            latencyMs = uiState.systemMetrics.latencyMs,
                            currentLevelPercent = uiState.telemetry.levelPercent,
                            isSimulatedOffline = uiState.watchdog.simulatedOffline,
                            onDismiss = { isSettingsOpen = false },
                            onSaveServerEndpoint = onSaveEndpoint,
                            onToggleSimulation = onToggleSim,
                            onToggleFiveProbes = onToggleFiveProbes,
                            onSelectSimulatedSteppedLevel = onSelectSteppedLevel,
                            onTriggerQaScenario = onTriggerQa,
                            onRestoreSimulatedWifi = onRestoreWifi
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AquaTopBar(
    connectionState: ConnectionState,
    watchdogState: WatchdogState,
    simulationMode: Boolean,
    onOpenSettings: () -> Unit
) {
    val (statusLabel, statusColor) = when {
        watchdogState.isOffline -> "ESP32 OFFLINE · EDGE SAFETY" to ErrorRed
        simulationMode -> "SIMULATOR · v13.0 FSM" to ElectricCyan
        connectionState == ConnectionState.CONNECTED -> "LIVE ESP32 · v13.0" to SuccessGreen
        connectionState == ConnectionState.CONNECTING -> "CONNECTING..." to WarningAmber
        else -> "OFFLINE" to ErrorRed
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(OledCanvas)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(OledTileActive, RoundedCornerShape(12.dp))
                    .border(1.dp, AccentBlue.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Water,
                    contentDescription = "AquaIntel Logo",
                    tint = AccentBlue,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
                Text(
                    text = "AQUAINTEL v13.0",
                    style = MaterialTheme.typography.headlineSmall,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    letterSpacing = 0.6.sp
                )
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("open_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = ElectricCyan,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = OledHairline)
    }
}

@Composable
fun AquaBottomBar(
    selectedTab: String,
    onTabSelected: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(OledCanvas)
    ) {
        HorizontalDivider(thickness = 1.dp, color = OledHairline)
        NavigationBar(
            containerColor = OledCanvas,
            tonalElevation = 0.dp,
            modifier = Modifier
                .navigationBarsPadding()
                .fillMaxWidth()
        ) {
            NavigationBarItem(
                selected = selectedTab == "DASHBOARD",
                onClick = { onTabSelected("DASHBOARD") },
                icon = {
                    Icon(
                        imageVector = Icons.Default.Dashboard,
                        contentDescription = "SCADA Dashboard",
                        modifier = Modifier.size(22.dp)
                    )
                },
                label = {
                    Text(
                        text = "SCADA",
                        style = MaterialTheme.typography.labelLarge,
                        fontSize = 12.sp
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = ElectricCyan,
                    selectedTextColor = ElectricCyan,
                    indicatorColor = ElectricCyan.copy(alpha = 0.14f),
                    unselectedIconColor = TextSecondary,
                    unselectedTextColor = TextSecondary
                ),
                modifier = Modifier.testTag("nav_dashboard")
            )

            NavigationBarItem(
                selected = selectedTab == "ANALYTICS",
                onClick = { onTabSelected("ANALYTICS") },
                icon = {
                    Icon(
                        imageVector = Icons.Default.Analytics,
                        contentDescription = "Logs and Trends",
                        modifier = Modifier.size(22.dp)
                    )
                },
                label = {
                    Text(
                        text = "Logs & Trends",
                        style = MaterialTheme.typography.labelLarge,
                        fontSize = 12.sp
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = ElectricCyan,
                    selectedTextColor = ElectricCyan,
                    indicatorColor = ElectricCyan.copy(alpha = 0.14f),
                    unselectedIconColor = TextSecondary,
                    unselectedTextColor = TextSecondary
                ),
                modifier = Modifier.testTag("nav_analytics")
            )
        }
    }
}
