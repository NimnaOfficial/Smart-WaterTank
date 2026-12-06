package com.example.viewmodel

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.ActivityLog
import com.example.data.local.AquaDatabase
import com.example.data.local.TelemetrySnapshot
import com.example.data.models.CommandGuardResult
import com.example.data.models.FsmState
import com.example.data.models.LedStatus
import com.example.data.models.ProbeStates
import com.example.data.models.QaScenario
import com.example.data.models.ScadaCommand
import com.example.data.models.ScadaSafetyEngine
import com.example.data.models.SystemMetrics
import com.example.data.models.TelemetryData
import com.example.data.models.WatchdogState
import com.example.data.preferences.AppConfig
import com.example.data.preferences.AppPreferencesRepository
import com.example.network.AquaWebSocketClient
import com.example.network.ConnectionState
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

@Immutable
data class DashboardUiState(
    val telemetry: TelemetryData = TelemetryData(),
    val watchdog: WatchdogState = WatchdogState(isOffline = true),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val systemMetrics: SystemMetrics = SystemMetrics(),
    val appConfig: AppConfig = AppConfig(),
    val pendingCommand: String? = null,
    val useFiveProbes: Boolean = false,
    val simulationMode: Boolean = false,
    val ledStatus: LedStatus = LedStatus(),
    val hasProbeFault: Boolean = false,
    val hasDryRunFault: Boolean = false,
    val isManualUnlocked: Boolean = false,
    val isPumpOnBlocked: Boolean = false,
    val isInCloseBlocked: Boolean = false
)

class AquaIntelViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = AppPreferencesRepository(application)
    private val db = AquaDatabase.getDatabase(application)
    private val dao = db.aquaDao()
    private val wsClient = AquaWebSocketClient()

    // --- Core State Flows ---
    private val _telemetry = MutableStateFlow(TelemetryData())
    val telemetry: StateFlow<TelemetryData> = _telemetry.asStateFlow()

    val connectionState: StateFlow<ConnectionState> = wsClient.connectionState

    private val _watchdogState = MutableStateFlow(WatchdogState(isOffline = true))
    val watchdogState: StateFlow<WatchdogState> = _watchdogState.asStateFlow()

    private val _systemMetrics = MutableStateFlow(SystemMetrics())
    val systemMetrics: StateFlow<SystemMetrics> = _systemMetrics.asStateFlow()

    private val _appConfig = MutableStateFlow(AppConfig())
    val appConfig: StateFlow<AppConfig> = _appConfig.asStateFlow()

    // Anti-spam debouncing & command reconciliation state
    private val _pendingCommandName = MutableStateFlow<String?>(null)
    val pendingCommandName: StateFlow<String?> = _pendingCommandName.asStateFlow()

    private var pendingRequestId: String? = null
    private var pendingCommandSentElapsedMs: Long = 0L
    private var commandTimeoutJob: Job? = null

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    // Combined @Immutable UI StateFlow with distinctUntilChanged + WhileSubscribed(5s)
    @Suppress("UNCHECKED_CAST")
    val dashboardUiState: StateFlow<DashboardUiState> = combine(
        _telemetry,
        _watchdogState,
        connectionState,
        _systemMetrics,
        _appConfig,
        _pendingCommandName
    ) { values ->
        val tel = values[0] as TelemetryData
        val wd = values[1] as WatchdogState
        val conn = values[2] as ConnectionState
        val metrics = values[3] as SystemMetrics
        val cfg = values[4] as AppConfig
        val pending = values[5] as String?

        val useFive = cfg.useFiveProbes
        val manualUnlocked = tel.isManualOverrideConfirmed && !wd.isOffline
        DashboardUiState(
            telemetry = tel,
            watchdog = wd,
            connectionState = conn,
            systemMetrics = metrics,
            appConfig = cfg,
            pendingCommand = pending,
            useFiveProbes = useFive,
            simulationMode = cfg.simulationMode,
            ledStatus = tel.ledStatus(useFive),
            hasProbeFault = tel.hasEffectiveProbeFault(useFive),
            hasDryRunFault = tel.hasEffectiveDryRunFault,
            isManualUnlocked = manualUnlocked,
            isPumpOnBlocked = manualUnlocked && !tel.inValve && !tel.pump,
            isInCloseBlocked = manualUnlocked && tel.inValve && tel.pump
        )
    }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = DashboardUiState()
        )

    // Local Room persistence streams
    val recentSnapshots = dao.getRecentSnapshots()
    val activityLogs = dao.getRecentLogs()

    // Monotonic clock trackers (immune to phone NTP / timezone jumps)
    private var lastTelemetryElapsedMs: Long = 0L
    private var lastSnapshotSavedElapsedMs: Long = 0L

    // Internal timers & simulator state
    private var simulationJob: Job? = null
    private var watchdogJob: Job? = null
    private var simulatedWifiDropped: Boolean = false
    private var simTickCounter: Int = 0
    private var simBootTicksRemaining: Int = 0
    private var simBootSeq: Int = 1
    private var lastConnectedEndpoint: String = ""

    // Automatic Room DB pruning counters (prune every 50 inserts)
    private val snapshotInsertCounter = AtomicInteger(0)
    private val logInsertCounter = AtomicInteger(0)

    init {
        startWatchdogTicker()

        viewModelScope.launch {
            prefsRepo.appConfig.collect { config ->
                val prevConfig = _appConfig.value
                _appConfig.value = config

                if (config.simulationMode) {
                    if (!prevConfig.simulationMode || simulationJob == null) {
                        simulatedWifiDropped = false
                        startSimulation()
                    } else if (prevConfig.useFiveProbes != config.useFiveProbes) {
                        realignSimulatedProbes(config.useFiveProbes)
                    }
                } else {
                    stopSimulation()
                    simulatedWifiDropped = false
                    val endpoint = "${config.serverIp.trim()}:${config.serverPort}"
                    if (config.serverIp.isNotBlank() && (endpoint != lastConnectedEndpoint || prevConfig.simulationMode)) {
                        lastConnectedEndpoint = endpoint
                        lastTelemetryElapsedMs = 0L
                        wsClient.connect(config.serverIp, config.serverPort)
                    }
                }
            }
        }

        viewModelScope.launch {
            wsClient.messages.collect { msg ->
                // Offload WebSocket JSON deserialization off the Main UI thread
                withContext(Dispatchers.Default) {
                    handleIncomingMessage(msg)
                }
            }
        }
    }

    // --- Monotonic Clock Offline Heartbeat Watchdog (1s ticker, >6s stale threshold) ---
    private fun startWatchdogTicker() {
        watchdogJob?.cancel()
        watchdogJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val nowElapsed = SystemClock.elapsedRealtime()
                val config = _appConfig.value

                if (config.simulationMode) {
                    if (simulatedWifiDropped) {
                        val staleSec = if (lastTelemetryElapsedMs > 0L) {
                            ((nowElapsed - lastTelemetryElapsedMs) / 1000L).coerceAtLeast(1L)
                        } else {
                            7L
                        }
                        _watchdogState.value = WatchdogState(
                            isOffline = staleSec >= OFFLINE_STALE_SEC,
                            staleSeconds = staleSec,
                            lastSeenElapsedMs = lastTelemetryElapsedMs,
                            simulatedOffline = true
                        )
                    } else {
                        _watchdogState.value = WatchdogState(
                            isOffline = false,
                            staleSeconds = 0L,
                            lastSeenElapsedMs = nowElapsed,
                            simulatedOffline = false
                        )
                    }
                } else {
                    val conn = wsClient.connectionState.value
                    val staleSec = if (lastTelemetryElapsedMs > 0L) {
                        ((nowElapsed - lastTelemetryElapsedMs) / 1000L).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    val isStale = lastTelemetryElapsedMs > 0L && (nowElapsed - lastTelemetryElapsedMs) > OFFLINE_STALE_MS
                    val isOffline = conn != ConnectionState.CONNECTED || isStale || lastTelemetryElapsedMs == 0L
                    _watchdogState.value = WatchdogState(
                        isOffline = isOffline,
                        staleSeconds = staleSec,
                        lastSeenElapsedMs = lastTelemetryElapsedMs,
                        simulatedOffline = false
                    )
                }
            }
        }
    }

    // --- Incoming ESP32 Core 0 JSON Parser (/telemetry, /command_ack, /metrics) ---
    private fun handleIncomingMessage(json: String) {
        try {
            val obj = JSONObject(json)
            val type = obj.optString("type", "telemetry")

            when (type) {
                "telemetry" -> parseTelemetryPayload(obj)
                "command_ack" -> parseCommandAck(obj)
                "metrics" -> {
                    _systemMetrics.value = SystemMetrics(
                        latencyMs = obj.optLong("latencyMs", 0L),
                        serverUptime = obj.optString("serverUptime", "--"),
                        connectedClients = obj.optInt("connectedClients", 0),
                        uptimeMs = obj.optLong("uptimeMs", 0L)
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "JSON parse error: ${e.message}")
        }
    }

    private fun parseTelemetryPayload(obj: JSONObject) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        lastTelemetryElapsedMs = nowElapsed
        _watchdogState.value = WatchdogState(
            isOffline = false,
            staleSeconds = 0L,
            lastSeenElapsedMs = nowElapsed,
            simulatedOffline = false
        )

        val previous = _telemetry.value
        val useFive = _appConfig.value.useFiveProbes

        val probesObj = obj.optJSONObject("probes")
        val rawLevel = if (obj.has("levelPercent")) {
            obj.optInt("levelPercent", 0)
        } else {
            obj.optDouble("waterLevelPct", 0.0).roundToInt()
        }.coerceIn(0, 100)

        val probes = if (probesObj != null) {
            ProbeStates(
                p0 = if (probesObj.has("p0") && !probesObj.isNull("p0")) probesObj.optBoolean("p0") else null,
                p1 = probesObj.optBoolean("p1", false),
                p2 = probesObj.optBoolean("p2", false),
                p3 = probesObj.optBoolean("p3", false),
                p4 = probesObj.optBoolean("p4", false)
            )
        } else {
            ProbeStates.forLevel(rawLevel, useFive)
        }

        val resolvedLevel = if (obj.has("levelPercent")) {
            rawLevel
        } else {
            probes.derivedLevelPercent(useFive)
        }

        val fsmState = FsmState.fromWire(obj.optString("fsmState", ""))
        val inValve = obj.optBoolean("inValve", false)
        val outValve = obj.optBoolean("outValve", false)
        val pump = if (obj.has("pump")) obj.optBoolean("pump", false) else obj.optBoolean("pumpOn", false)
        val alarm = obj.optBoolean("alarm", false)

        // Keep probeFault strictly firmware-reported (never overwrite with client cross-check)
        val firmwareProbeFault = obj.optBoolean("probeFault", false)
        val dryRunFault = obj.optBoolean("dryRunFault", false) || fsmState == FsmState.STATE_DRY_RUN_FAULT
        val flowLpm = (if (obj.has("flowLPM")) obj.optDouble("flowLPM", 0.0) else obj.optDouble("flowRateLpm", 0.0))
            .toFloat()
            .coerceAtLeast(0f)
        val totalLiters = obj.optDouble("totalLiters", 0.0).toFloat().coerceAtLeast(0f)
        val pulses = obj.optInt("pulses", (totalLiters * PULSES_PER_LITER).roundToInt())
        val fullStabilitySec = obj.optInt("fullStabilitySec", 0).coerceIn(0, 3)
        val dryRunSec = obj.optInt("dryRunSec", 0).coerceAtLeast(0)
        val oledLines = parseOledLines(obj.optJSONArray("oledLines"), fsmState, resolvedLevel, flowLpm, inValve, pump, outValve)
        // Store ESP32 payload timestamp as metadata only — NEVER compare against phone wall clock
        val payloadTimestamp = obj.optLong("timestamp", nowWall)
        val bootSessionId = obj.optString("bootSessionId", "")
        val deviceIp = obj.optString("deviceIp", "")

        val next = TelemetryData(
            levelPercent = resolvedLevel,
            probes = probes,
            flowLPM = flowLpm,
            totalLiters = totalLiters,
            pulses = pulses,
            fsmState = fsmState,
            inValve = inValve,
            outValve = outValve,
            pump = pump,
            alarm = alarm,
            probeFault = firmwareProbeFault,
            dryRunFault = dryRunFault,
            fullStabilitySec = fullStabilitySec,
            dryRunSec = dryRunSec,
            oledLines = oledLines,
            timestamp = payloadTimestamp,
            bootSessionId = bootSessionId,
            deviceIp = deviceIp
        )

        _telemetry.value = next
        reconcilePendingCommandWithTelemetry(next, nowElapsed)
        recordStateTransitionLogs(previous, next, useFive)
        persistSnapshotThrottled(next, nowElapsed)
    }

    private fun parseOledLines(
        arr: JSONArray?,
        fsm: FsmState,
        levelPct: Int,
        flowLpm: Float,
        inValve: Boolean,
        pump: Boolean,
        outValve: Boolean
    ): List<String> {
        if (arr != null && arr.length() >= 2) {
            return listOf(arr.optString(0, ""), arr.optString(1, ""))
        }
        return ScadaSafetyEngine.formatOledLines(fsm, levelPct, flowLpm, inValve, pump, outValve)
    }

    private fun parseCommandAck(obj: JSONObject) {
        val reqId = obj.optString("requestId", "")
        val ackCmd = obj.optString("command", "")
        val accepted = obj.optBoolean("accepted", true)
        val reason = obj.optString("reason", "OK")

        val activeReqId = pendingRequestId
        // Ignore stale ACKs that do not match the currently awaited requestId
        if (activeReqId != null && reqId.isNotEmpty() && reqId != activeReqId) {
            Log.d(TAG, "Ignoring stale command_ack [$reqId] (awaiting $activeReqId)")
            return
        }

        if (activeReqId != null && (reqId == activeReqId || (reqId.isEmpty() && ackCmd == _pendingCommandName.value))) {
            clearPendingCommand()
        }

        if (accepted) {
            emitToast("$ackCmd confirmed")
            recordActivityLog("ACK [$ackCmd]: $reason", "COMMAND")
        } else {
            emitToast("REJECTED [$ackCmd]: $reason")
            recordActivityLog("REJECTED [$ackCmd]: $reason", "WARNING")
        }
    }

    private fun reconcilePendingCommandWithTelemetry(data: TelemetryData, nowElapsed: Long) {
        val pending = _pendingCommandName.value ?: return
        // Ignore telemetry packets captured before the command could plausibly execute (<100ms)
        if (nowElapsed - pendingCommandSentElapsedMs < MIN_RECONCILE_TELEMETRY_MS) {
            return
        }
        if (ScadaSafetyEngine.isCommandReconciled(pending, data, _appConfig.value.useFiveProbes)) {
            clearPendingCommand()
        }
    }

    private fun clearPendingCommand() {
        commandTimeoutJob?.cancel()
        commandTimeoutJob = null
        pendingRequestId = null
        pendingCommandSentElapsedMs = 0L
        _pendingCommandName.value = null
    }

    private fun recordStateTransitionLogs(previous: TelemetryData, next: TelemetryData, useFive: Boolean) {
        if (next.bootSessionId.isNotEmpty() &&
            previous.bootSessionId.isNotEmpty() &&
            next.bootSessionId != previous.bootSessionId
        ) {
            recordActivityLog("ESP32 reboot detected (new session: ${next.bootSessionId})", "WARNING")
        }
        if (next.fsmState != previous.fsmState) {
            recordActivityLog("FSM -> ${next.fsmState.wireName} (${next.levelPercent}%)", "FSM")
        }
        if (next.hasEffectiveDryRunFault && !previous.hasEffectiveDryRunFault) {
            recordActivityLog(
                "DRY-RUN FAULT: Pump ran ${next.dryRunSec}s with ${"%.1f".format(next.flowLPM)} L/min — Pump locked out",
                "FAULT"
            )
        }
        if (next.hasEffectiveProbeFault(useFive) && !previous.hasEffectiveProbeFault(useFive)) {
            recordActivityLog(
                "PROBE_WIRING_FAULT: ${next.probes.conflictingSummary(useFive)}",
                "FAULT"
            )
        }
        if (next.fsmState == FsmState.STATE_CRITICAL_LOW && previous.fsmState != FsmState.STATE_CRITICAL_LOW) {
            recordActivityLog("CRITICAL LOW (<20%): OUT valve locked closed, Red LED + Buzzer active", "WARNING")
        }
    }

    private fun persistSnapshotThrottled(
        data: TelemetryData,
        nowElapsed: Long = SystemClock.elapsedRealtime(),
        force: Boolean = false
    ) {
        if (!force && nowElapsed - lastSnapshotSavedElapsedMs < 2_000L) return
        lastSnapshotSavedElapsedMs = nowElapsed
        val wallTimestamp = System.currentTimeMillis()
        val useFive = _appConfig.value.useFiveProbes

        viewModelScope.launch(Dispatchers.IO) {
            try {
                dao.insertSnapshot(
                    TelemetrySnapshot(
                        timestamp = wallTimestamp,
                        levelPercent = data.levelPercent,
                        flowRateLpm = data.flowLPM,
                        totalLiters = data.totalLiters,
                        pulses = data.pulses,
                        fsmState = data.fsmState.wireName,
                        inValve = data.inValve,
                        outValve = data.outValve,
                        pumpOn = data.pump,
                        alarm = data.alarm,
                        probeFault = data.hasEffectiveProbeFault(useFive),
                        dryRunFault = data.hasEffectiveDryRunFault
                    )
                )
                if (snapshotInsertCounter.incrementAndGet() % DB_PRUNE_INTERVAL == 0) {
                    dao.pruneSnapshots(MAX_SNAPSHOT_ROWS)
                }
            } catch (e: Exception) {
                Log.e(TAG, "DB snapshot insert error: ${e.message}")
            }
        }
    }

    private fun recordActivityLog(message: String, type: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                dao.insertLog(ActivityLog(message = message, type = type))
                if (logInsertCounter.incrementAndGet() % DB_PRUNE_INTERVAL == 0) {
                    dao.pruneLogs(MAX_LOG_ROWS)
                }
            } catch (e: Exception) {
                Log.e(TAG, "DB log insert error: ${e.message}")
            }
        }
    }

    private fun emitToast(message: String) {
        _toastEvents.tryEmit(message)
    }

    // --- SCADA Command Dispatcher with Bidirectional Safety Interlocks & Anti-Spam Lock ---
    fun dispatchCommand(command: String) {
        // Allow STOP ALL to preempt any non-STOP pending lock
        val currentlyPending = _pendingCommandName.value
        if (currentlyPending != null && command != ScadaCommand.STOP_ALL) {
            return
        }

        val current = _telemetry.value
        when (val guard = ScadaSafetyEngine.validateCommand(command, current, _watchdogState.value.isOffline)) {
            is CommandGuardResult.Blocked -> {
                emitToast(guard.toastMessage)
                guard.logMessage?.let { recordActivityLog(it, guard.logType) }
                return
            }
            CommandGuardResult.Allowed -> Unit
        }

        _pendingCommandName.value = command
        pendingCommandSentElapsedMs = SystemClock.elapsedRealtime()
        recordActivityLog("TX Command: $command", "COMMAND")

        if (_appConfig.value.simulationMode) {
            commandTimeoutJob?.cancel()
            commandTimeoutJob = viewModelScope.launch {
                delay(280L)
                val accepted = applySimulatedCommand(command)
                clearPendingCommand()
                if (accepted) {
                    emitToast("$command confirmed (SIM)")
                }
            }
        } else {
            val reqId = wsClient.sendCommand(command)
            if (reqId == null) {
                clearPendingCommand()
                emitToast("Command failed — WebSocket disconnected.")
                return
            }
            pendingRequestId = reqId

            // 2.5s State Reconciliation Timeout
            commandTimeoutJob?.cancel()
            commandTimeoutJob = viewModelScope.launch {
                delay(COMMAND_TIMEOUT_MS)
                if (_pendingCommandName.value == command && pendingRequestId == reqId) {
                    clearPendingCommand()
                    emitToast("$command failed — no ESP32 confirmation within 2.5s.")
                    recordActivityLog("TIMEOUT [$command]: Reconciled to last ESP32 state", "WARNING")
                }
            }
        }
    }

    // --- Settings & Preferences ---
    fun updateServerEndpoint(ip: String, portText: String) {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) {
            emitToast("Server IP / host cannot be empty")
            return
        }
        val port = portText.trim().toIntOrNull()
        if (port == null || port !in 1..65535) {
            emitToast("Port must be between 1 and 65535")
            return
        }
        viewModelScope.launch {
            prefsRepo.updateServerEndpoint(cleanIp, port)
            val normalizedUrl = AquaWebSocketClient.buildWebSocketUrl(cleanIp, port)
            emitToast("Endpoint saved: $normalizedUrl")
            recordActivityLog("Server endpoint updated -> $normalizedUrl", "INFO")
        }
    }

    fun toggleSimulationMode(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.updateSimulationMode(enabled)
            recordActivityLog(
                if (enabled) "Switched to v13.0 FSM Simulator" else "Switched to Live ESP32 WebSocket",
                "INFO"
            )
        }
    }

    fun toggleUseFiveProbes(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.updateUseFiveProbes(enabled)
            recordActivityLog(
                if (enabled) "Enabled 5-Probe Array (added P0 GPIO 34 @ 10%)"
                else "Switched to 4-Probe Array (P1-P4: 20/40/75/100%)",
                "INFO"
            )
        }
    }

    fun clearActivityLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearLogs()
            emitToast("Activity log cleared")
        }
    }

    fun reconnectNow() {
        val cfg = _appConfig.value
        if (cfg.simulationMode) {
            restoreSimulatedWifi()
        } else if (cfg.serverIp.isNotBlank()) {
            lastTelemetryElapsedMs = 0L
            wsClient.connect(cfg.serverIp, cfg.serverPort)
            val url = AquaWebSocketClient.buildWebSocketUrl(cfg.serverIp, cfg.serverPort)
            emitToast("Reconnecting to $url...")
        }
    }

    // --- v13.0 8-State FSM Hardware Simulator & 10-Case QA Test Deck ---
    fun setSimulatedSteppedLevel(levelPercent: Int) {
        if (!_appConfig.value.simulationMode) return
        val useFive = _appConfig.value.useFiveProbes
        val probes = ProbeStates.forLevel(levelPercent, useFive)
        val current = _telemetry.value
        val nowWall = System.currentTimeMillis()

        // Hardware-faithful two-step Probe Fault recovery:
        // Restoring valid probe geometry fixes the loose wire while keeping the fault banner & alarm latched
        // until the operator explicitly taps RESET!
        val updated = when {
            current.probeFault -> current.copy(
                levelPercent = levelPercent,
                probes = probes,
                inValve = false,
                pump = false,
                outValve = false,
                flowLPM = 0f,
                alarm = true,
                oledLines = listOf("PROBES REPAIRED $levelPercent%", "TAP RESET TO CLEAR"),
                timestamp = nowWall
            )

            current.fsmState == FsmState.STATE_MANUAL_OVERRIDE -> current.copy(
                levelPercent = levelPercent,
                probes = probes,
                oledLines = ScadaSafetyEngine.formatOledLines(
                    current.fsmState, levelPercent, current.flowLPM, current.inValve, current.pump, current.outValve
                ),
                timestamp = nowWall
            )

            else -> ScadaSafetyEngine.evaluateAutoFsm(
                current.copy(levelPercent = levelPercent, probes = probes),
                useFive,
                nowWall
            )
        }

        _telemetry.value = updated
        if (current.probeFault) {
            recordActivityLog("SIM: Valid probe level ($levelPercent%) restored — tap RESET to clear fault latch", "INFO")
            emitToast("Valid probes restored ($levelPercent%) — tap RESET to clear fault")
        }
        recordStateTransitionLogs(current, updated, useFive)
        persistSnapshotThrottled(updated, force = true)
    }

    fun triggerQaScenario(scenario: QaScenario) {
        if (!_appConfig.value.simulationMode) {
            emitToast("Enable Simulation Mode to run QA scenarios")
            return
        }
        val useFive = _appConfig.value.useFiveProbes
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val prev = _telemetry.value
        simulatedWifiDropped = false
        simBootTicksRemaining = 0
        lastTelemetryElapsedMs = nowElapsed

        val next = when (scenario) {
            QaScenario.NORMAL_FILL -> {
                val probes = ProbeStates.forLevel(40, useFive)
                prev.copy(
                    levelPercent = 40,
                    probes = probes,
                    flowLPM = 4.6f,
                    fsmState = FsmState.STATE_FILLING,
                    inValve = true,
                    outValve = true,
                    pump = true,
                    alarm = false,
                    probeFault = false,
                    dryRunFault = false,
                    fullStabilitySec = 0,
                    dryRunSec = 4,
                    oledLines = ScadaSafetyEngine.formatOledLines(FsmState.STATE_FILLING, 40, 4.6f, true, true, true),
                    timestamp = nowWall
                )
            }

            QaScenario.THROTTLING_APPROACH -> {
                val probes = ProbeStates.forLevel(75, useFive)
                prev.copy(
                    levelPercent = 75,
                    probes = probes,
                    flowLPM = 2.2f,
                    fsmState = FsmState.STATE_THROTTLING,
                    inValve = true,
                    outValve = true,
                    pump = true,
                    alarm = false,
                    probeFault = false,
                    dryRunFault = false,
                    fullStabilitySec = 0,
                    dryRunSec = 0,
                    oledLines = ScadaSafetyEngine.formatOledLines(FsmState.STATE_THROTTLING, 75, 2.2f, true, true, true),
                    timestamp = nowWall
                )
            }

            QaScenario.FULL_STABILITY -> {
                val probes = ProbeStates.forLevel(100, useFive)
                prev.copy(
                    levelPercent = 100,
                    probes = probes,
                    flowLPM = 2.2f,
                    fsmState = FsmState.STATE_THROTTLING,
                    inValve = true,
                    outValve = true,
                    pump = true,
                    alarm = false,
                    probeFault = false,
                    dryRunFault = false,
                    fullStabilitySec = 1,
                    dryRunSec = 0,
                    oledLines = listOf("FULL CHECK: 1/3s", "100% STABILIZING"),
                    timestamp = nowWall
                )
            }

            QaScenario.CRITICAL_LOW -> {
                val lowPct = if (useFive) 10 else 0
                val probes = ProbeStates.forLevel(lowPct, useFive)
                prev.copy(
                    levelPercent = lowPct,
                    probes = probes,
                    flowLPM = 4.2f,
                    fsmState = FsmState.STATE_CRITICAL_LOW,
                    inValve = true,
                    outValve = false, // Locked closed below 20%
                    pump = true,
                    alarm = true,
                    probeFault = false,
                    dryRunFault = false,
                    fullStabilitySec = 0,
                    dryRunSec = 0,
                    oledLines = listOf("CRIT LOW: $lowPct% 4.2L/m", "OUT:LOCKED CLOSED"),
                    timestamp = nowWall
                )
            }

            QaScenario.DRY_RUN_COUNTDOWN -> {
                val probes = ProbeStates.forLevel(40, useFive)
                prev.copy(
                    levelPercent = 40,
                    probes = probes,
                    flowLPM = 0.0f,
                    fsmState = FsmState.STATE_FILLING,
                    inValve = true,
                    outValve = true,
                    pump = true,
                    alarm = false,
                    probeFault = false,
                    dryRunFault = false,
                    fullStabilitySec = 0,
                    dryRunSec = 55,
                    oledLines = listOf("NO FLOW! DRY:55/60s", "IN:ON PMP:ON 0.0L/m"),
                    timestamp = nowWall
                )
            }

            QaScenario.DRY_RUN_FAULT -> {
                val probes = ProbeStates.forLevel(20, useFive)
                prev.copy(
                    levelPercent = 20,
                    probes = probes,
                    flowLPM = 0.0f,
                    fsmState = FsmState.STATE_DRY_RUN_FAULT,
                    inValve = false,
                    outValve = false,
                    pump = false,
                    alarm = true,
                    probeFault = false,
                    dryRunFault = true,
                    fullStabilitySec = 0,
                    dryRunSec = 60,
                    oledLines = listOf("DRY-RUN FAULT >60s", "FLOW:0.0L/m RESET!"),
                    timestamp = nowWall
                )
            }

            QaScenario.PROBE_WIRING_FAULT -> {
                // Impossible state: P1 wet (20%), P2 DRY (40%), P3 WET (75%), P4 dry
                val faultProbes = ProbeStates(
                    p0 = if (useFive) true else null,
                    p1 = true,
                    p2 = false,
                    p3 = true,
                    p4 = false
                )
                prev.copy(
                    levelPercent = 75,
                    probes = faultProbes,
                    flowLPM = 0.0f,
                    fsmState = FsmState.STATE_IDLE,
                    inValve = false,
                    outValve = false,
                    pump = false,
                    alarm = true,
                    probeFault = true,
                    dryRunFault = false,
                    fullStabilitySec = 0,
                    dryRunSec = 0,
                    oledLines = listOf("PROBE WIRING FAULT", "P2:DRY < P3:WET!"),
                    timestamp = nowWall
                )
            }

            QaScenario.MANUAL_DEAD_HEAD_TEST -> {
                val probes = ProbeStates.forLevel(40, useFive)
                prev.copy(
                    levelPercent = 40,
                    probes = probes,
                    flowLPM = 0.0f,
                    fsmState = FsmState.STATE_MANUAL_OVERRIDE,
                    inValve = false,
                    outValve = false,
                    pump = false,
                    alarm = false,
                    probeFault = false,
                    dryRunFault = false,
                    fullStabilitySec = 0,
                    dryRunSec = 0,
                    oledLines = listOf("MANUAL OVERRIDE 40%", "TEST DEAD-HEAD LOCK"),
                    timestamp = nowWall
                )
            }

            QaScenario.BOOT_INIT -> {
                simBootSeq++
                simBootTicksRemaining = 2
                val probes = ProbeStates.forLevel(75, useFive)
                prev.copy(
                    levelPercent = 75,
                    probes = probes,
                    flowLPM = 0.0f,
                    fsmState = FsmState.STATE_BOOT,
                    inValve = false,
                    outValve = false,
                    pump = false,
                    alarm = false,
                    probeFault = false,
                    dryRunFault = false,
                    fullStabilitySec = 0,
                    dryRunSec = 0,
                    bootSessionId = "sim-boot-$simBootSeq",
                    deviceIp = "192.168.1.100",
                    oledLines = listOf("AQUAINTEL v13.0 BOOT", "INIT BC547 & RELAYS"),
                    timestamp = nowWall
                )
            }

            QaScenario.WIFI_DROP -> {
                simulatedWifiDropped = true
                lastTelemetryElapsedMs = (nowElapsed - 7_000L).coerceAtLeast(1L)
                _watchdogState.value = WatchdogState(
                    isOffline = true,
                    staleSeconds = 7L,
                    lastSeenElapsedMs = lastTelemetryElapsedMs,
                    simulatedOffline = true
                )
                recordActivityLog("QA Scenario: Simulated ESP32 Wi-Fi drop (>6s stale)", "WARNING")
                emitToast("Simulated Wi-Fi Drop — Offline Watchdog Active")
                return
            }
        }

        _telemetry.value = next
        _watchdogState.value = WatchdogState(isOffline = false, staleSeconds = 0L, lastSeenElapsedMs = nowElapsed)
        recordStateTransitionLogs(prev, next, useFive)
        persistSnapshotThrottled(next, nowElapsed, force = true)
        emitToast("QA Scenario active: ${scenario.label}")
    }

    fun restoreSimulatedWifi() {
        simulatedWifiDropped = false
        val nowElapsed = SystemClock.elapsedRealtime()
        lastTelemetryElapsedMs = nowElapsed
        _watchdogState.value = WatchdogState(isOffline = false, staleSeconds = 0L, lastSeenElapsedMs = nowElapsed)
        recordActivityLog("Simulated ESP32 Wi-Fi link restored", "INFO")
        emitToast("Simulated ESP32 Wi-Fi restored")
    }

    /**
     * Returns true if the simulated command was accepted, false if rejected by Core 1 safety rules.
     */
    private fun applySimulatedCommand(command: String): Boolean {
        val current = _telemetry.value
        val useFive = _appConfig.value.useFiveProbes
        val nowWall = System.currentTimeMillis()

        val updated = when (command) {
            ScadaCommand.STOP_ALL -> ScadaSafetyEngine.applyEmergencyStopAll(current, nowWall)

            ScadaCommand.OVERRIDE_ON -> current.copy(
                fsmState = FsmState.STATE_MANUAL_OVERRIDE,
                alarm = false, // Per v13.0 spec: switching to OVERRIDE ON silences the buzzer
                oledLines = ScadaSafetyEngine.formatOledLines(
                    FsmState.STATE_MANUAL_OVERRIDE,
                    current.levelPercent,
                    current.flowLPM,
                    current.inValve,
                    current.pump,
                    current.outValve
                ),
                timestamp = nowWall
            )

            ScadaCommand.AUTO -> ScadaSafetyEngine.evaluateAutoFsm(
                current.copy(fsmState = FsmState.STATE_IDLE, timestamp = nowWall),
                useFive,
                nowWall
            )

            ScadaCommand.RESET -> {
                // Mirror real ESP32 Core 1 hardware safety: reject RESET while probes remain impossible
                if (current.probes.hasImpossibleWiringFault(useFive)) {
                    val locked = current.copy(
                        inValve = false,
                        pump = false,
                        outValve = false,
                        flowLPM = 0f,
                        probeFault = true,
                        alarm = true,
                        oledLines = listOf("RESET REJECTED!", "FIX PROBE WIRING"),
                        timestamp = nowWall
                    )
                    _telemetry.value = locked
                    emitToast("REJECTED [RESET]: Probe wiring fault still active")
                    recordActivityLog(
                        "REJECTED [RESET]: Probe wiring fault still active (${current.probes.conflictingSummary(useFive)})",
                        "WARNING"
                    )
                    persistSnapshotThrottled(locked, force = true)
                    return false
                }

                // Probes are physically valid -> clear latched dryRunFault / probeFault / alarm and return to AUTO
                ScadaSafetyEngine.evaluateAutoFsm(
                    current.copy(
                        dryRunFault = false,
                        probeFault = false,
                        alarm = false,
                        dryRunSec = 0,
                        fsmState = FsmState.STATE_IDLE,
                        timestamp = nowWall
                    ),
                    useFive,
                    nowWall
                )
            }

            ScadaCommand.IN_OPEN -> current.copy(
                inValve = true,
                oledLines = ScadaSafetyEngine.formatOledLines(
                    current.fsmState, current.levelPercent, current.flowLPM, true, current.pump, current.outValve
                ),
                timestamp = nowWall
            )

            ScadaCommand.IN_CLOSE -> current.copy(
                inValve = false,
                flowLPM = 0f,
                oledLines = ScadaSafetyEngine.formatOledLines(
                    current.fsmState, current.levelPercent, 0f, false, current.pump, current.outValve
                ),
                timestamp = nowWall
            )

            ScadaCommand.OUT_OPEN -> current.copy(
                outValve = true,
                oledLines = ScadaSafetyEngine.formatOledLines(
                    current.fsmState, current.levelPercent, current.flowLPM, current.inValve, current.pump, true
                ),
                timestamp = nowWall
            )

            ScadaCommand.OUT_CLOSE -> current.copy(
                outValve = false,
                oledLines = ScadaSafetyEngine.formatOledLines(
                    current.fsmState, current.levelPercent, current.flowLPM, current.inValve, current.pump, false
                ),
                timestamp = nowWall
            )

            ScadaCommand.PUMP_ON -> current.copy(
                pump = true,
                flowLPM = 4.8f,
                dryRunSec = 0,
                oledLines = ScadaSafetyEngine.formatOledLines(
                    current.fsmState, current.levelPercent, 4.8f, current.inValve, true, current.outValve
                ),
                timestamp = nowWall
            )

            ScadaCommand.PUMP_OFF -> current.copy(
                pump = false,
                flowLPM = 0f,
                dryRunSec = 0,
                oledLines = ScadaSafetyEngine.formatOledLines(
                    current.fsmState, current.levelPercent, 0f, current.inValve, false, current.outValve
                ),
                timestamp = nowWall
            )

            ScadaCommand.ALARM_ON -> current.copy(
                alarm = true,
                oledLines = listOf("MANUAL: ALARM ON", "PIEZO BUZZER ACTIVE"),
                timestamp = nowWall
            )

            ScadaCommand.ALARM_OFF -> current.copy(
                alarm = false,
                oledLines = ScadaSafetyEngine.formatOledLines(
                    current.fsmState, current.levelPercent, current.flowLPM, current.inValve, current.pump, current.outValve
                ),
                timestamp = nowWall
            )

            else -> current
        }

        _telemetry.value = updated
        recordStateTransitionLogs(current, updated, useFive)
        persistSnapshotThrottled(updated, force = true)
        return true
    }

    private fun realignSimulatedProbes(useFive: Boolean) {
        val current = _telemetry.value
        if (current.probes.hasImpossibleWiringFault(useFive)) return
        val updatedProbes = ProbeStates.forLevel(current.levelPercent, useFive)
        _telemetry.value = current.copy(probes = updatedProbes)
    }

    private fun startSimulation() {
        stopSimulation()
        wsClient.disconnect()
        simTickCounter = 0
        simBootTicksRemaining = 0

        simulationJob = viewModelScope.launch {
            val useFive = _appConfig.value.useFiveProbes
            val nowWall = System.currentTimeMillis()
            val nowElapsed = SystemClock.elapsedRealtime()
            lastTelemetryElapsedMs = nowElapsed
            _watchdogState.value = WatchdogState(isOffline = false, staleSeconds = 0L, lastSeenElapsedMs = nowElapsed)

            val initial = TelemetryData(
                levelPercent = 40,
                probes = ProbeStates.forLevel(40, useFive),
                flowLPM = 4.6f,
                totalLiters = 142.5f,
                pulses = (142.5f * PULSES_PER_LITER).roundToInt(),
                fsmState = FsmState.STATE_FILLING,
                inValve = true,
                outValve = true,
                pump = true,
                alarm = false,
                probeFault = false,
                dryRunFault = false,
                fullStabilitySec = 0,
                dryRunSec = 0,
                bootSessionId = "sim-boot-$simBootSeq",
                deviceIp = "192.168.1.100",
                oledLines = ScadaSafetyEngine.formatOledLines(FsmState.STATE_FILLING, 40, 4.6f, true, true, true),
                timestamp = nowWall
            )
            _telemetry.value = initial
            _systemMetrics.value = SystemMetrics(
                latencyMs = 8,
                serverUptime = "SIM v13.0",
                connectedClients = 1,
                uptimeMs = 0L
            )
            persistSnapshotThrottled(initial, nowElapsed, force = true)

            while (isActive) {
                delay(1000L)
                if (simulatedWifiDropped) continue

                simTickCounter++
                val tickWall = System.currentTimeMillis()
                val tickElapsed = SystemClock.elapsedRealtime()
                lastTelemetryElapsedMs = tickElapsed

                val cur = _telemetry.value
                val fiveProbes = _appConfig.value.useFiveProbes
                val next = advanceSimulatorTick(cur, fiveProbes, tickWall)
                _telemetry.value = next

                recordStateTransitionLogs(cur, next, fiveProbes)
                if (simTickCounter % 2 == 0) {
                    persistSnapshotThrottled(next, tickElapsed)
                }
            }
        }
    }

    private fun advanceSimulatorTick(cur: TelemetryData, useFive: Boolean, nowWall: Long): TelemetryData {
        // Handle 2-second STATE_BOOT initialization before transitioning to STATE_IDLE
        if (cur.fsmState == FsmState.STATE_BOOT) {
            if (simBootTicksRemaining > 1) {
                simBootTicksRemaining--
                return cur.copy(timestamp = nowWall)
            }
            simBootTicksRemaining = 0
            return ScadaSafetyEngine.evaluateAutoFsm(
                cur.copy(fsmState = FsmState.STATE_IDLE),
                useFive,
                nowWall
            )
        }

        // Do not auto-mutate active fault latches
        if (cur.hasEffectiveDryRunFault || cur.hasEffectiveProbeFault(useFive)) {
            return cur.copy(timestamp = nowWall)
        }

        // Dry-run watchdog inside simulator: increment dryRunSec whenever pump is running with flow <0.1 L/min
        if (cur.pump && cur.flowLPM < 0.1f) {
            val nextDrySec = cur.dryRunSec + 1
            return if (nextDrySec >= 60) {
                cur.copy(
                    fsmState = FsmState.STATE_DRY_RUN_FAULT,
                    inValve = false,
                    pump = false,
                    outValve = false,
                    flowLPM = 0f,
                    alarm = true,
                    dryRunFault = true,
                    dryRunSec = nextDrySec,
                    oledLines = listOf("DRY-RUN FAULT >60s", "FLOW:0.0L/m RESET!"),
                    timestamp = nowWall
                )
            } else {
                cur.copy(
                    dryRunSec = nextDrySec,
                    oledLines = listOf("NO FLOW! DRY:$nextDrySec/60s", "IN:ON PMP:ON 0.0L/m"),
                    timestamp = nowWall
                )
            }
        }

        val deltaLiters = if (cur.pump && cur.flowLPM > 0f) cur.flowLPM / 60f else 0f
        val newTotal = cur.totalLiters + deltaLiters
        val newPulses = (newTotal * PULSES_PER_LITER).roundToInt()

        if (cur.fsmState == FsmState.STATE_MANUAL_OVERRIDE) {
            val flow = if (cur.pump && cur.inValve) 4.8f else 0f
            return cur.copy(
                flowLPM = flow,
                totalLiters = newTotal,
                pulses = newPulses,
                dryRunSec = 0,
                oledLines = ScadaSafetyEngine.formatOledLines(
                    cur.fsmState, cur.levelPercent, flow, cur.inValve, cur.pump, cur.outValve
                ),
                timestamp = nowWall
            )
        }

        // Handle 3-second full stability timer at 100%
        if (cur.levelPercent >= 100 && (cur.fsmState == FsmState.STATE_FILLING || cur.fsmState == FsmState.STATE_THROTTLING)) {
            val nextStab = (cur.fullStabilitySec + 1).coerceAtMost(3)
            return if (nextStab >= 3) {
                cur.copy(
                    fsmState = FsmState.STATE_FULL,
                    inValve = false,
                    pump = false,
                    outValve = true,
                    flowLPM = 0f,
                    totalLiters = newTotal,
                    pulses = newPulses,
                    fullStabilitySec = 3,
                    dryRunSec = 0,
                    oledLines = ScadaSafetyEngine.formatOledLines(FsmState.STATE_FULL, 100, 0f, false, false, true),
                    timestamp = nowWall
                )
            } else {
                cur.copy(
                    totalLiters = newTotal,
                    pulses = newPulses,
                    fullStabilitySec = nextStab,
                    oledLines = listOf("FULL CHECK: $nextStab/3s", "100% STABILIZING"),
                    timestamp = nowWall
                )
            }
        }

        // Critical Low active refill: pump @ 4.2 L/m, unlock OUT valve and enter STATE_FILLING once >= 20%
        if (cur.fsmState == FsmState.STATE_CRITICAL_LOW && cur.pump && cur.inValve) {
            val flow = 4.2f
            if (simTickCounter % 5 == 0) {
                val steps = ProbeStates.steppedLevels(useFive)
                val currentIdx = steps.indexOfLast { it <= cur.levelPercent }.coerceAtLeast(0)
                val nextLevel = steps.getOrElse(currentIdx + 1) { 20 }
                val nextProbes = ProbeStates.forLevel(nextLevel, useFive)
                return if (nextLevel >= 20) {
                    cur.copy(
                        levelPercent = nextLevel,
                        probes = nextProbes,
                        fsmState = FsmState.STATE_FILLING,
                        outValve = true, // Unlock OUT valve at >= 20%
                        alarm = false,
                        flowLPM = 4.6f,
                        totalLiters = newTotal,
                        pulses = newPulses,
                        oledLines = ScadaSafetyEngine.formatOledLines(FsmState.STATE_FILLING, nextLevel, 4.6f, true, true, true),
                        timestamp = nowWall
                    )
                } else {
                    cur.copy(
                        levelPercent = nextLevel,
                        probes = nextProbes,
                        flowLPM = flow,
                        totalLiters = newTotal,
                        pulses = newPulses,
                        oledLines = listOf("CRIT LOW: $nextLevel% 4.2L/m", "OUT:LOCKED CLOSED"),
                        timestamp = nowWall
                    )
                }
            }
            return cur.copy(
                flowLPM = flow,
                totalLiters = newTotal,
                pulses = newPulses,
                timestamp = nowWall
            )
        }

        // Active Filling / Throttling progression every 6 ticks
        if ((cur.fsmState == FsmState.STATE_FILLING || cur.fsmState == FsmState.STATE_THROTTLING) && simTickCounter % 6 == 0) {
            val steps = ProbeStates.steppedLevels(useFive)
            val currentIdx = steps.indexOfLast { it <= cur.levelPercent }.coerceAtLeast(0)
            val nextLevel = steps.getOrElse(currentIdx + 1) { 100 }
            val nextProbes = ProbeStates.forLevel(nextLevel, useFive)

            return when {
                nextLevel >= 100 -> cur.copy(
                    levelPercent = 100,
                    probes = nextProbes,
                    fsmState = FsmState.STATE_THROTTLING,
                    flowLPM = 2.2f,
                    totalLiters = newTotal,
                    pulses = newPulses,
                    fullStabilitySec = 1,
                    oledLines = listOf("FULL CHECK: 1/3s", "100% STABILIZING"),
                    timestamp = nowWall
                )

                nextLevel >= 75 -> cur.copy(
                    levelPercent = nextLevel,
                    probes = nextProbes,
                    fsmState = FsmState.STATE_THROTTLING,
                    flowLPM = 2.2f,
                    totalLiters = newTotal,
                    pulses = newPulses,
                    oledLines = ScadaSafetyEngine.formatOledLines(FsmState.STATE_THROTTLING, nextLevel, 2.2f, true, true, true),
                    timestamp = nowWall
                )

                else -> cur.copy(
                    levelPercent = nextLevel,
                    probes = nextProbes,
                    fsmState = FsmState.STATE_FILLING,
                    flowLPM = 4.6f,
                    totalLiters = newTotal,
                    pulses = newPulses,
                    oledLines = ScadaSafetyEngine.formatOledLines(FsmState.STATE_FILLING, nextLevel, 4.6f, true, true, true),
                    timestamp = nowWall
                )
            }
        }

        return cur.copy(
            totalLiters = newTotal,
            pulses = newPulses,
            timestamp = nowWall
        )
    }

    private fun stopSimulation() {
        simulationJob?.cancel()
        simulationJob = null
    }

    override fun onCleared() {
        super.onCleared()
        wsClient.destroy()
        stopSimulation()
        watchdogJob?.cancel()
        commandTimeoutJob?.cancel()
    }

    private companion object {
        const val TAG = "AquaIntelVM"
        const val PULSES_PER_LITER = 450f // YF-S201 calibration
        const val OFFLINE_STALE_SEC = 6L
        const val OFFLINE_STALE_MS = 6_000L
        const val COMMAND_TIMEOUT_MS = 2_500L
        const val MIN_RECONCILE_TELEMETRY_MS = 100L
        const val DB_PRUNE_INTERVAL = 50
        const val MAX_SNAPSHOT_ROWS = 1000
        const val MAX_LOG_ROWS = 300
    }
}
