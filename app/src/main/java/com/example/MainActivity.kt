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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auth.attemptAutoSignIn
import com.example.auth.onGoogleSignInClicked
import com.example.auth.signOutSafely
import com.example.data.models.SmartQuickAction
import com.example.ui.components.VirtualLedHeader
import com.example.ui.screens.AnalyticsLogsScreen
import com.example.ui.screens.ControlsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.SettingsCalibrationScreen
import com.example.ui.theme.AquaIntelTheme
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.ProPurple
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.AquaIntelViewModel

private const val TAB_DASHBOARD = "DASHBOARD"
private const val TAB_CONTROLS = "CONTROLS"
private const val TAB_ANALYTICS = "ANALYTICS"
private const val TAB_SETTINGS = "SETTINGS"

class MainActivity : ComponentActivity() {

    private val viewModel: AquaIntelViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            AquaIntelTheme {
                val context = LocalContext.current
                val coroutineScope = rememberCoroutineScope()
                val credentialManager = remember(context) { CredentialManager.create(context) }
                val snackbarHostState = remember { SnackbarHostState() }

                val uiState by viewModel.dashboardUiState.collectAsStateWithLifecycle()
                val snapshots by viewModel.recentSnapshots.collectAsStateWithLifecycle(initialValue = emptyList())
                val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle(initialValue = emptyList())

                // Silent CredentialManager restore on startup
                LaunchedEffect(Unit) {
                    attemptAutoSignIn(
                        context = context,
                        credentialManager = credentialManager,
                        scope = coroutineScope,
                        onAuthSuccess = {},
                        onUnauthenticated = {}
                    )
                }

                // Stable ViewModel callbacks
                val onSetMode = remember(viewModel) { viewModel::setSystemMode }
                val onToggleRelay = remember(viewModel) { viewModel::toggleRelay }
                val onStartFill = remember(viewModel) { viewModel::startSafeFillMacro }
                val onEmergencyStop = remember(viewModel) { viewModel::triggerEmergencyStop }
                val onResetFault = remember(viewModel) { viewModel::resetFaultLockout }
                val onMuteAlarm = remember(viewModel) { viewModel::muteAlarm }
                val onReconnect = remember(viewModel) { viewModel::reconnectNow }
                val onToggleProMode = remember(viewModel) { viewModel::toggleProMode }
                val onSaveCalibration = remember(viewModel) { viewModel::saveCalibration }
                val onSelectTransportMode = remember(viewModel) { viewModel::selectTransportMode }
                val onSaveDeviceId = remember(viewModel) { viewModel::updateDeviceId }
                val onSaveEsp32AuthUid = remember(viewModel) { viewModel::updateEsp32AuthUid }
                val onRunCloudLoopback = remember(viewModel) { viewModel::runCloudLoopbackTest }
                val onSaveEndpoint = remember(viewModel) { viewModel::updateServerEndpoint }
                val onUpdateAuxLabel = remember(viewModel) { viewModel::updateAuxRelayLabel }
                val onUpdateAlarmPrefs = remember(viewModel) { viewModel::updateAlarmPreferences }
                val onUpdateAutoFailover = remember(viewModel) { viewModel::updateAutoFailover }
                val onTriggerBenchScenario = remember(viewModel) { viewModel::triggerBenchScenario }
                val onClearLogs = remember(viewModel) { viewModel::clearActivityLogs }

                val onGoogleSignIn = remember(context, credentialManager, coroutineScope, viewModel) {
                    {
                        viewModel.setAuthLoading(true)
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            scope = coroutineScope,
                            onAuthSuccess = {
                                viewModel.setAuthLoading(false)
                                viewModel.onAuthToast("Signed in to Firebase Cloud")
                            },
                            onAuthError = { err ->
                                viewModel.setAuthLoading(false)
                                viewModel.onAuthToast("Google Sign-In failed: $err")
                            },
                            onAuthCancelled = {
                                viewModel.setAuthLoading(false)
                            }
                        )
                    }
                }

                val onGoogleSignOut = remember(credentialManager, coroutineScope, viewModel) {
                    {
                        signOutSafely(
                            credentialManager = credentialManager,
                            scope = coroutineScope,
                            onBeforeSignOut = { viewModel.prepareForSignOut() },
                            onSignOutComplete = {
                                viewModel.onAuthToast("Signed out of Firebase Cloud")
                            }
                        )
                    }
                }

                val onSmartAction = remember(viewModel, onGoogleSignIn) {
                    { action: SmartQuickAction ->
                        if (action == SmartQuickAction.GOOGLE_SIGN_IN) {
                            onGoogleSignIn()
                        } else {
                            viewModel.executeSmartAction(action)
                        }
                    }
                }

                var selectedTab by remember { mutableStateOf(TAB_DASHBOARD) }

