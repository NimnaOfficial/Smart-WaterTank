package com.example

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Water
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auth.attemptAutoSignIn
import com.example.auth.onGoogleSignInClicked
import com.example.auth.signOutSafely
import com.example.data.models.SmartQuickAction
import com.example.data.models.TransportMode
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
import com.example.ui.theme.OledSoftFill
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
                val coroutineScope = rememberCoroutineScope()
                val credentialManager = remember(context) { CredentialManager.create(context) }
                val snackbarHostState = remember { SnackbarHostState() }

                // Single @Immutable state collection for Compose strong skipping
                val uiState by viewModel.dashboardUiState.collectAsStateWithLifecycle()
                val snapshots by viewModel.recentSnapshots.collectAsStateWithLifecycle(initialValue = emptyList())
                val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle(initialValue = emptyList())

                // Silent credential restore on startup when Firebase Cloud mode is active
                LaunchedEffect(Unit) {
                    attemptAutoSignIn(
                        context = context,
                        credentialManager = credentialManager,
                        scope = coroutineScope,
                        onAuthSuccess = {},
                        onUnauthenticated = {}
                    )
                }

                // Remembered stable callbacks (zero lambda re-allocation per recomposition)
                val onDispatchCommand = remember(viewModel) { viewModel::dispatchCommand }
                val onReconnect = remember(viewModel) { viewModel::reconnectNow }
                val onEnableSimulator = remember(viewModel) { { viewModel.selectTransportMode(TransportMode.SIMULATOR) } }
                val onSwitchToLocalLan = remember(viewModel) { { viewModel.selectTransportMode(TransportMode.LOCAL_WEBSOCKET) } }
                val onSelectTransportMode = remember(viewModel) { viewModel::selectTransportMode }
                val onSaveDeviceId = remember(viewModel) { viewModel::updateDeviceId }
                val onSaveEsp32AuthUid = remember(viewModel) { viewModel::updateEsp32AuthUid }
                val onRunCloudLoopback = remember(viewModel) { viewModel::runCloudLoopbackTest }
                val onClearLogs = remember(viewModel) { viewModel::clearActivityLogs }
                val onSaveEndpoint = remember(viewModel) { viewModel::updateServerEndpoint }
                val onToggleFiveProbes = remember(viewModel) { viewModel::toggleUseFiveProbes }
                val onToggleProMode = remember(viewModel) { viewModel::toggleProMode }
                val onSelectSteppedLevel = remember(viewModel) { viewModel::setSimulatedSteppedLevel }
                val onTriggerQa = remember(viewModel) { viewModel::triggerQaScenario }
                val onRestoreWifi = remember(viewModel) { viewModel::restoreSimulatedWifi }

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

                val onSwitchToPro = remember(viewModel) { { viewModel.toggleProMode(true) } }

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
                            transportMode = uiState.transportMode,
                            isProMode = uiState.isProMode,
                            onToggleProMode = onToggleProMode,
                            onOpenSettings = { isSettingsOpen = true }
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
                            "DASHBOARD" -> {
                                DashboardScreen(
                                    uiState = uiState,
                                    onDispatchCommand = onDispatchCommand,
                                    onReconnect = onReconnect,
                                    onEnableSimulator = onEnableSimulator,
                                    onGoogleSignIn = onGoogleSignIn,
                                    onSwitchToLocalLan = onSwitchToLocalLan,
                                    onSmartAction = onSmartAction,
                                    onSwitchToPro = onSwitchToPro
                                )
                            }

                            "ANALYTICS" -> {
                                AnalyticsLogsScreen(
                                    snapshots = snapshots,
                                    activityLogs = activityLogs,
                                    isProMode = uiState.isProMode,
                                    onClearLogs = onClearLogs
                                )
                            }
                        }

                        SettingsModal(
                            isOpen = isSettingsOpen,
                            config = uiState.appConfig,
                            connectionState = uiState.connectionState,
                            latencyMs = uiState.systemMetrics.latencyMs,
                            telemetry = uiState.telemetry,
                            authUser = uiState.authUser,
                            isAuthLoading = uiState.isAuthLoading,
                            isLoopbackRunning = uiState.isLoopbackRunning,
                            isSimulatedOffline = uiState.watchdog.simulatedOffline,
                            onDismiss = { isSettingsOpen = false },
                            onToggleProMode = onToggleProMode,
                            onSelectTransportMode = onSelectTransportMode,
                            onSaveDeviceId = onSaveDeviceId,
                            onSaveEsp32AuthUid = onSaveEsp32AuthUid,
                            onRunCloudLoopback = onRunCloudLoopback,
                            onGoogleSignIn = onGoogleSignIn,
                            onGoogleSignOut = onGoogleSignOut,
                            onSaveServerEndpoint = onSaveEndpoint,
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
    transportMode: TransportMode,
    isProMode: Boolean,
    onToggleProMode: (Boolean) -> Unit,
    onOpenSettings: () -> Unit
) {
    val (statusLabel, statusColor) = if (!isProMode) {
        when {
            transportMode == TransportMode.FIREBASE_CLOUD && connectionState == ConnectionState.AUTH_REQUIRED ->
                "Sign In for Cloud" to WarningAmber
            transportMode == TransportMode.FIREBASE_CLOUD && connectionState == ConnectionState.WAITING_HEARTBEAT ->
                "Waiting for Tank..." to WarningAmber
            watchdogState.isOffline ->
                "Controller Offline" to ErrorRed
            transportMode == TransportMode.SIMULATOR ->
                "Demo Mode" to ElectricCyan
            transportMode == TransportMode.FIREBASE_CLOUD && connectionState == ConnectionState.CONNECTED ->
                "All Good · Cloud" to SuccessGreen
            connectionState == ConnectionState.CONNECTED ->
                "Connected · Wi-Fi" to SuccessGreen
            connectionState == ConnectionState.CONNECTING ->
                "Connecting..." to WarningAmber
            else -> "Offline" to ErrorRed
        }
    } else {
        when {
            transportMode == TransportMode.FIREBASE_CLOUD && connectionState == ConnectionState.AUTH_REQUIRED ->
                "CLOUD · SIGN-IN REQ" to WarningAmber
            transportMode == TransportMode.FIREBASE_CLOUD && connectionState == ConnectionState.WAITING_HEARTBEAT ->
                "CLOUD · WAIT HEARTBEAT" to WarningAmber
            watchdogState.isOffline ->
                "ESP32 OFFLINE · SAFE" to ErrorRed
            transportMode == TransportMode.SIMULATOR ->
                "SIMULATOR · v13.0" to ElectricCyan
            transportMode == TransportMode.FIREBASE_CLOUD && connectionState == ConnectionState.CONNECTED ->
                "CLOUD LIVE · v13.0" to SuccessGreen
            connectionState == ConnectionState.CONNECTED ->
                "LAN LIVE · v13.0" to SuccessGreen
            connectionState == ConnectionState.CONNECTING ->
                "CONNECTING..." to WarningAmber
            else -> "OFFLINE" to ErrorRed
        }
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
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    AccentBlue.copy(alpha = 0.28f),
                                    Color.Transparent
                                )
                            )
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Water,
                    contentDescription = "AquaIntel Logo",
                    tint = ElectricCyan,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (isProMode) "AquaIntel Pro" else "AquaIntel",
                    style = MaterialTheme.typography.headlineSmall,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Borderless Simple | Pro Segmented Pill
            SimpleProSegmentedToggle(
                isProMode = isProMode,
                onToggleProMode = onToggleProMode
            )

            Spacer(modifier = Modifier.width(4.dp))

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("open_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun SimpleProSegmentedToggle(
    isProMode: Boolean,
    onToggleProMode: (Boolean) -> Unit
) {
    val simpleBg by animateColorAsState(
        targetValue = if (!isProMode) ElectricCyan.copy(alpha = 0.20f) else Color.Transparent,
        animationSpec = tween(220),
        label = "simplePillBg"
    )
    val proBg by animateColorAsState(
        targetValue = if (isProMode) WarningAmber.copy(alpha = 0.20f) else Color.Transparent,
        animationSpec = tween(220),
        label = "proPillBg"
    )

    Row(
        modifier = Modifier
            .background(OledSoftFill, RoundedCornerShape(999.dp))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(simpleBg)
                .clickable { onToggleProMode(false) }
                .heightIn(min = 34.dp)
                .padding(horizontal = 11.dp, vertical = 6.dp)
                .testTag("mode_toggle_simple"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Simple",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                fontWeight = if (!isProMode) FontWeight.Bold else FontWeight.Medium,
                color = if (!isProMode) ElectricCyan else TextSecondary
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(proBg)
                .clickable { onToggleProMode(true) }
                .heightIn(min = 34.dp)
                .padding(horizontal = 11.dp, vertical = 6.dp)
                .testTag("mode_toggle_pro"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Pro",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                fontWeight = if (isProMode) FontWeight.Bold else FontWeight.Medium,
                color = if (isProMode) WarningAmber else TextSecondary
            )
        }
    }
}

@Composable
fun AquaBottomBar(
    selectedTab: String,
    isProMode: Boolean,
    onTabSelected: (String) -> Unit
) {
    NavigationBar(
        containerColor = OledCanvas,
        tonalElevation = 0.dp,
        modifier = Modifier
            .background(OledCanvas)
            .navigationBarsPadding()
            .fillMaxWidth()
    ) {
        NavigationBarItem(
            selected = selectedTab == "DASHBOARD",
            onClick = { onTabSelected("DASHBOARD") },
            icon = {
                Icon(
                    imageVector = if (isProMode) Icons.Default.Dashboard else Icons.Default.Home,
                    contentDescription = if (isProMode) "SCADA Dashboard" else "Tank Home",
                    modifier = Modifier.size(22.dp)
                )
            },
            label = {
                Text(
                    text = if (isProMode) "SCADA" else "Home",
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
                    contentDescription = if (isProMode) "Logs and Trends" else "Water History",
                    modifier = Modifier.size(22.dp)
                )
            },
            label = {
                Text(
                    text = if (isProMode) "Logs & Trends" else "History",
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
