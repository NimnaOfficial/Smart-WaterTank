package com.example

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auth.attemptAutoSignIn
import com.example.auth.onEmailPasswordSignInClicked
import com.example.auth.onForgotPasswordClicked
import com.example.auth.onGoogleSignInClicked
import com.example.auth.signOutSafely
import com.example.data.models.SmartQuickAction
import com.example.notifications.AquaNotificationBus
import com.example.notifications.NotificationInlineAction
import com.example.notifications.NotificationTargetTab
import com.example.ui.components.CloudSignInDialog
import com.example.ui.components.FloatingNotificationPill
import com.example.ui.components.VirtualLedHeader
import com.example.ui.screens.AnalyticsLogsScreen
import com.example.ui.screens.ControlsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.NotificationCenterScreen
import com.example.ui.screens.SettingsCalibrationScreen
import com.example.ui.theme.AquaIntelTheme
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.ProPurple
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.AquaIntelViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

private const val TAB_DASHBOARD = "DASHBOARD"
private const val TAB_CONTROLS = "CONTROLS"
private const val TAB_ANALYTICS = "ANALYTICS"
private const val TAB_SETTINGS = "SETTINGS"

private data class NotificationDeepLink(
    val targetTab: String,
    val faultCode: String?,
    val token: Long = System.nanoTime()
)

class MainActivity : ComponentActivity() {

    private val viewModel: AquaIntelViewModel by viewModels()
    private val pendingDeepLink = MutableStateFlow<NotificationDeepLink?>(null)

    override fun onStart() {
        super.onStart()
        AquaNotificationBus.setAppForeground(true)
    }