                BackHandler(enabled = selectedTab != TAB_DASHBOARD) {
                    selectedTab = TAB_DASHBOARD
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
                        VirtualLedHeader(
                            virtualLeds = uiState.virtualLeds,
                            metrics = uiState.systemMetrics,
                            rssiDbm = uiState.telemetry.system.rssiDbm,
                            watchdog = uiState.watchdog,
                            activeFault = uiState.activeFault,
                            isCriticalAlarmActive = uiState.isCriticalAlarmActive,
                            isAlarmMuted = uiState.isAlarmMuted,
                            isProMode = uiState.isProMode,
                            onToggleProMode = onToggleProMode,
                            onMuteAlarm = onMuteAlarm,
                            onResetFault = onResetFault,
                            onReconnect = onReconnect
                        )
                    },
                    bottomBar = {
                        AquaBottomBar(
                            selectedTab = selectedTab,
                            isProMode = uiState.isProMode,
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
                            TAB_DASHBOARD -> DashboardScreen(
                                uiState = uiState,
                                activityLogs = activityLogs,
                                onSetMode = onSetMode,
                                onStartFill = onStartFill,
                                onEmergencyStop = onEmergencyStop,
                                onSmartAction = onSmartAction,
                                onOpenControls = { selectedTab = TAB_CONTROLS },
                                onOpenCalibration = { selectedTab = TAB_SETTINGS }
                            )

                            TAB_CONTROLS -> ControlsScreen(
                                uiState = uiState,
                                onSetMode = onSetMode,
                                onToggleRelay = onToggleRelay,
                                onEmergencyStop = onEmergencyStop,
                                onResetFault = onResetFault,
                                onUpdateAuxLabel = onUpdateAuxLabel
                            )

                            TAB_ANALYTICS -> AnalyticsLogsScreen(
                                uiState = uiState,
                                snapshots = snapshots,
                                activityLogs = activityLogs,
                                onClearLogs = onClearLogs
                            )

                            TAB_SETTINGS -> SettingsCalibrationScreen(
                                uiState = uiState,
                                onSaveCalibration = onSaveCalibration,
                                onSelectTransportMode = onSelectTransportMode,
                                onSaveDeviceId = onSaveDeviceId,
                                onSaveEsp32AuthUid = onSaveEsp32AuthUid,
                                onRunCloudLoopback = onRunCloudLoopback,
                                onGoogleSignIn = onGoogleSignIn,
                                onGoogleSignOut = onGoogleSignOut,
                                onSaveServerEndpoint = onSaveEndpoint,
                                onUpdateAuxLabel = onUpdateAuxLabel,
                                onUpdateAlarmPrefs = onUpdateAlarmPrefs,
                                onUpdateAutoFailover = onUpdateAutoFailover,
                                onTriggerBenchScenario = onTriggerBenchScenario
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AquaBottomBar(
    selectedTab: String,
    isProMode: Boolean,
    onTabSelected: (String) -> Unit
) {
    val activeAccent = if (isProMode) ProPurple else LuminousCyan

    NavigationBar(
        containerColor = ObsidianGlassStrong,
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, GlassBorder)
            .background(ObsidianGlassStrong)
            .navigationBarsPadding()
    ) {
        NavigationBarItem(
            selected = selectedTab == TAB_DASHBOARD,
            onClick = { onTabSelected(TAB_DASHBOARD) },
            icon = {
                Icon(
                    imageVector = if (isProMode) Icons.Default.Dashboard else Icons.Default.Home,
                    contentDescription = "Dashboard",
                    modifier = Modifier.size(22.dp)
                )
            },
            label = {
                Text(
                    text = if (isProMode) "SCADA" else "Dashboard",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp
                )
            },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = activeAccent,
                selectedTextColor = activeAccent,
                indicatorColor = activeAccent.copy(alpha = 0.16f),
                unselectedIconColor = TextSecondary,
                unselectedTextColor = TextSecondary
            ),
            modifier = Modifier.testTag("nav_dashboard")
        )

        NavigationBarItem(
            selected = selectedTab == TAB_CONTROLS,
            onClick = { onTabSelected(TAB_CONTROLS) },
            icon = {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = "Controls",
                    modifier = Modifier.size(22.dp)
                )
            },
            label = {
                Text(
                    text = "Controls",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp
                )
            },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = activeAccent,
                selectedTextColor = activeAccent,
                indicatorColor = activeAccent.copy(alpha = 0.16f),
                unselectedIconColor = TextSecondary,
                unselectedTextColor = TextSecondary
            ),
            modifier = Modifier.testTag("nav_controls")
        )

        NavigationBarItem(
            selected = selectedTab == TAB_ANALYTICS,
            onClick = { onTabSelected(TAB_ANALYTICS) },
            icon = {
                Icon(
                    imageVector = Icons.Default.Analytics,
                    contentDescription = "Analytics",
                    modifier = Modifier.size(22.dp)
                )
            },
            label = {
                Text(
                    text = "Analytics",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp
                )
            },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = ProPurple,
                selectedTextColor = ProPurple,
                indicatorColor = ProPurple.copy(alpha = 0.16f),
                unselectedIconColor = TextSecondary,
                unselectedTextColor = TextSecondary
            ),
            modifier = Modifier.testTag("nav_analytics")
        )

        NavigationBarItem(
            selected = selectedTab == TAB_SETTINGS,
            onClick = { onTabSelected(TAB_SETTINGS) },
            icon = {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings and Calibration",
                    modifier = Modifier.size(22.dp)
                )
            },
            label = {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp
                )
            },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = activeAccent,
                selectedTextColor = activeAccent,
                indicatorColor = activeAccent.copy(alpha = 0.16f),
                unselectedIconColor = TextSecondary,
                unselectedTextColor = TextSecondary
            ),
            modifier = Modifier.testTag("nav_settings")
        )
    }
}
