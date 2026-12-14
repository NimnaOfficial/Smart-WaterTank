package com.example.viewmodel

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.CloudAuthUser
import com.example.auth.authStateFlow
import com.example.auth.toCloudAuthUser
import com.example.data.local.ActivityLog
import com.example.data.local.AquaDatabase
import com.example.data.local.NotificationEntity
import com.example.data.local.TelemetrySnapshot
import com.example.data.models.ActiveLinkSource
import com.example.data.models.BenchScenario
import com.example.data.models.CommandGuardResult
import com.example.data.models.FaultCode
import com.example.data.models.FaultStatus
import com.example.data.models.FsmState
import com.example.data.models.PairingDiagnostics
import com.example.data.models.PendingControlKey
import com.example.data.models.RelayChannel
import com.example.data.models.RelayStates
import com.example.data.models.ScadaCommandPayload
import com.example.data.models.ScadaSafetyEngine
import com.example.data.models.SmartAdvisorState
import com.example.data.models.SmartQuickAction
import com.example.data.models.SmartTankAdvisor
import com.example.data.models.SystemMetrics
import com.example.data.models.SystemMode
import com.example.data.models.SystemTelemetry
import com.example.data.models.TankCalibration
import com.example.data.models.TelemetryData
import com.example.data.models.TransportMode
import com.example.data.models.VirtualLedStatus
import com.example.data.models.WatchdogState
import com.example.data.preferences.AppConfig
import com.example.data.preferences.AppPreferencesRepository
import com.example.data.preferences.NotificationPreferences
import com.example.network.AquaFirebaseClient
import com.example.network.AquaWebSocketClient
import com.example.network.ConnectionState
import com.example.network.TelemetryJsonParser
import com.example.network.TransportEvent
import com.example.notifications.AquaNotificationBus
import com.example.notifications.AquaNotificationManager
import com.example.notifications.AquaScadaMonitorService
import com.example.notifications.FloatingNotificationBanner
import com.example.notifications.LiveActivityDecision
import com.example.notifications.LiveActivityState
import com.example.notifications.NotificationCategory
import com.example.notifications.NotificationEvent
import com.example.notifications.NotificationInlineAction
import com.example.notifications.NotificationIntelligenceEngine
import com.example.notifications.NotificationSeverity
import com.example.notifications.NotificationTargetTab
import com.example.notifications.ShadeActionType
import com.example.util.AlarmEngine
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sin

@Immutable
data class DashboardUiState(
    val telemetry: TelemetryData = TelemetryData(),
    val calibration: TankCalibration = TankCalibration(),
    val watchdog: WatchdogState = WatchdogState(isOffline = true),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val systemMetrics: SystemMetrics = SystemMetrics(),
    val appConfig: AppConfig = AppConfig(),
    val transportMode: TransportMode = TransportMode.FIREBASE_CLOUD,
    val authUser: CloudAuthUser = CloudAuthUser(),
    val cloudAuthRequired: Boolean = false,
    val isAuthLoading: Boolean = false,
    val isLoopbackRunning: Boolean = false,
    val pendingControl: PendingControlKey? = null,
    val isProMode: Boolean = false,
    val smartAdvisor: SmartAdvisorState = SmartAdvisorState(),
    val virtualLeds: VirtualLedStatus = VirtualLedStatus(),
    val activeFault: FaultStatus = FaultStatus(),
    val isCriticalAlarmActive: Boolean = false,
    val isAlarmMuted: Boolean = false,
    val isManualUnlocked: Boolean = false,
    val isPumpBlockedReason: String? = null,
    val isInletCloseBlocked: Boolean = false,
    val pairingDiagnostics: PairingDiagnostics = PairingDiagnostics()
)

class AquaIntelViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = AppPreferencesRepository(application)
    private val db = AquaDatabase.getDatabase(application)
    private val dao = db.aquaDao()
    private val notificationDao = db.notificationDao()
    private val wsClient = AquaWebSocketClient()
    private val alarmEngine = AlarmEngine(application)
    private val notificationManager = AquaNotificationManager(application)
    private val notificationEngine = NotificationIntelligenceEngine()
    private val firebaseClient: AquaFirebaseClient? = runCatching {
        AquaFirebaseClient(application)
    }.onFailure {
        Log.e(TAG, "AquaFirebaseClient init failed: ${it.message}")
    }.getOrNull()

    private val _telemetry = MutableStateFlow(TelemetryData())
    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    private val _watchdogState = MutableStateFlow(WatchdogState(isOffline = true))
    private val _systemMetrics = MutableStateFlow(SystemMetrics())
    private val _appConfig = MutableStateFlow(AppConfig())
    private val _authUser = MutableStateFlow(CloudAuthUser())
    private val _isAuthLoading = MutableStateFlow(false)
    private val _isLoopbackRunning = MutableStateFlow(false)
    private val _activeMacroStatus = MutableStateFlow<String?>(null)
    private val _pendingControl = MutableStateFlow<PendingControlKey?>(null)
    private val _isAlarmMuted = MutableStateFlow(false)
    private val _pairingDiagnostics = MutableStateFlow(PairingDiagnostics())
    private val _floatingBanner = MutableStateFlow<FloatingNotificationBanner?>(null)
    val floatingBanner: StateFlow<FloatingNotificationBanner?> = _floatingBanner.asStateFlow()
    private val _highlightFaultCode = MutableStateFlow<String?>(null)
    val highlightFaultCode: StateFlow<String?> = _highlightFaultCode.asStateFlow()

    private var pendingCommandPayload: ScadaCommandPayload? = null
    private var pendingSentElapsedMs: Long = 0L
    private var commandTimeoutJob: Job? = null
    private var activeMacroJob: Job? = null
    private var floatingDismissJob: Job? = null
    private var liveFillSimJob: Job? = null
    private var lastFcmSyncedKey: String = ""

    private var lastAlarmSignature: String = ""
    private var hasReceivedAnyLivePacket: Boolean = false

    // Independent monotonic timestamps for Cloud <-> LAN seamless auto-failover
    private var lastCloudServerElapsedMs: Long = 0L
    private var lastCloudConnectStartedElapsedMs: Long = 0L
    private var lastLanPacketElapsedMs: Long = 0L
    private var lastSimPacketElapsedMs: Long = 0L
    private var lastSnapshotSavedElapsedMs: Long = 0L
    private var lastServerCloudTelemetry: TelemetryData? = null
    private var lastConnectedCloudKey: String = ""
    private var lastConnectedWsEndpoint: String = ""
    private var lastAutoSavedLanIp: String = ""
    private var lanFailoverActive: Boolean = false
    private var dryRunSecondsTracker: Int = 0

    // Simulator state
    private var simulationJob: Job? = null
    private var watchdogJob: Job? = null
    private var simulatedWifiDropped: Boolean = false
    private var simTickCounter: Int = 0
    private var simScenario: BenchScenario = BenchScenario.LIVE_FILLING

    private val snapshotInsertCounter = AtomicInteger(0)
    private val logInsertCounter = AtomicInteger(0)

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    val recentSnapshots = dao.getRecentSnapshots()
    val activityLogs = dao.getRecentLogs()
    val notifications = notificationDao.observeAll()
    val unreadNotificationCount = notificationDao.observeUnreadCount()

    @Suppress("UNCHECKED_CAST")
    val dashboardUiState: StateFlow<DashboardUiState> = combine(
        _telemetry,
        _watchdogState,
        _connectionState,
        _systemMetrics,
        _appConfig,
        _pendingControl,
        _authUser,
        _isAuthLoading,
        _isLoopbackRunning,
        _activeMacroStatus,
        _isAlarmMuted,
        _pairingDiagnostics
    ) { values ->
        val tel = values[0] as TelemetryData
        val wd = values[1] as WatchdogState
        val conn = values[2] as ConnectionState
        val metrics = values[3] as SystemMetrics
        val cfg = values[4] as AppConfig
        val pending = values[5] as PendingControlKey?
        val user = values[6] as CloudAuthUser
        val authLoading = values[7] as Boolean
        val loopbackRunning = values[8] as Boolean
        val macroStatus = values[9] as String?
        val muted = values[10] as Boolean
        val pairing = values[11] as PairingDiagnostics

        val cal = cfg.calibration
        val authReq = cfg.transportMode == TransportMode.FIREBASE_CLOUD && !user.isSignedIn
        val activeFault = tel.effectiveFault(cal)
        val criticalActive = activeFault.active || (wd.isOffline && hasReceivedAnyLivePacket)
        val manualUnlocked = tel.mode == SystemMode.MANUAL && !wd.isOffline && (!authReq || metrics.activeLink == ActiveLinkSource.LOCAL_LAN)

        val pumpBlockedReason = when {
            !manualUnlocked -> null
            activeFault.active && activeFault.code == FaultCode.DRY_RUN_FAULT -> "Reset DRY_RUN_FAULT first"
            tel.levelPercent >= ScadaSafetyEngine.OVERFLOW_PUMP_BLOCK_PCT -> "Tank >= 98% (Overflow Guard)"
            !tel.relays.inValve && !tel.relays.pump -> "Open Inlet Valve (IN1) first"
            else -> null
        }

        val advisor = SmartTankAdvisor.evaluate(
            telemetry = tel,
            calibration = cal,
            watchdog = wd,
            connectionState = conn,
            transportMode = cfg.transportMode,
            cloudAuthRequired = authReq,
            activeLink = metrics.activeLink,
            activeMacroStatus = macroStatus
        )

        DashboardUiState(
            telemetry = tel,
            calibration = cal,
            watchdog = wd,
            connectionState = conn,
            systemMetrics = metrics,
            appConfig = cfg,
            transportMode = cfg.transportMode,
            authUser = user,
            cloudAuthRequired = authReq,
            isAuthLoading = authLoading,
            isLoopbackRunning = loopbackRunning,
            pendingControl = pending,
            isProMode = cfg.isProMode,
            smartAdvisor = advisor,
            virtualLeds = tel.virtualLeds(wd.isOffline, metrics.activeLink, cal),
            activeFault = activeFault,
            isCriticalAlarmActive = criticalActive,
            isAlarmMuted = muted,
            isManualUnlocked = manualUnlocked,
            isPumpBlockedReason = pumpBlockedReason,
            isInletCloseBlocked = manualUnlocked && tel.relays.inValve && tel.relays.pump,
            pairingDiagnostics = pairing
        )
    }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = DashboardUiState()
        )

    init {
        startWatchdogAndFailoverTicker()

        // 1. Observe Firebase Auth state off the main thread to avoid cold-start IPC/disk stalls
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                Firebase.auth.authStateFlow().collect { firebaseUser ->
                    _authUser.value = firebaseUser.toCloudAuthUser()
                }
            }.onFailure {
                Log.w(TAG, "Firebase Auth flow unavailable: ${it.message}")
            }
        }

        // 2. Drive headless mobile audio/haptic AlarmEngine from live fault state
        viewModelScope.launch {
            dashboardUiState.collect { ui ->
                val sig = when {
                    ui.activeFault.active -> ui.activeFault.code.wireName
                    ui.watchdog.isOffline && hasReceivedAnyLivePacket -> "ESP32_OFFLINE"
                    else -> ""
                }
                if (sig != lastAlarmSignature) {
                    lastAlarmSignature = sig
                    if (sig.isNotEmpty()) {
                        _isAlarmMuted.value = false
                    }
                }
                alarmEngine.updateAlarmState(
                    criticalActive = ui.isCriticalAlarmActive,
                    isMuted = ui.isAlarmMuted,
                    soundEnabled = ui.appConfig.alarmSoundEnabled,
                    hapticsEnabled = ui.appConfig.alarmHapticsEnabled
                )
            }
        }

        // 2b. Listen for Lockscreen / Notification Shade Quick Actions
        viewModelScope.launch {
            AquaNotificationBus.shadeActions.collect { action ->
                when (action) {
                    ShadeActionType.EMERGENCY_STOP, ShadeActionType.STOP_FILL -> triggerEmergencyStop()
                    ShadeActionType.MUTE_ALARM -> muteAlarm()
                    ShadeActionType.RESET_FAULT -> resetFaultLockout()
                }
            }
        }

        // 3. Coordinate Transport Lifecycle (Firebase Cloud + Auto-Failover | Local LAN | Bench Simulator)
        viewModelScope.launch {
            combine(prefsRepo.appConfig, _authUser) { config, user -> config to user }
                .collect { (config, user) ->
                    val prevConfig = _appConfig.value
                    _appConfig.value = config

                    // Sync FCM token to users/{uid}/fcmTokens/{installId} whenever user signs in or deviceId changes
                    if (user.isSignedIn) {
                        val fcmKey = "${user.uid}|${config.deviceId}"
                        if (fcmKey != lastFcmSyncedKey) {
                            lastFcmSyncedKey = fcmKey
                            syncCurrentFcmToken(config.deviceId)
                        }
                    } else {
                        lastFcmSyncedKey = ""
                    }

                    // Keep opt-in background monitor service synchronized with Settings preference
                    if (config.notifications.alwaysOnMonitorEnabled && !prevConfig.notifications.alwaysOnMonitorEnabled) {
                        AquaScadaMonitorService.start(getApplication())
                    } else if (!config.notifications.alwaysOnMonitorEnabled && prevConfig.notifications.alwaysOnMonitorEnabled) {
                        AquaScadaMonitorService.stop(getApplication())
                    }

                    when (config.transportMode) {
                        TransportMode.SIMULATOR -> {
                            firebaseClient?.disconnect()
                            wsClient.disconnect()
                            lanFailoverActive = false
                            lastConnectedCloudKey = ""
                            lastConnectedWsEndpoint = ""
                            lastServerCloudTelemetry = null
                            lastCloudConnectStartedElapsedMs = 0L
                            _connectionState.value = ConnectionState.CONNECTED
                            _systemMetrics.value = SystemMetrics(latencyMs = 8L, activeLink = ActiveLinkSource.SIMULATOR)
                            if (prevConfig.transportMode != TransportMode.SIMULATOR || simulationJob == null) {
                                simulatedWifiDropped = false
                                startBenchSimulator()
                            }
                        }

                        TransportMode.LOCAL_WEBSOCKET -> {
                            stopSimulation()
                            firebaseClient?.disconnect()
                            lanFailoverActive = false
                            lastConnectedCloudKey = ""
                            lastServerCloudTelemetry = null
                            lastCloudConnectStartedElapsedMs = 0L
                            val endpoint = "${config.serverIp.trim()}:${config.serverPort}"
                            if (config.serverIp.isNotBlank() &&
                                (endpoint != lastConnectedWsEndpoint || prevConfig.transportMode != TransportMode.LOCAL_WEBSOCKET)
                            ) {
                                lastConnectedWsEndpoint = endpoint
                                lastLanPacketElapsedMs = 0L
                                wsClient.connect(config.serverIp, config.serverPort)
                            }
                        }

                        TransportMode.FIREBASE_CLOUD -> {
                            stopSimulation()
                            if (!user.isSignedIn) {
                                firebaseClient?.disconnect()
                                lastConnectedCloudKey = ""
                                lastServerCloudTelemetry = null
                                lastCloudServerElapsedMs = 0L
                                lastCloudConnectStartedElapsedMs = 0L
                                _connectionState.value = ConnectionState.AUTH_REQUIRED
                            } else {
                                val cloudKey = "${user.uid}|${config.deviceId.trim()}|${config.esp32AuthUid.trim()}"
                                if (cloudKey != lastConnectedCloudKey || prevConfig.transportMode != TransportMode.FIREBASE_CLOUD) {
                                    lastConnectedCloudKey = cloudKey
                                    lastServerCloudTelemetry = null
                                    lastCloudServerElapsedMs = 0L
                                    lastCloudConnectStartedElapsedMs = SystemClock.elapsedRealtime()
                                    firebaseClient?.connectDevice(config.deviceId, config.esp32AuthUid)
                                }
                            }
                        }
                    }
                }
        }

        // 4. Collect Local LAN WebSocket telemetry (direct mode OR auto-failover backup)
        viewModelScope.launch {
            wsClient.events.collect { event ->
                val mode = _appConfig.value.transportMode
                val acceptLan = mode == TransportMode.LOCAL_WEBSOCKET ||
                    (mode == TransportMode.FIREBASE_CLOUD && lanFailoverActive)
                if (!acceptLan) return@collect
                if (event is TransportEvent.RawJsonMessage) {
                    val ack = withContext(Dispatchers.Default) {
                        TelemetryJsonParser.parseCommandAck(event.json)
                    }
                    if (ack != null) {
                        handleCommandStatus(cmdId = ack.cmdId, status = ack.status, transportLabel = "LAN")
                        return@collect
                    }
                    val parsed = withContext(Dispatchers.Default) {
                        TelemetryJsonParser.parseJsonTelemetry(event.json, _appConfig.value.calibration)
                    } ?: return@collect
                    handleLiveTelemetry(
                        incoming = parsed,
                        source = ActiveLinkSource.LOCAL_LAN,
                        latencyMs = 18L,
                        isFailover = (mode == TransportMode.FIREBASE_CLOUD)
                    )
                }
            }
        }

        // 5. Collect Firebase Cloud Firestore telemetry, pairing diagnostics, calibration & command status
        firebaseClient?.let { fb ->
            viewModelScope.launch {
                fb.connectionState.collect { state ->
                    if (_appConfig.value.transportMode == TransportMode.FIREBASE_CLOUD && !lanFailoverActive) {
                        _connectionState.value = state
                    }
                }
            }
            viewModelScope.launch {
                fb.pairingDiagnostics.collect { diag ->
                    _pairingDiagnostics.value = diag
                }
            }
            viewModelScope.launch {
                fb.events.collect { event ->
                    if (_appConfig.value.transportMode != TransportMode.FIREBASE_CLOUD) return@collect
                    when (event) {
                        is TransportEvent.CloudTelemetrySnapshot -> handleCloudTelemetry(event)
                        is TransportEvent.CloudCalibrationSnapshot -> {
                            if (event.calibration != _appConfig.value.calibration) {
                                prefsRepo.updateCalibration(event.calibration)
                            }
                        }
                        is TransportEvent.CloudCommandStatus -> handleCloudCommandStatus(event)
                        is TransportEvent.TransportError -> {
                            recordActivityLog("CLOUD ERROR: ${event.message}", "WARNING")
                        }
                        is TransportEvent.RawJsonMessage -> Unit
                    }
                }
            }
        }
    }

    // --- 10-Second Monotonic Watchdog + Seamless Cloud <-> LAN Auto-Failover ---
    private fun startWatchdogAndFailoverTicker() {
        watchdogJob?.cancel()
        watchdogJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                val now = SystemClock.elapsedRealtime()
                val cfg = _appConfig.value

                when (cfg.transportMode) {
                    TransportMode.SIMULATOR -> {
                        if (simulatedWifiDropped) {
                            val staleSec = if (lastSimPacketElapsedMs > 0L) {
                                ((now - lastSimPacketElapsedMs) / 1000L).coerceAtLeast(1L)
                            } else 11L
                            val offline = staleSec > OFFLINE_WATCHDOG_SEC
                            _watchdogState.value = WatchdogState(offline, staleSec, lastSimPacketElapsedMs, true)
                            if (offline) {
                                _systemMetrics.value = SystemMetrics(0L, ActiveLinkSource.OFFLINE, false)
                            }
                        } else {
                            _watchdogState.value = WatchdogState(false, 0L, now, false)
                        }
                    }

                    TransportMode.LOCAL_WEBSOCKET -> {
                        val staleMs = if (lastLanPacketElapsedMs > 0L) now - lastLanPacketElapsedMs else Long.MAX_VALUE
                        val staleSec = if (lastLanPacketElapsedMs > 0L) staleMs / 1000L else 0L
                        val offline = wsClient.connectionState.value != ConnectionState.CONNECTED || staleMs > ScadaSafetyEngine.LAN_WATCHDOG_MS
                        _connectionState.value = wsClient.connectionState.value
                        _watchdogState.value = WatchdogState(offline, staleSec, lastLanPacketElapsedMs, false)
                        _systemMetrics.value = _systemMetrics.value.copy(
                            activeLink = if (offline) ActiveLinkSource.OFFLINE else ActiveLinkSource.LOCAL_LAN,
                            failoverActive = false
                        )
                    }

                    TransportMode.FIREBASE_CLOUD -> {
                        val cloudAgeMs = if (lastCloudServerElapsedMs > 0L) now - lastCloudServerElapsedMs else Long.MAX_VALUE
                        val lanAgeMs = if (lastLanPacketElapsedMs > 0L) now - lastLanPacketElapsedMs else Long.MAX_VALUE
                        val cloudFresh = _authUser.value.isSignedIn && cloudAgeMs <= ScadaSafetyEngine.CLOUD_WATCHDOG_MS
                        val lanFresh = lanFailoverActive && lanAgeMs <= ScadaSafetyEngine.LAN_WATCHDOG_MS

                        // Only initiate Cloud -> LAN auto-failover after Cloud has either gone stale (>15s)
                        // OR failed to deliver its first snapshot within the 12s cold-start grace window.
                        val cloudStalled = lastCloudServerElapsedMs > 0L && cloudAgeMs > ScadaSafetyEngine.CLOUD_WATCHDOG_MS
                        val coldStartTimedOut = lastCloudServerElapsedMs == 0L &&
                            lastCloudConnectStartedElapsedMs > 0L &&
                            (now - lastCloudConnectStartedElapsedMs) >= ScadaSafetyEngine.CLOUD_CONNECT_FAILOVER_GRACE_MS

                        val knownLanIp = _telemetry.value.system.localIp.ifBlank { cfg.serverIp }.trim()
                        if (_authUser.value.isSignedIn &&
                            !cloudFresh &&
                            (cloudStalled || coldStartTimedOut) &&
                            cfg.autoFailoverEnabled &&
                            ScadaSafetyEngine.isValidEsp32LocalIp(knownLanIp) &&
                            !lanFailoverActive
                        ) {
                            lanFailoverActive = true
                            wsClient.connect(knownLanIp, cfg.serverPort)
                            recordActivityLog("Cloud stale — initiating automatic LOCAL LAN failover ($knownLanIp)", "WARNING")
                        }

                        when {
                            cloudFresh -> {
                                _watchdogState.value = WatchdogState(false, cloudAgeMs / 1000L, lastCloudServerElapsedMs, false)
                            }
                            lanFresh -> {
                                _watchdogState.value = WatchdogState(false, lanAgeMs / 1000L, lastLanPacketElapsedMs, false)
                                _connectionState.value = ConnectionState.CONNECTED
                                _systemMetrics.value = SystemMetrics(18L, ActiveLinkSource.LOCAL_LAN, failoverActive = true)
                            }
                            else -> {
                                val latest = maxOf(lastCloudServerElapsedMs, lastLanPacketElapsedMs)
                                val staleSec = if (latest > 0L) ((now - latest) / 1000L).coerceAtLeast(0L) else 0L
                                _watchdogState.value = WatchdogState(true, staleSec, latest, false)
                                _systemMetrics.value = SystemMetrics(0L, ActiveLinkSource.OFFLINE, failoverActive = lanFailoverActive)
                            }
                        }
                    }
                }

                // Live Dry-Run Protection Monitor (Pump ON & flow < 0.2 L/min for > 5 seconds)
                // On real hardware ESP32 Core 1 trips at 5s; wait +2s grace before synthesizing a local fallback fault.
                if (!_watchdogState.value.isOffline) {
                    val cur = _telemetry.value
                    val (nextDrySec, tripped) = ScadaSafetyEngine.evaluateDryRun(
                        pumpOn = cur.relays.pump,
                        flowRateLpm = cur.flowRateLpm,
                        previousElapsedSec = dryRunSecondsTracker
                    )
                    dryRunSecondsTracker = nextDrySec
                    val shouldSynthesizeLocalTrip = if (cfg.transportMode == TransportMode.SIMULATOR) {
                        tripped
                    } else {
                        nextDrySec > ScadaSafetyEngine.DRY_RUN_TRIP_SECONDS + 2
                    }
                    if (shouldSynthesizeLocalTrip && !cur.faults.active) {
                        val faulted = cur.copy(
                            fsmState = FsmState.FAULT,
                            faults = FaultStatus(
                                active = true,
                                code = FaultCode.DRY_RUN_FAULT,
                                message = FaultCode.DRY_RUN_FAULT.defaultMessage
                            ),
                            dryRunElapsedSec = nextDrySec
                        )
                        _telemetry.value = faulted
                        recordActivityLog("DRY_RUN_FAULT: Pump IN3 ON with flow < 0.2 L/min for ${nextDrySec}s", "FAULT")
                        mirrorCriticalEvent("DRY_RUN_FAULT", faulted.faults.displayMessage(), faulted)
                    } else if (nextDrySec != cur.dryRunElapsedSec) {
                        _telemetry.value = cur.copy(dryRunElapsedSec = nextDrySec)
                    }
                }

                // Evaluate offline watchdog transitions through NotificationIntelligenceEngine
                if (hasReceivedAnyLivePacket && _watchdogState.value.isOffline) {
                    evaluateNotificationsForTelemetry(
                        telemetry = _telemetry.value,
                        watchdog = _watchdogState.value,
                        activeLink = _systemMetrics.value.activeLink
                    )
                }
            }
        }
    }

    private fun handleCloudTelemetry(event: TransportEvent.CloudTelemetrySnapshot) {
        val accepted = ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
            isFromCache = event.isFromCache,
            previousServerTelemetry = lastServerCloudTelemetry,
            incoming = event.telemetry
        )
        if (!accepted) {
            if (event.isFromCache && !hasReceivedAnyLivePacket) {
                _telemetry.value = event.telemetry
            }
            return
        }

        lastServerCloudTelemetry = event.telemetry

        // Auto-return from Local LAN failover back to Cloud Sync!
        if (lanFailoverActive) {
            lanFailoverActive = false
            wsClient.disconnect()
            recordActivityLog("CLOUD SYNC restored automatically — closed LAN failover socket", "INFO")
            emitToast("Cloud Sync restored")
        }

        handleLiveTelemetry(
            incoming = event.telemetry,
            source = ActiveLinkSource.CLOUD_SYNC,
            latencyMs = event.latencyMs,
            isFailover = false
        )
    }

    private fun handleLiveTelemetry(
        incoming: TelemetryData,
        source: ActiveLinkSource,
        latencyMs: Long,
        isFailover: Boolean
    ) {
        val now = SystemClock.elapsedRealtime()
        val prev = _telemetry.value
        val smoothed = ScadaSafetyEngine.smoothLevelEma(
            previous = prev.smoothedLevelPercent,
            incoming = incoming.levelPercent,
            hasPrevious = hasReceivedAnyLivePacket
        )
        val enriched = incoming.copy(
            smoothedLevelPercent = smoothed,
            dryRunElapsedSec = if (incoming.relays.pump && incoming.flowRateLpm < ScadaSafetyEngine.DRY_RUN_FLOW_THRESHOLD_LPM) {
                dryRunSecondsTracker
            } else 0
        )

        hasReceivedAnyLivePacket = true
        when (source) {
            ActiveLinkSource.CLOUD_SYNC -> {
                lastCloudServerElapsedMs = now
                // Auto-persist ESP32's live Wi-Fi IPv4 address for seamless Local LAN failover & reconnect
                val discoveredIp = incoming.system.localIp.trim()
                val currentSavedIp = _appConfig.value.serverIp.trim()
                if (ScadaSafetyEngine.isValidEsp32LocalIp(discoveredIp) &&
                    discoveredIp != currentSavedIp &&
                    discoveredIp != lastAutoSavedLanIp
                ) {
                    lastAutoSavedLanIp = discoveredIp
                    val savedPort = _appConfig.value.serverPort
                    viewModelScope.launch(Dispatchers.IO) {
                        prefsRepo.updateServerEndpoint(discoveredIp, savedPort)
                    }
                    recordActivityLog("Auto-saved ESP32 LAN IP ($discoveredIp) from Cloud telemetry", "INFO")
                }
            }
            ActiveLinkSource.LOCAL_LAN -> lastLanPacketElapsedMs = now
            ActiveLinkSource.SIMULATOR -> lastSimPacketElapsedMs = now
            ActiveLinkSource.OFFLINE -> Unit
        }

        _watchdogState.value = WatchdogState(isOffline = false, staleSeconds = 0L, lastSeenElapsedMs = now, simulatedOffline = false)
        _systemMetrics.value = SystemMetrics(latencyMs = latencyMs, activeLink = source, failoverActive = isFailover)
        _telemetry.value = enriched

        // Reconcile pending Hardware-ACK command against live ESP32 state
        val pendingKey = _pendingControl.value
        val pendingPayload = pendingCommandPayload
        if (pendingKey != null && pendingPayload != null &&
            (now - pendingSentElapsedMs) >= 120L &&
            ScadaSafetyEngine.isCommandConfirmed(pendingKey, pendingPayload, enriched)
        ) {
            clearPendingControl()
        }

        // Audit state/fault transitions
        val cal = _appConfig.value.calibration
        val prevFault = prev.effectiveFault(cal)
        val nextFault = enriched.effectiveFault(cal)
        if (enriched.fsmState != prev.fsmState) {
            recordActivityLog("FSM -> ${enriched.fsmState.wireName} (${"%.1f".format(enriched.levelPercent)}%)", "FSM")
        }
        if (nextFault.active && (!prevFault.active || nextFault.code != prevFault.code)) {
            recordActivityLog("${nextFault.code.wireName}: ${nextFault.displayMessage()}", "FAULT")
            mirrorCriticalEvent(nextFault.code.wireName, nextFault.displayMessage(), enriched)
        }

        persistSnapshotThrottled(enriched, now)

        evaluateNotificationsForTelemetry(
            telemetry = enriched,
            watchdog = _watchdogState.value,
            activeLink = source
        )
    }

    private fun handleCloudCommandStatus(statusEvent: TransportEvent.CloudCommandStatus) {
        handleCommandStatus(
            cmdId = statusEvent.cmdId,
            status = statusEvent.status,
            transportLabel = "CLOUD"
        )
    }

    private fun handleCommandStatus(cmdId: String, status: String, transportLabel: String) {
        val activePayload = pendingCommandPayload ?: return
        if (cmdId != activePayload.cmdId) return
        clearPendingControl()
        if (status == "EXECUTED") {
            emitToast("ESP32 confirmed command")
        } else {
            emitToast("ESP32 rejected command — check hardware interlocks")
            recordActivityLog("ESP32 REJECTED [$transportLabel] command [$cmdId]", "WARNING")
        }
    }

    // --- Hardware-ACK Optimistic Controls (Adaptive 6.5s Cloud / 3.5s LAN Timeout Rollback) ---

    fun setSystemMode(targetMode: SystemMode) {
        if (targetMode == SystemMode.SAFE_LOCK) return
        if (_watchdogState.value.isOffline) {
            emitToast("Hardware Offline — mode switching locked.")
            return
        }
        val current = _telemetry.value
        val activeFault = current.effectiveFault(_appConfig.value.calibration)
        if (current.isSafeLock || activeFault.active) {
            emitToast("Safe Lock active — reset fault before switching mode.")
            return
        }
        val key = if (targetMode == SystemMode.MANUAL) PendingControlKey.MODE_MANUAL else PendingControlKey.MODE_AUTO
        dispatchUnifiedCommand(
            controlKey = key,
            mode = targetMode,
            relays = current.relays,
            emergencyStop = false,
            resetFault = false,
            calibration = _appConfig.value.calibration,
            logLabel = "Mode -> ${targetMode.wireName}"
        )
    }

    fun toggleRelay(channel: RelayChannel, desiredOn: Boolean) {
        val current = _telemetry.value
        val guard = ScadaSafetyEngine.validateRelayToggle(
            channel = channel,
            desiredOn = desiredOn,
            telemetry = current,
            calibration = _appConfig.value.calibration,
            isOffline = _watchdogState.value.isOffline
        )
        if (guard is CommandGuardResult.Blocked) {
            emitToast(guard.toastMessage)
            guard.logMessage?.let { recordActivityLog(it, guard.logType) }
            return
        }

        val key = when (channel) {
            RelayChannel.IN_VALVE -> PendingControlKey.IN_VALVE
            RelayChannel.OUT_VALVE -> PendingControlKey.OUT_VALVE
            RelayChannel.PUMP -> PendingControlKey.PUMP
            RelayChannel.AUX -> PendingControlKey.AUX
        }
        val nextRelays = current.relays.withChannel(channel, desiredOn)
        dispatchUnifiedCommand(
            controlKey = key,
            mode = SystemMode.MANUAL,
            relays = nextRelays,
            emergencyStop = false,
            resetFault = false,
            calibration = _appConfig.value.calibration,
            logLabel = "${channel.channelLabel} (${channel.gpioLabel}) -> ${if (desiredOn) "ON" else "OFF"}"
        )
    }

    fun triggerEmergencyStop() {
        cancelActiveMacro()
        clearPendingControl()
        val current = _telemetry.value
        dispatchUnifiedCommand(
            controlKey = PendingControlKey.EMERGENCY_STOP,
            mode = SystemMode.MANUAL,
            relays = current.relays.allOff(),
            emergencyStop = true,
            resetFault = false,
            calibration = _appConfig.value.calibration,
            logLabel = "EMERGENCY STOP (ALL RELAYS OFF)",
            bypassPendingLock = true
        )
        mirrorCriticalEvent("EMERGENCY_STOP", "Operator triggered 1-tap Emergency Stop (All Off)", current)
    }

    fun resetFaultLockout() {
        cancelActiveMacro()
        val current = _telemetry.value
        dryRunSecondsTracker = 0
        _isAlarmMuted.value = false
        dispatchUnifiedCommand(
            controlKey = PendingControlKey.RESET_FAULT,
            mode = SystemMode.AUTO,
            relays = current.relays.allOff(),
            emergencyStop = false,
            resetFault = true,
            calibration = _appConfig.value.calibration,
            logLabel = "RESET FAULT LOCKOUT",
            bypassPendingLock = true
        )
        mirrorCriticalEvent("RESET_FAULT", "Operator acknowledged and reset active fault lockout", current)
        acknowledgeCriticalAlerts()
    }

    fun saveCalibration(calibration: TankCalibration) {
        val error = calibration.validate()
        if (error != null) {
            emitToast(error)
            return
        }
        val safe = calibration.sanitized()
        val hStr = ScadaSafetyEngine.formatCalibrationNumber(safe.tankHeightCm)
        val bStr = ScadaSafetyEngine.formatCalibrationNumber(safe.blindSpotCm)
        val capStr = ScadaSafetyEngine.formatCalibrationNumber(safe.tankCapacityLiters)
        val startStr = ScadaSafetyEngine.formatCalibrationNumber(safe.autoFillStartPct)
        val stopStr = ScadaSafetyEngine.formatCalibrationNumber(safe.autoFillStopPct)
        viewModelScope.launch {
            prefsRepo.updateCalibration(safe)
            val cfg = _appConfig.value
            val cloudSaved = if (cfg.transportMode == TransportMode.FIREBASE_CLOUD && _authUser.value.isSignedIn) {
                firebaseClient?.saveCalibration(cfg.deviceId, safe)?.isSuccess == true
            } else {
                false
            }
            recordActivityLog(
                "CALIBRATION saved: H=${hStr}cm, Blind=${bStr}cm, Cap=${capStr}L (${startStr}%–${stopStr}%)",
                "INFO"
            )
            mirrorCriticalEvent(
                "CALIBRATION_UPDATE",
                "Tank calibration synced (${hStr}cm / ${capStr}L)",
                _telemetry.value
            )
            val calSummary = "H=${hStr}cm • Blind=${bStr}cm • ${capStr}L (${startStr}%–${stopStr}%)"
            dispatchExplicitNotification(
                NotificationEvent(
                    dedupKey = "SYNC_CALIBRATION_SAVED",
                    title = "Tank Calibration Synced",
                    body = "Ultrasonic bounds saved ($calSummary) and queued for ESP32.",
                    category = NotificationCategory.SYSTEM_SYNC,
                    severity = NotificationSeverity.INFO,
                    telemetrySnapshot = NotificationIntelligenceEngine.formatTelemetryPill(_telemetry.value),
                    targetTab = NotificationTargetTab.SETTINGS,
                    inlineAction = NotificationInlineAction.VIEW,
                    isActiveCritical = false
                )
            )
            if (!_watchdogState.value.isOffline) {
                dispatchUnifiedCommand(
                    controlKey = PendingControlKey.CALIBRATION,
                    mode = if (_telemetry.value.mode == SystemMode.MANUAL) SystemMode.MANUAL else SystemMode.AUTO,
                    relays = _telemetry.value.relays,
                    emergencyStop = false,
                    resetFault = false,
                    calibration = safe,
                    logLabel = "Sync Calibration -> ESP32"
                )
            } else if (cloudSaved) {
                emitToast("Calibration saved locally & to Cloud (syncs when ESP32 reconnects)")
            } else {
                emitToast("Calibration saved locally (syncs when connected)")
            }
        }
    }

    fun startSafeFillMacro() {
        if (activeMacroJob?.isActive == true) return
        val cur = _telemetry.value
        val cal = _appConfig.value.calibration
        if (_watchdogState.value.isOffline) {
            emitToast("Hardware Offline — reconnect first.")
            return
        }
        if (cur.effectiveFault(cal).active) {
            emitToast("Reset active fault before starting fill.")
            return
        }
        if (cur.levelPercent >= ScadaSafetyEngine.OVERFLOW_PUMP_BLOCK_PCT) {
            emitToast("Tank is already >= 98% full.")
            return
        }

        activeMacroJob = viewModelScope.launch {
            try {
                _activeMacroStatus.value = "Starting Safe Fill (Inlet + Pump)..."
                val relays = cur.relays.copy(inValve = true, pump = true)
                dispatchUnifiedCommand(
                    controlKey = PendingControlKey.PUMP,
                    mode = SystemMode.MANUAL,
                    relays = relays,
                    emergencyStop = false,
                    resetFault = false,
                    calibration = cal,
                    logLabel = "Safe Fill Macro (MANUAL + IN1 + IN3)"
                )
                val ackWindowMs = ScadaSafetyEngine.ackTimeoutMsFor(
                    _appConfig.value.transportMode,
                    _systemMetrics.value.activeLink
                )
                withTimeoutOrNull(ackWindowMs) {
                    _telemetry.first { it.relays.inValve && it.relays.pump }
                }
            } finally {
                _activeMacroStatus.value = null
            }
        }
    }

    private fun dispatchUnifiedCommand(
        controlKey: PendingControlKey,
        mode: SystemMode,
        relays: RelayStates,
        emergencyStop: Boolean,
        resetFault: Boolean,
        calibration: TankCalibration,
        logLabel: String,
        bypassPendingLock: Boolean = false
    ) {
        if (_pendingControl.value != null && !bypassPendingLock) return

        val cmdId = UUID.randomUUID().toString()
        val payload = ScadaCommandPayload(
            cmdId = cmdId,
            mode = if (mode == SystemMode.MANUAL) SystemMode.MANUAL else SystemMode.AUTO,
            relays = relays,
            emergencyStop = emergencyStop,
            resetFault = resetFault,
            calibration = calibration.sanitized()
        )

        _pendingControl.value = controlKey
        pendingCommandPayload = payload
        pendingSentElapsedMs = SystemClock.elapsedRealtime()
        recordActivityLog("TX [$logLabel] (${cmdId.take(8)})", "COMMAND")

        val cfg = _appConfig.value
        val activeLink = _systemMetrics.value.activeLink

        commandTimeoutJob?.cancel()
        commandTimeoutJob = viewModelScope.launch {
            when {
                cfg.transportMode == TransportMode.SIMULATOR -> {
                    delay(260L)
                    applySimulatedCommand(payload)
                    clearPendingControl()
                    if (controlKey == PendingControlKey.CALIBRATION) {
                        emitToast("Calibration synced to Bench Simulator")
                    }
                }

                activeLink == ActiveLinkSource.LOCAL_LAN || cfg.transportMode == TransportMode.LOCAL_WEBSOCKET -> {
                    val sent = wsClient.sendCommandPayload(payload)
                    if (!sent) {
                        clearPendingControl()
                        emitToast(ACK_TIMEOUT_TOAST)
                        return@launch
                    }
                    awaitHardwareAckTimeout(cmdId, logLabel, ScadaSafetyEngine.LAN_ACK_TIMEOUT_MS)
                }

                else -> {
                    val fb = firebaseClient
                    if (fb == null || !_authUser.value.isSignedIn) {
                        clearPendingControl()
                        emitToast("Sign in with Google to send Firebase Cloud commands.")
                        return@launch
                    }
                    val sent = fb.sendCommandPayload(payload)
                    if (!sent) {
                        clearPendingControl()
                        emitToast(ACK_TIMEOUT_TOAST)
                        return@launch
                    }
                    awaitHardwareAckTimeout(cmdId, logLabel, ScadaSafetyEngine.CLOUD_ACK_TIMEOUT_MS)
                }
            }
        }
    }

    private suspend fun awaitHardwareAckTimeout(cmdId: String, logLabel: String, timeoutMs: Long) {
        delay(timeoutMs)
        if (pendingCommandPayload?.cmdId == cmdId) {
            val secLabel = "%.1fs".format(timeoutMs / 1000.0)
            clearPendingControl()
            emitToast(ACK_TIMEOUT_TOAST)
            recordActivityLog("ACK TIMEOUT (${timeoutMs}ms) [$logLabel] — reverted to ESP32 state", "WARNING")
            dispatchExplicitNotification(
                NotificationEvent(
                    dedupKey = "SYNC_ACK_TIMEOUT",
                    title = "Command ACK Timeout ($secLabel)",
                    body = "ESP32 did not confirm [$logLabel]. Control state reverted to live hardware.",
                    category = NotificationCategory.SYSTEM_SYNC,
                    severity = NotificationSeverity.HIGH,
                    telemetrySnapshot = NotificationIntelligenceEngine.formatTelemetryPill(_telemetry.value),
                    targetTab = NotificationTargetTab.SETTINGS,
                    inlineAction = NotificationInlineAction.VIEW,
                    isActiveCritical = false
                )
            )
        }
    }

    private fun clearPendingControl() {
        commandTimeoutJob?.cancel()
        commandTimeoutJob = null
        pendingCommandPayload = null
        pendingSentElapsedMs = 0L
        _pendingControl.value = null
    }

    fun muteAlarm() {
        _isAlarmMuted.value = true
        alarmEngine.stop()
        acknowledgeCriticalAlerts()
        emitToast("Alarm muted — fault monitoring remains active")
    }

    fun executeSmartAction(action: SmartQuickAction) {
        when (action) {
            SmartQuickAction.START_FILL -> startSafeFillMacro()
            SmartQuickAction.EMERGENCY_STOP -> triggerEmergencyStop()
            SmartQuickAction.RESUME_AUTO -> setSystemMode(SystemMode.AUTO)
            SmartQuickAction.RESET_FAULT -> resetFaultLockout()
            SmartQuickAction.RECONNECT -> reconnectNow()
            SmartQuickAction.START_BENCH_SIM -> selectTransportMode(TransportMode.SIMULATOR)
            SmartQuickAction.GOOGLE_SIGN_IN -> Unit // Handled by MainActivity CredentialManager
        }
    }

    // --- Settings, Auth & Bench Simulator Controls ---

    fun toggleProMode(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.updateProMode(enabled) }
    }

    fun selectTransportMode(mode: TransportMode) {
        viewModelScope.launch {
            cancelActiveMacro()
            clearPendingControl()
            prefsRepo.updateTransportMode(mode)
            recordActivityLog("Transport switched -> ${mode.shortLabel}", "INFO")
            emitToast("Transport: ${mode.shortLabel}")
        }
    }

    fun updateDeviceId(deviceId: String) {
        val clean = deviceId.trim()
        if (!AquaFirebaseClient.DEVICE_ID_REGEX.matches(clean)) {
            emitToast("Device ID must use letters, digits, '_' or '-' (1–128 chars)")
            return
        }
        viewModelScope.launch {
            prefsRepo.updateDeviceId(clean)
            emitToast("Device ID saved: $clean")
        }
    }

    fun updateEsp32AuthUid(uid: String) {
        val clean = uid.trim()
        if (clean.length > 128) {
            emitToast("ESP32 Auth UID is too long")
            return
        }
        viewModelScope.launch {
            prefsRepo.updateEsp32AuthUid(clean)
            if (_authUser.value.isSignedIn && firebaseClient != null) {
                val res = firebaseClient.updateAuthorizedEsp32Uid(_appConfig.value.deviceId, clean)
                if (res.isSuccess) emitToast("ESP32 UID synced to Firestore allowlist")
                else emitToast("Saved locally — cloud sync error")
            } else {
                emitToast("ESP32 UID saved")
            }
        }
    }

    fun updateServerEndpoint(ip: String, port: Int) {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) {
            emitToast("Enter a valid ESP32 Local IP address")
            return
        }
        viewModelScope.launch {
            prefsRepo.updateServerEndpoint(cleanIp, port)
            emitToast("Local LAN endpoint saved ($cleanIp)")
        }
    }

    fun switchToDiscoveredLan(ip: String) {
        val targetIp = ip.trim().ifBlank { _appConfig.value.serverIp.trim() }
        if (targetIp.isEmpty()) {
            emitToast("No ESP32 Local IP discovered yet")
            return
        }
        viewModelScope.launch {
            val port = _appConfig.value.serverPort
            prefsRepo.updateServerEndpoint(targetIp, port)
            if (_appConfig.value.transportMode == TransportMode.LOCAL_WEBSOCKET) {
                wsClient.connect(targetIp, port)
                emitToast("Reconnecting Local LAN ($targetIp)...")
            } else {
                prefsRepo.updateTransportMode(TransportMode.LOCAL_WEBSOCKET)
                recordActivityLog("Switched to Local LAN WebSocket ($targetIp:$port)", "INFO")
                emitToast("Switching to Local LAN ($targetIp)")
            }
        }
    }

    fun updateAuxRelayLabel(label: String) {
        viewModelScope.launch {
            prefsRepo.updateAuxRelayLabel(label)
            emitToast("IN4 Aux relay renamed to '${label.trim().ifEmpty { "Aux / Spare" }}'")
        }
    }

    fun updateAlarmPreferences(soundEnabled: Boolean, hapticsEnabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.updateAlarmPreferences(soundEnabled, hapticsEnabled)
        }
    }

    fun updateAutoFailover(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.updateAutoFailover(enabled)
            if (!enabled && lanFailoverActive) {
                lanFailoverActive = false
                wsClient.disconnect()
            }
        }
    }

    fun runCloudLoopbackTest() {
        val fb = firebaseClient ?: return
        if (!_authUser.value.isSignedIn) {
            emitToast("Sign in with Google first to run Cloud Loopback.")
            return
        }
        if (_isLoopbackRunning.value) return
        viewModelScope.launch {
            _isLoopbackRunning.value = true
            try {
                if (_appConfig.value.transportMode != TransportMode.FIREBASE_CLOUD) {
                    prefsRepo.updateTransportMode(TransportMode.FIREBASE_CLOUD)
                }
                val cfg = _appConfig.value
                val res = fb.writeLoopbackTestTelemetry(
                    deviceId = cfg.deviceId,
                    calibration = cfg.calibration,
                    uptimeSec = _telemetry.value.system.uptimeSec,
                    localIp = cfg.serverIp
                )
                if (res.isSuccess) {
                    emitToast("Cloud Loopback OK -> devices/${cfg.deviceId}/live/telemetry")
                    recordActivityLog("Cloud Loopback telemetry verified", "INFO")
                } else {
                    emitToast("Cloud Loopback failed: ${res.exceptionOrNull()?.message ?: "error"}")
                }
            } finally {
                _isLoopbackRunning.value = false
            }
        }
    }

    fun reconnectNow() {
        val cfg = _appConfig.value
        when (cfg.transportMode) {
            TransportMode.SIMULATOR -> {
                simulatedWifiDropped = false
                lastSimPacketElapsedMs = SystemClock.elapsedRealtime()
                _watchdogState.value = WatchdogState(false, 0L, lastSimPacketElapsedMs, false)
                emitToast("Bench Simulator link restored")
            }
            TransportMode.LOCAL_WEBSOCKET -> {
                wsClient.connect(cfg.serverIp, cfg.serverPort)
                emitToast("Reconnecting Local LAN WebSocket...")
            }
            TransportMode.FIREBASE_CLOUD -> {
                if (_authUser.value.isSignedIn) {
                    firebaseClient?.connectDevice(cfg.deviceId, cfg.esp32AuthUid)
                    emitToast("Reconnecting Cloud Firestore...")
                } else {
                    emitToast("Sign in with Google to connect Cloud Sync")
                }
            }
        }
    }

    fun triggerBenchScenario(scenario: BenchScenario) {
        viewModelScope.launch {
            if (_appConfig.value.transportMode != TransportMode.SIMULATOR) {
                prefsRepo.updateTransportMode(TransportMode.SIMULATOR)
            }
            simScenario = scenario
            simulatedWifiDropped = (scenario == BenchScenario.ESP32_OFFLINE)
            val cal = _appConfig.value.calibration
            val nowWall = System.currentTimeMillis()
            val cur = _telemetry.value

            val next = when (scenario) {
                BenchScenario.LIVE_FILLING -> {
                    dryRunSecondsTracker = 0
                    val lvl = 42.0f
                    val dist = cal.computeDistanceForLevel(lvl)
                    cur.copy(
                        levelPercent = lvl,
                        distanceCm = dist,
                        waterDepthCm = cal.computeWaterDepthCm(dist),
                        volumeLiters = cal.computeVolumeLiters(lvl),
                        flowRateLpm = 4.8f,
                        sessionLiters = 12.4f,
                        dailyTotalLiters = cur.dailyTotalLiters.coerceAtLeast(124.0f),
                        mode = SystemMode.AUTO,
                        fsmState = FsmState.FILLING,
                        relays = RelayStates(inValve = true, outValve = false, pump = true, aux = false),
                        faults = FaultStatus(false, FaultCode.NONE, ""),
                        system = cur.system.copy(rssiDbm = -56, localIp = _appConfig.value.serverIp, timestamp = nowWall)
                    )
                }

                BenchScenario.LIVE_DRAINING -> {
                    dryRunSecondsTracker = 0
                    val lvl = 74.0f
                    val dist = cal.computeDistanceForLevel(lvl)
                    cur.copy(
                        levelPercent = lvl,
                        distanceCm = dist,
                        waterDepthCm = cal.computeWaterDepthCm(dist),
                        volumeLiters = cal.computeVolumeLiters(lvl),
                        flowRateLpm = 3.4f,
                        sessionLiters = 8.2f,
                        mode = SystemMode.AUTO,
                        fsmState = FsmState.DRAINING,
                        relays = RelayStates(inValve = false, outValve = true, pump = false, aux = false),
                        faults = FaultStatus(false, FaultCode.NONE, ""),
                        system = cur.system.copy(rssiDbm = -59, timestamp = nowWall)
                    )
                }

                BenchScenario.DRY_RUN_FAULT -> {
                    dryRunSecondsTracker = 6
                    val lvl = 38.5f
                    val dist = cal.computeDistanceForLevel(lvl)
                    cur.copy(
                        levelPercent = lvl,
                        distanceCm = dist,
                        waterDepthCm = cal.computeWaterDepthCm(dist),
                        volumeLiters = cal.computeVolumeLiters(lvl),
                        flowRateLpm = 0.05f,
                        mode = SystemMode.SAFE_LOCK,
                        fsmState = FsmState.FAULT,
                        relays = RelayStates(inValve = false, outValve = false, pump = false, aux = false),
                        faults = FaultStatus(true, FaultCode.DRY_RUN_FAULT, FaultCode.DRY_RUN_FAULT.defaultMessage),
                        system = cur.system.copy(timestamp = nowWall)
                    )
                }

                BenchScenario.ULTRASONIC_BLIND_SPOT -> {
                    val dist = (cal.blindSpotCm - 5f).coerceAtLeast(12f)
                    cur.copy(
                        levelPercent = 100f,
                        distanceCm = dist,
                        waterDepthCm = cal.computeWaterDepthCm(dist),
                        volumeLiters = cal.tankCapacityLiters,
                        flowRateLpm = 0f,
                        mode = SystemMode.SAFE_LOCK,
                        fsmState = FsmState.FAULT,
                        relays = RelayStates(false, false, false, false),
                        faults = FaultStatus(
                            true,
                            FaultCode.ULTRASONIC_BLIND_SPOT,
                            "Water ${"%.1f".format(dist)} cm from AJ-SR04T probe (< ${cal.blindSpotCm.toInt()} cm blind zone)."
                        ),
                        system = cur.system.copy(timestamp = nowWall)
                    )
                }

                BenchScenario.ULTRASONIC_TIMEOUT -> {
                    cur.copy(
                        distanceCm = 0f,
                        flowRateLpm = 0f,
                        mode = SystemMode.SAFE_LOCK,
                        fsmState = FsmState.FAULT,
                        relays = RelayStates(false, false, false, false),
                        faults = FaultStatus(true, FaultCode.ULTRASONIC_TIMEOUT, FaultCode.ULTRASONIC_TIMEOUT.defaultMessage),
                        system = cur.system.copy(timestamp = nowWall)
                    )
                }

                BenchScenario.OVERFLOW_RISK -> {
                    val lvl = 98.6f
                    val dist = cal.computeDistanceForLevel(lvl)
                    cur.copy(
                        levelPercent = lvl,
                        distanceCm = dist,
                        waterDepthCm = cal.computeWaterDepthCm(dist),
                        volumeLiters = cal.computeVolumeLiters(lvl),
                        flowRateLpm = 0f,
                        mode = SystemMode.MANUAL,
                        fsmState = FsmState.FULL,
                        relays = RelayStates(inValve = true, outValve = false, pump = false, aux = false),
                        faults = FaultStatus(false, FaultCode.NONE, ""),
                        system = cur.system.copy(timestamp = nowWall)
                    )
                }

                BenchScenario.ESP32_OFFLINE -> {
                    lastSimPacketElapsedMs = SystemClock.elapsedRealtime() - 12_000L
                    _watchdogState.value = WatchdogState(isOffline = true, staleSeconds = 12L, lastSeenElapsedMs = lastSimPacketElapsedMs, simulatedOffline = true)
                    _systemMetrics.value = SystemMetrics(0L, ActiveLinkSource.OFFLINE, false)
                    emitToast("Bench Test: Simulated ESP32 Heartbeat Loss (>10s)")
                    return@launch
                }
            }

            handleLiveTelemetry(next, ActiveLinkSource.SIMULATOR, latencyMs = 8L, isFailover = false)
            emitToast("Bench Test: ${scenario.title}")
        }
    }

    private fun startBenchSimulator() {
        stopSimulation()
        val cal = _appConfig.value.calibration
        val startLvl = 64.5f
        val startDist = cal.computeDistanceForLevel(startLvl)
        val initial = TelemetryData(
            levelPercent = startLvl,
            smoothedLevelPercent = startLvl,
            distanceCm = startDist,
            waterDepthCm = cal.computeWaterDepthCm(startDist),
            volumeLiters = cal.computeVolumeLiters(startLvl),
            flowRateLpm = 4.8f,
            sessionLiters = 18.4f,
            dailyTotalLiters = 142.0f,
            mode = SystemMode.AUTO,
            fsmState = FsmState.FILLING,
            relays = RelayStates(inValve = true, outValve = false, pump = true, aux = false),
            faults = FaultStatus(false, FaultCode.NONE, ""),
            system = SystemTelemetry(
                rssiDbm = -58,
                uptimeSec = 18420L,
                core0LoadPct = 22,
                core1LoadPct = 14,
                localIp = _appConfig.value.serverIp.ifBlank { "192.168.1.105" },
                oledOnline = true,
                timestamp = System.currentTimeMillis()
            )
        )
        handleLiveTelemetry(initial, ActiveLinkSource.SIMULATOR, latencyMs = 8L, isFailover = false)

        simulationJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                if (simulatedWifiDropped) continue
                simTickCounter++
                val cur = _telemetry.value
                val activeCal = _appConfig.value.calibration

                val rippleCm = (sin(simTickCounter * 0.9) * 0.35).toFloat()
                var nextLevel = cur.levelPercent
                var nextFlow = cur.flowRateLpm
                var nextSession = cur.sessionLiters
                var nextDaily = cur.dailyTotalLiters
                var nextFsm = cur.fsmState
                var nextRelays = cur.relays

                if (!cur.faults.active) {
                    if (cur.relays.pump && cur.relays.inValve) {
                        nextFlow = 4.6f + (sin(simTickCounter * 0.5) * 0.25).toFloat()
                        val deltaLiters = nextFlow / 60f
                        nextSession += deltaLiters
                        nextDaily += deltaLiters
                        nextLevel = (cur.levelPercent + (deltaLiters / activeCal.tankCapacityLiters) * 100f * 14f)
                            .coerceAtMost(100f)
                        nextFsm = FsmState.FILLING
                        val autoStopTarget = minOf(activeCal.autoFillStopPct, ScadaSafetyEngine.OVERFLOW_PUMP_BLOCK_PCT)
                        if (cur.mode == SystemMode.AUTO && nextLevel >= autoStopTarget) {
                            nextRelays = nextRelays.copy(inValve = false, pump = false)
                            nextFlow = 0f
                            nextFsm = FsmState.FULL
                        } else if (nextLevel >= ScadaSafetyEngine.OVERFLOW_PUMP_BLOCK_PCT) {
                            nextRelays = nextRelays.copy(inValve = false, pump = false)
                            nextFlow = 0f
                            nextFsm = FsmState.FULL
                        }
                    } else if (cur.relays.outValve) {
                        nextFlow = 3.2f + (sin(simTickCounter * 0.6) * 0.2).toFloat()
                        val deltaLiters = nextFlow / 60f
                        nextSession += deltaLiters
                        nextDaily += deltaLiters
                        nextLevel = (cur.levelPercent - (deltaLiters / activeCal.tankCapacityLiters) * 100f * 12f)
                            .coerceAtLeast(5f)
                        nextFsm = FsmState.DRAINING
                        if (cur.mode == SystemMode.AUTO) {
                            val nextOut = ScadaSafetyEngine.resolveAutoOutletValve(nextLevel, nextRelays.outValve)
                            nextRelays = nextRelays.copy(outValve = nextOut)
                            if (nextLevel <= activeCal.autoFillStartPct) {
                                nextRelays = nextRelays.copy(inValve = true, pump = true, outValve = nextOut)
                                nextFsm = FsmState.FILLING
                            } else if (!nextOut) {
                                nextFlow = 0f
                                nextFsm = FsmState.IDLE
                            }
                        }
                    } else {
                        nextFlow = 0f
                        if (cur.mode == SystemMode.AUTO && nextLevel >= ScadaSafetyEngine.AUTO_OUTLET_REOPEN_PCT && simScenario == BenchScenario.LIVE_DRAINING) {
                            nextRelays = nextRelays.copy(outValve = true)
                            nextFsm = FsmState.DRAINING
                        } else {
                            nextFsm = if (nextLevel >= activeCal.autoFillStopPct) FsmState.FULL else FsmState.IDLE
                        }
                    }
                }

                val dist = if (cur.faults.code == FaultCode.ULTRASONIC_TIMEOUT) {
                    0f
                } else if (cur.faults.code == FaultCode.ULTRASONIC_BLIND_SPOT) {
                    cur.distanceCm
                } else {
                    (activeCal.computeDistanceForLevel(nextLevel) + rippleCm).coerceAtLeast(activeCal.blindSpotCm)
                }

                val nextTelemetry = cur.copy(
                    levelPercent = nextLevel,
                    distanceCm = dist,
                    waterDepthCm = activeCal.computeWaterDepthCm(dist),
                    volumeLiters = activeCal.computeVolumeLiters(nextLevel),
                    flowRateLpm = nextFlow,
                    sessionLiters = nextSession,
                    dailyTotalLiters = nextDaily,
                    fsmState = nextFsm,
                    relays = nextRelays,
                    system = cur.system.copy(
                        rssiDbm = -56 - (simTickCounter % 5),
                        uptimeSec = cur.system.uptimeSec + 1L,
                        core0LoadPct = 18 + (simTickCounter % 9),
                        core1LoadPct = 11 + (simTickCounter % 6),
                        timestamp = System.currentTimeMillis()
                    )
                )
                handleLiveTelemetry(nextTelemetry, ActiveLinkSource.SIMULATOR, latencyMs = 8L, isFailover = false)
            }
        }
    }

    private fun applySimulatedCommand(payload: ScadaCommandPayload) {
        val cur = _telemetry.value
        val next = when {
            payload.emergencyStop -> cur.copy(
                mode = SystemMode.MANUAL,
                fsmState = FsmState.IDLE,
                relays = RelayStates(false, false, false, false),
                flowRateLpm = 0f
            )
            payload.resetFault -> {
                val cal = payload.calibration
                val safeLvl = cur.levelPercent.coerceIn(15f, 85f)
                val safeDist = cal.computeDistanceForLevel(safeLvl)
                cur.copy(
                    levelPercent = safeLvl,
                    distanceCm = safeDist,
                    waterDepthCm = cal.computeWaterDepthCm(safeDist),
                    volumeLiters = cal.computeVolumeLiters(safeLvl),
                    mode = SystemMode.AUTO,
                    fsmState = FsmState.IDLE,
                    faults = FaultStatus(false, FaultCode.NONE, ""),
                    dryRunElapsedSec = 0
                )
            }
            payload.mode == SystemMode.AUTO -> {
                val shouldFill = cur.levelPercent <= payload.calibration.autoFillStartPct
                val nextOut = ScadaSafetyEngine.resolveAutoOutletValve(cur.levelPercent, cur.relays.outValve)
                cur.copy(
                    mode = SystemMode.AUTO,
                    fsmState = if (shouldFill) FsmState.FILLING else if (nextOut) FsmState.DRAINING else FsmState.IDLE,
                    relays = if (shouldFill) {
                        cur.relays.copy(inValve = true, pump = true, outValve = nextOut)
                    } else {
                        cur.relays.copy(inValve = false, pump = false, outValve = nextOut)
                    }
                )
            }
            else -> cur.copy(
                mode = SystemMode.MANUAL,
                relays = payload.relays,
                fsmState = when {
                    payload.relays.pump && payload.relays.inValve -> FsmState.FILLING
                    payload.relays.outValve -> FsmState.DRAINING
                    else -> FsmState.IDLE
                }
            )
        }
        handleLiveTelemetry(next, ActiveLinkSource.SIMULATOR, latencyMs = 8L, isFailover = false)
    }

    fun setAuthLoading(loading: Boolean) { _isAuthLoading.value = loading }

    fun onAuthToast(message: String) { emitToast(message) }

    fun prepareForSignOut() {
        cancelActiveMacro()
        clearPendingControl()
        val installId = _appConfig.value.fcmInstallId
        if (installId.isNotBlank()) {
            viewModelScope.launch(Dispatchers.IO) {
                firebaseClient?.deleteFcmToken(installId)
            }
        }
        firebaseClient?.disconnect()
        lastConnectedCloudKey = ""
        lastFcmSyncedKey = ""
        lastServerCloudTelemetry = null
        lastCloudServerElapsedMs = 0L
        lastCloudConnectStartedElapsedMs = 0L
        _connectionState.value = ConnectionState.AUTH_REQUIRED
    }

    fun clearActivityLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { dao.clearLogs() }
            emitToast("Event console cleared")
        }
    }

    // --- Real-Time Notification Engine, Inbox, Floating Pill & Bench-Test Lab ---

    fun setHighlightedFault(code: String?) {
        _highlightFaultCode.value = code?.takeIf { it.isNotBlank() && it != "NONE" }
    }

    fun dismissFloatingBanner() {
        floatingDismissJob?.cancel()
        floatingDismissJob = null
        _floatingBanner.value = null
    }

    fun markNotificationRead(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { notificationDao.markRead(id) }
        }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { notificationDao.markAllRead() }
        }
    }

    fun deleteNotification(entity: NotificationEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { notificationDao.deleteById(entity.id) }
        }
    }

    fun restoreNotification(entity: NotificationEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { notificationDao.insert(entity.copy(id = 0L)) }
        }
    }

    fun clearReadNotifications() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { notificationDao.clearReadSafe() }
            emitToast("Cleared read notifications (active critical faults preserved)")
        }
    }

    fun updateNotificationPreferences(prefs: NotificationPreferences) {
        viewModelScope.launch {
            prefsRepo.updateNotificationPreferences(prefs)
            if (!prefs.liveActivityEnabled) {
                notificationManager.dismissLiveActivity()
            }
        }
    }

    fun toggleAlwaysOnMonitor(enabled: Boolean) {
        viewModelScope.launch {
            val updated = _appConfig.value.notifications.copy(alwaysOnMonitorEnabled = enabled)
            prefsRepo.updateNotificationPreferences(updated)
            if (enabled) {
                AquaScadaMonitorService.start(getApplication())
                emitToast("Always-On Real-Time Monitor enabled")
            } else {
                AquaScadaMonitorService.stop(getApplication())
                emitToast("Always-On Real-Time Monitor stopped")
            }
        }
    }

    /**
     * Bench-Test Notification Lab #1: Critical Dry-Run Alert (Heads-up + Audio/Haptic + Lockscreen EMERGENCY STOP).
     */
    fun simulateCriticalDryRunNotification() {
        triggerBenchScenario(BenchScenario.DRY_RUN_FAULT)
        val event = NotificationEvent(
            dedupKey = "LAB_DRY_RUN_${System.currentTimeMillis()}",
            title = "Dry-Run Pump Lockout",
            body = "Pump (IN3) ran at 0.05 L/min (< 0.2 L/min) for > 5s. Tap EMERGENCY STOP or inspect supply.",
            category = NotificationCategory.CRITICAL,
            severity = NotificationSeverity.CRITICAL,
            telemetrySnapshot = "38% • 0.0 L/min",
            faultCode = FaultCode.DRY_RUN_FAULT.wireName,
            targetTab = NotificationTargetTab.CONTROLS,
            inlineAction = NotificationInlineAction.STOP_PUMP,
            isActiveCritical = true
        )
        deliverNotificationEvent(event, forceShade = true)
    }

    /**
     * Bench-Test Notification Lab #2: Live Fill Progress (0% -> 100%) determinate progress bar + completion milestone.
     */
    fun simulateLiveFillProgressSequence() {
        liveFillSimJob?.cancel()
        liveFillSimJob = viewModelScope.launch {
            val cap = _appConfig.value.calibration.tankCapacityLiters.toInt().coerceAtLeast(100)
            emitToast("Live Fill Progress simulation started (0% -> 100%)")
            val steps = listOf(0, 18, 36, 54, 72, 88, 100)
            for (pct in steps) {
                val vol = ((pct / 100f) * cap).toInt()
                val remainingMin = ((100 - pct) / 12).coerceAtLeast(1)
                notificationManager.postOrUpdateLiveActivity(
                    LiveActivityState(
                        isFilling = true,
                        levelPercent = pct,
                        volumeLiters = vol,
                        flowRateLpm = if (pct < 100) 4.8f else 0f,
                        etaLabel = if (pct < 100) "~$remainingMin min to full" else "Completing..."
                    )
                )
                delay(900L)
            }
            notificationManager.dismissLiveActivity()
            deliverNotificationEvent(
                NotificationEvent(
                    dedupKey = "LAB_FILL_COMPLETE_${System.currentTimeMillis()}",
                    title = "Tank Reached Full",
                    body = "100% • $cap L ready. Simulated fill cycle completed cleanly.",
                    category = NotificationCategory.WATER_CYCLES,
                    severity = NotificationSeverity.DEFAULT,
                    telemetrySnapshot = "100% • 0.0 L/min",
                    targetTab = NotificationTargetTab.DASHBOARD,
                    inlineAction = NotificationInlineAction.VIEW,
                    isActiveCritical = false
                ),
                forceShade = true
            )
        }
    }

    /**
     * Bench-Test Notification Lab #3: Cloud -> Local LAN Failover Floating Pill + Inbox entry.
     */
    fun simulateFailoverPillNotification() {
        val ip = _appConfig.value.serverIp.ifBlank { "192.168.1.105" }
        deliverNotificationEvent(
            NotificationEvent(
                dedupKey = "LAB_FAILOVER_${System.currentTimeMillis()}",
                title = "Switched to Local LAN Failover",
                body = "Cloud stalled — seamlessly rerouted to ws://$ip/ws with 18 ms latency.",
                category = NotificationCategory.SYSTEM_SYNC,
                severity = NotificationSeverity.INFO,
                telemetrySnapshot = NotificationIntelligenceEngine.formatTelemetryPill(_telemetry.value),
                targetTab = NotificationTargetTab.SETTINGS,
                inlineAction = NotificationInlineAction.VIEW,
                isActiveCritical = false
            ),
            forceShade = true
        )
    }

    /**
     * Bench-Test Notification Lab #4: Smart Leak Advisor grouped notification & Analytics deep-link.
     */
    fun simulateSmartLeakAdvisorNotification() {
        deliverNotificationEvent(
            NotificationEvent(
                dedupKey = "LAB_LEAK_${System.currentTimeMillis()}",
                title = "Possible Leak Detected",
                body = "YF-S201 detected 1.4 L/min continuous flow while Inlet, Outlet & Pump relays are OFF.",
                category = NotificationCategory.SMART_ADVISOR,
                severity = NotificationSeverity.HIGH,
                telemetrySnapshot = "${_telemetry.value.levelPercent.toInt()}% • 1.4 L/min",
                targetTab = NotificationTargetTab.ANALYTICS,
                inlineAction = NotificationInlineAction.VIEW,
                isActiveCritical = false
            ),
            forceShade = true
        )
    }

    private fun evaluateNotificationsForTelemetry(
        telemetry: TelemetryData,
        watchdog: WatchdogState,
        activeLink: ActiveLinkSource
    ) {
        val cal = Calendar.getInstance()
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val evaluation = notificationEngine.evaluateTelemetry(
            telemetry = telemetry,
            calibration = _appConfig.value.calibration,
            watchdog = watchdog,
            activeLink = activeLink,
            prefs = _appConfig.value.notifications,
            nowMs = System.currentTimeMillis(),
            minuteOfDay = minuteOfDay
        )

        evaluation.events.forEach { evt ->
            deliverNotificationEvent(evt, forceShade = false)
        }

        when (val live = evaluation.liveActivity) {
            is LiveActivityDecision.ShowOrUpdate -> notificationManager.postOrUpdateLiveActivity(live.state)
            is LiveActivityDecision.Dismiss -> notificationManager.dismissLiveActivity()
            is LiveActivityDecision.Unchanged -> Unit
        }
    }

    private fun dispatchExplicitNotification(event: NotificationEvent) {
        val cal = Calendar.getInstance()
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val allowed = notificationEngine.evaluateExplicitEvent(
            event = event,
            prefs = _appConfig.value.notifications,
            nowMs = System.currentTimeMillis(),
            minuteOfDay = minuteOfDay
        ) ?: return
        deliverNotificationEvent(allowed, forceShade = false)
    }

    private fun deliverNotificationEvent(event: NotificationEvent, forceShade: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val insertedId = runCatching {
                val id = notificationDao.insert(
                    NotificationEntity(
                        title = event.title,
                        body = event.body,
                        category = event.category.wireName,
                        severity = event.severity.wireName,
                        telemetrySnapshot = event.telemetrySnapshot,
                        faultCode = event.faultCode,
                        targetTab = event.targetTab.route,
                        isRead = false,
                        isAcknowledged = false,
                        isActiveCritical = event.isActiveCritical,
                        timestamp = event.timestampMs
                    )
                )
                notificationDao.pruneOld(MAX_NOTIFICATION_ROWS)
                id
            }.getOrDefault(System.currentTimeMillis())

            val inForeground = AquaNotificationBus.isAppInForeground
            if (inForeground) {
                showFloatingPill(insertedId, event)
            }
            // Post to Android shade when in background, for critical safety alerts, or when explicitly tested in Lab
            if (!inForeground || event.category == NotificationCategory.CRITICAL || forceShade) {
                notificationManager.postEventNotification(event)
            }
        }
    }

    private fun showFloatingPill(id: Long, event: NotificationEvent) {
        val isSticky = event.category == NotificationCategory.CRITICAL
        val banner = FloatingNotificationBanner(
            id = id,
            title = event.title,
            body = event.body,
            category = event.category,
            severity = event.severity,
            telemetrySnapshot = event.telemetrySnapshot,
            faultCode = event.faultCode,
            targetTab = event.targetTab,
            inlineAction = event.inlineAction,
            sticky = isSticky,
            timestampMs = event.timestampMs
        )
        _floatingBanner.value = banner
        floatingDismissJob?.cancel()
        if (!isSticky) {
            floatingDismissJob = viewModelScope.launch {
                delay(FLOATING_PILL_AUTO_DISMISS_MS)
                if (_floatingBanner.value?.id == id) {
                    _floatingBanner.value = null
                }
            }
        }
    }

    private fun acknowledgeCriticalAlerts() {
        if (_floatingBanner.value?.sticky == true) {
            dismissFloatingBanner()
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { notificationDao.acknowledgeAllActiveCritical() }
        }
    }

    private fun syncCurrentFcmToken(deviceId: String) {
        val fb = firebaseClient ?: return
        runCatching {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                if (token.isNullOrBlank()) return@addOnSuccessListener
                viewModelScope.launch(Dispatchers.IO) {
                    val installId = prefsRepo.getOrCreateFcmInstallId()
                    fb.syncFcmToken(installId = installId, token = token, deviceId = deviceId)
                }
            }
        }.onFailure {
            Log.w(TAG, "FCM token retrieval unavailable: ${it.message}")
        }
    }

    private fun persistSnapshotThrottled(data: TelemetryData, nowElapsed: Long) {
        if (nowElapsed - lastSnapshotSavedElapsedMs < 2_000L) return
        lastSnapshotSavedElapsedMs = nowElapsed
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                dao.insertSnapshot(
                    TelemetrySnapshot(
                        timestamp = System.currentTimeMillis(),
                        levelPercent = data.levelPercent,
                        distanceCm = data.distanceCm,
                        waterDepthCm = data.waterDepthCm,
                        volumeLiters = data.volumeLiters,
                        flowRateLpm = data.flowRateLpm,
                        sessionLiters = data.sessionLiters,
                        dailyTotalLiters = data.dailyTotalLiters,
                        mode = data.mode.wireName,
                        fsmState = data.fsmState.wireName,
                        inValve = data.relays.inValve,
                        outValve = data.relays.outValve,
                        pumpOn = data.relays.pump,
                        auxOn = data.relays.aux,
                        faultCode = data.faults.code.wireName
                    )
                )
                if (snapshotInsertCounter.incrementAndGet() % DB_PRUNE_INTERVAL == 0) {
                    dao.pruneSnapshots(MAX_SNAPSHOT_ROWS)
                }
            }
        }
    }

    private fun recordActivityLog(message: String, type: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                dao.insertLog(ActivityLog(message = message, type = type))
                if (logInsertCounter.incrementAndGet() % DB_PRUNE_INTERVAL == 0) {
                    dao.pruneLogs(MAX_LOG_ROWS)
                }
            }
        }
    }

    private fun mirrorCriticalEvent(eventType: String, message: String, telemetry: TelemetryData) {
        val cfg = _appConfig.value
        if (cfg.transportMode != TransportMode.FIREBASE_CLOUD || !_authUser.value.isSignedIn) return
        val fb = firebaseClient ?: return
        viewModelScope.launch(Dispatchers.IO) {
            fb.recordCriticalSafetyEvent(cfg.deviceId, eventType, message, telemetry)
        }
    }

    private fun cancelActiveMacro() {
        activeMacroJob?.cancel()
        activeMacroJob = null
        _activeMacroStatus.value = null
    }

    private fun stopSimulation() {
        simulationJob?.cancel()
        simulationJob = null
    }

    private fun emitToast(message: String) {
        _toastEvents.tryEmit(message)
    }

    override fun onCleared() {
        super.onCleared()
        cancelActiveMacro()
        floatingDismissJob?.cancel()
        liveFillSimJob?.cancel()
        alarmEngine.destroy()
        wsClient.destroy()
        firebaseClient?.destroy()
        stopSimulation()
        watchdogJob?.cancel()
        commandTimeoutJob?.cancel()
    }

    private companion object {
        const val TAG = "AquaIntelVM"
        const val OFFLINE_WATCHDOG_SEC = 10L
        const val FLOATING_PILL_AUTO_DISMISS_MS = 4_500L
        const val ACK_TIMEOUT_TOAST = "Command not acknowledged by ESP32. Check connection."
        const val DB_PRUNE_INTERVAL = 50
        const val MAX_SNAPSHOT_ROWS = 1000
        const val MAX_LOG_ROWS = 300
        const val MAX_NOTIFICATION_ROWS = 250
    }
}