    override fun onStop() {
        AquaNotificationBus.setAppForeground(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseDeepLinkIntent(intent)
    }

    private fun parseDeepLinkIntent(intent: Intent?) {
        val rawTab = intent?.getStringExtra(AquaNotificationBus.EXTRA_TARGET_TAB)
        if (!rawTab.isNullOrBlank()) {
            val resolvedTab = NotificationTargetTab.fromWire(rawTab).route
            val fault = intent.getStringExtra(AquaNotificationBus.EXTRA_HIGHLIGHT_FAULT)
            pendingDeepLink.value = NotificationDeepLink(
                targetTab = resolvedTab,
                faultCode = fault
            )
            intent.removeExtra(AquaNotificationBus.EXTRA_TARGET_TAB)
            intent.removeExtra(AquaNotificationBus.EXTRA_HIGHLIGHT_FAULT)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        parseDeepLinkIntent(intent)

        setContent {
            AquaIntelTheme {
                val context = LocalContext.current
                val coroutineScope = rememberCoroutineScope()
                val credentialManager = remember(context) { CredentialManager.create(context) }
                val snackbarHostState = remember { SnackbarHostState() }

                val uiState by viewModel.dashboardUiState.collectAsStateWithLifecycle()
                val snapshots by viewModel.recentSnapshots.collectAsStateWithLifecycle(initialValue = emptyList())
                val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle(initialValue = emptyList())
                val notifications by viewModel.notifications.collectAsStateWithLifecycle(initialValue = emptyList())
                val unreadNotificationCount by viewModel.unreadNotificationCount.collectAsStateWithLifecycle(initialValue = 0)
                val floatingBanner by viewModel.floatingBanner.collectAsStateWithLifecycle()
                val highlightedFaultCode by viewModel.highlightFaultCode.collectAsStateWithLifecycle()
                val deepLink by pendingDeepLink.collectAsStateWithLifecycle()

                // Silent CredentialManager restore deferred slightly past first frame so SurfaceSyncGroup never stalls
                LaunchedEffect(Unit) {
                    delay(400L)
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
                val onUpdateNotificationPrefs = remember(viewModel) { viewModel::updateNotificationPreferences }
                val onToggleAlwaysOnMonitor = remember(viewModel) { viewModel::toggleAlwaysOnMonitor }
                val onSimCriticalDryRunNotif = remember(viewModel) { viewModel::simulateCriticalDryRunNotification }
                val onSimLiveFillProgress = remember(viewModel) { viewModel::simulateLiveFillProgressSequence }
                val onSimFailoverPill = remember(viewModel) { viewModel::simulateFailoverPillNotification }
                val onSimSmartLeakAdvisor = remember(viewModel) { viewModel::simulateSmartLeakAdvisorNotification }
                val onTriggerBenchScenario = remember(viewModel) { viewModel::triggerBenchScenario }
                val onSwitchToLan = remember(viewModel) { viewModel::switchToDiscoveredLan }
                val onClearLogs = remember(viewModel) { viewModel::clearActivityLogs }

                var showCloudSignInModal by remember { mutableStateOf(false) }
                var authError by remember { mutableStateOf<String?>(null) }
                var authInfoMessage by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(uiState.authUser.isSignedIn) {
                    if (uiState.authUser.isSignedIn) {
                        showCloudSignInModal = false
                        authError = null
                        authInfoMessage = null
                    }
                }

                val onClearAuthFeedback = remember {
                    {
                        authError = null
                        authInfoMessage = null
                    }
                }

                val onEmailSignIn = remember(coroutineScope, viewModel) {
                    { email: String, password: String ->
                        authError = null
                        authInfoMessage = null
                        viewModel.setAuthLoading(true)
                        onEmailPasswordSignInClicked(
                            email = email,
                            password = password,
                            scope = coroutineScope,
                            onAuthSuccess = {
                                viewModel.setAuthLoading(false)
                                showCloudSignInModal = false
                                authError = null
                                authInfoMessage = null
                                viewModel.onAuthToast("Signed in to Firebase Cloud")
                            },
                            onAuthError = { err ->
                                viewModel.setAuthLoading(false)
                                authError = err
                            }
                        )
                    }
                }

                val onForgotPassword = remember(coroutineScope, viewModel) {
                    { email: String ->
                        authError = null
                        authInfoMessage = null
                        viewModel.setAuthLoading(true)
                        onForgotPasswordClicked(
                            email = email,
                            scope = coroutineScope,
                            onResetSent = { msg ->
                                viewModel.setAuthLoading(false)
                                authInfoMessage = msg
                                viewModel.onAuthToast(msg)
                            },
                            onResetError = { err ->
                                viewModel.setAuthLoading(false)
                                authError = err
                            }
                        )
                    }
                }

                val onGoogleSignIn = remember(context, credentialManager, coroutineScope, viewModel) {
                    {
                        authError = null
                        authInfoMessage = null
                        viewModel.setAuthLoading(true)
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            scope = coroutineScope,
                            onAuthSuccess = {
                                viewModel.setAuthLoading(false)
                                showCloudSignInModal = false
                                authError = null
                                authInfoMessage = null
                                viewModel.onAuthToast("Signed in to Firebase Cloud")
                            },
                            onAuthError = { err ->
                                viewModel.setAuthLoading(false)
                                authError = err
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
                                authError = null
                                authInfoMessage = null
                                viewModel.onAuthToast("Signed out of Firebase Cloud")
                            }
                        )
                    }
                }

                val onSmartAction = remember(viewModel) {
                    { action: SmartQuickAction ->
                        if (action == SmartQuickAction.GOOGLE_SIGN_IN) {
                            authError = null
                            authInfoMessage = null
                            showCloudSignInModal = true
                        } else {
                            viewModel.executeSmartAction(action)
                        }
                    }
                }

                var selectedTab by remember { mutableStateOf(TAB_DASHBOARD) }
                var isNotificationCenterOpen by remember { mutableStateOf(false) }

                // Apply deep links coming from Android Notification Shade / FCM clicks
                LaunchedEffect(deepLink?.token) {
                    val link = deepLink ?: return@LaunchedEffect
                    isNotificationCenterOpen = false
                    selectedTab = link.targetTab
                    viewModel.setHighlightedFault(link.faultCode)
                    pendingDeepLink.value = null
                }

                BackHandler(enabled = !isNotificationCenterOpen && selectedTab != TAB_DASHBOARD) {
                    selectedTab = TAB_DASHBOARD
                    viewModel.setHighlightedFault(null)
                }

                LaunchedEffect(Unit) {
                    viewModel.toastEvents.collect { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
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
                                unreadNotificationCount = unreadNotificationCount,
                                onOpenNotifications = { isNotificationCenterOpen = true },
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
                                onTabSelected = {
                                    selectedTab = it
                                    if (it != TAB_CONTROLS) {
                                        viewModel.setHighlightedFault(null)
                                    }
                                }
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
                                    onOpenCalibration = { selectedTab = TAB_SETTINGS },
                                    onSwitchToLan = onSwitchToLan
                                )

                                TAB_CONTROLS -> ControlsScreen(
                                    uiState = uiState,
                                    highlightedFaultCode = highlightedFaultCode,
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
                                    authError = authError,
                                    authInfoMessage = authInfoMessage,
                                    onEmailSignIn = onEmailSignIn,
                                    onForgotPassword = onForgotPassword,
                                    onClearAuthFeedback = onClearAuthFeedback,
                                    onGoogleSignIn = onGoogleSignIn,
                                    onGoogleSignOut = onGoogleSignOut,
                                    onSaveServerEndpoint = onSaveEndpoint,
                                    onUpdateAuxLabel = onUpdateAuxLabel,
                                    onUpdateAlarmPrefs = onUpdateAlarmPrefs,
                                    onUpdateAutoFailover = onUpdateAutoFailover,
                                    onUpdateNotificationPrefs = onUpdateNotificationPrefs,
                                    onToggleAlwaysOnMonitor = onToggleAlwaysOnMonitor,
                                    onSimCriticalDryRunNotif = onSimCriticalDryRunNotif,
                                    onSimLiveFillProgress = onSimLiveFillProgress,
                                    onSimFailoverPill = onSimFailoverPill,
                                    onSimSmartLeakAdvisor = onSimSmartLeakAdvisor,
                                    onTriggerBenchScenario = onTriggerBenchScenario,
                                    onSwitchToLan = onSwitchToLan
                                )
                            }
                        }
                    }

                    // Full-Screen Notification Center Overlay (with native BackHandler inside)
                    AnimatedVisibility(
                        visible = isNotificationCenterOpen,
                        enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(),
                        exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut()
                    ) {
                        NotificationCenterScreen(
                            notifications = notifications,
                            unreadCount = unreadNotificationCount,
                            onClose = { isNotificationCenterOpen = false },
                            onOpenNotification = { entity ->
                                viewModel.markNotificationRead(entity.id)
                                isNotificationCenterOpen = false
                                selectedTab = NotificationTargetTab.fromWire(entity.targetTab).route
                                viewModel.setHighlightedFault(entity.faultCode)
                            },
                            onMarkRead = viewModel::markNotificationRead,
                            onMarkAllRead = viewModel::markAllNotificationsRead,
                            onDeleteNotification = viewModel::deleteNotification,
                            onRestoreNotification = viewModel::restoreNotification,
                            onClearRead = viewModel::clearReadNotifications
                        )
                    }

                    // Dynamic-Island-inspired Floating Obsidian Glass Notification Pill
                    FloatingNotificationPill(
                        banner = floatingBanner,
                        onTapBanner = { banner ->
                            viewModel.markNotificationRead(banner.id)
                            viewModel.dismissFloatingBanner()
                            isNotificationCenterOpen = false
                            selectedTab = banner.targetTab.route
                            viewModel.setHighlightedFault(banner.faultCode)
                        },
                        onInlineAction = { banner ->
                            viewModel.markNotificationRead(banner.id)
                            when (banner.inlineAction) {
                                NotificationInlineAction.STOP_PUMP -> {
                                    viewModel.triggerEmergencyStop()
                                    viewModel.dismissFloatingBanner()
                                }
                                NotificationInlineAction.MUTE_ALARM -> {
                                    viewModel.muteAlarm()
                                    viewModel.dismissFloatingBanner()
                                }
                                NotificationInlineAction.RESET_FAULT -> {
                                    viewModel.resetFaultLockout()
                                    viewModel.dismissFloatingBanner()
                                }
                                NotificationInlineAction.VIEW -> {
                                    viewModel.dismissFloatingBanner()
                                    isNotificationCenterOpen = false
                                    selectedTab = banner.targetTab.route
                                    viewModel.setHighlightedFault(banner.faultCode)
                                }
                            }
                        },
                        onDismiss = viewModel::dismissFloatingBanner,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )

                    if (showCloudSignInModal && !uiState.authUser.isSignedIn) {
                        CloudSignInDialog(
                            isLoading = uiState.isAuthLoading,
                            authError = authError,
                            infoMessage = authInfoMessage,
                            onEmailSignIn = onEmailSignIn,
                            onForgotPassword = onForgotPassword,
                            onGoogleSignIn = onGoogleSignIn,
                            onClearFeedback = onClearAuthFeedback,
                            onDismiss = {
                                showCloudSignInModal = false
                                authError = null
                                authInfoMessage = null
                            }
                        )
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
