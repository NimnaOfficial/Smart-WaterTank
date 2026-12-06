package com.example.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.ActivityLog
import com.example.data.local.AquaDatabase
import com.example.data.local.TelemetrySnapshot
import com.example.data.models.FsmState
import com.example.data.models.ProbeStates
import com.example.data.models.QaScenario
import com.example.data.models.ScadaCommand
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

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
    private var commandTimeoutJob: Job? = null

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    // Local Room persistence streams
    val recentSnapshots = dao.getRecentSnapshots()
    val activityLogs = dao.getRecentLogs()

    // Internal timers & simulation trackers
    private var simulationJob: Job? = null
    private var watchdogJob: Job? = null
    private var lastTelemetryReceivedMs: Long = 0L
    private var simulatedWifiDropped: Boolean = false
    private var simTickCounter: Int = 0
    private var lastConnectedEndpoint: String = ""
    private var lastSnapshotSavedMs: Long = 0L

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
                        lastTelemetryReceivedMs = 0L
                        wsClient.connect(config.serverIp, config.serverPort)
                    }
                }
            }
        }

        viewModelScope.launch {
            wsClient.messages.collect { msg ->
                handleIncomingMessage(msg)
            }
        }
    }

    // --- Offline Heartbeat Watchdog (1s ticker, >6s stale threshold) ---
    private fun startWatchdogTicker() {
        watchdogJob?.cancel()
        watchdogJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val now = System.currentTimeMillis()
                val config = _appConfig.value

                if (config.simulationMode) {
                    if (simulatedWifiDropped) {
                        val staleSec = if (lastTelemetryReceivedMs > 0L) {
                            ((now - lastTelemetryReceivedMs) / 1000L).coerceAtLeast(1L)
                        } else {
                            7L
                        }
                        _watchdogState.value = WatchdogState(
                            isOffline = staleSec >= OFFLINE_STALE_SEC,
                            staleSeconds = staleSec,
                            lastSeenMs = lastTelemetryReceivedMs,
                            simulatedOffline = true
                        )
                    } else {
                        _watchdogState.value = WatchdogState(
                            isOffline = false,
                            staleSeconds = 0L,
                            lastSeenMs = now,
                            simulatedOffline = false
                        )
                    }
                } else {
                    val conn = wsClient.connectionState.value
                    val staleSec = if (lastTelemetryReceivedMs > 0L) {
                        ((now - lastTelemetryReceivedMs) / 1000L).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    val isStale = lastTelemetryReceivedMs > 0L && (now - lastTelemetryReceivedMs) > OFFLINE_STALE_MS
                    val isOffline = conn != ConnectionState.CONNECTED || isStale || lastTelemetryReceivedMs == 0L
                    _watchdogState.value = WatchdogState(
                        isOffline = isOffline,
                        staleSeconds = staleSec,
                        lastSeenMs = lastTelemetryReceivedMs,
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
        val now = System.currentTimeMillis()
        lastTelemetryReceivedMs = now
        _watchdogState.value = WatchdogState(
            isOffline = false,
            staleSeconds = 0L,
            lastSeenMs = now,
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
        val firmwareProbeFault = obj.optBoolean("probeFault", false)
        val clientProbeFault = probes.hasImpossibleWiringFault(useFive)
        val effectiveProbeFault = firmwareProbeFault || clientProbeFault
        val dryRunFault = obj.optBoolean("dryRunFault", false) || fsmState == FsmState.STATE_DRY_RUN_FAULT
        val flowLpm = (if (obj.has("flowLPM")) obj.optDouble("flowLPM", 0.0) else obj.optDouble("flowRateLpm", 0.0)).toFloat().coerceAtLeast(0f)
        val totalLiters = obj.optDouble("totalLiters", 0.0).toFloat().coerceAtLeast(0f)
        val pulses = obj.optInt("pulses", (totalLiters * PULSES_PER_LITER).roundToInt())
        val fullStabilitySec = obj.optInt("fullStabilitySec", 0).coerceIn(0, 3)
        val dryRunSec = obj.optInt("dryRunSec", 0).coerceAtLeast(0)
        val oledLines = parseOledLines(obj.optJSONArray("oledLines"), fsmState, resolvedLevel, flowLpm, inValve, pump, outValve)
        val payloadTimestamp = obj.optLong("timestamp", now)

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
            probeFault = effectiveProbeFault,
            dryRunFault = dryRunFault,
            fullStabilitySec = fullStabilitySec,
            dryRunSec = dryRunSec,
            oledLines = oledLines,
            timestamp = payloadTimestamp
        )

        _telemetry.value = next
        reconcilePendingCommandWithTelemetry(next)
        recordStateTransitionLogs(previous, next, useFive)
        persistSnapshotThrottled(next)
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
        return formatOledLines(fsm, levelPct, flowLpm, inValve, pump, outValve)
    }

    private fun formatOledLines(
        fsm: FsmState,
        levelPct: Int,
        flowLpm: Float,
        inValve: Boolean,
        pump: Boolean,
        outValve: Boolean
    ): List<String> {
        val line1 = "${fsm.shortLabel}: $levelPct% ${"%.1f".format(flowLpm)}L/m"
        val line2 = "IN:${if (inValve) "ON" else "OFF"} PMP:${if (pump) "ON" else "OFF"} OUT:${if (outValve) "ON" else "OFF"}"
        return listOf(line1, line2)
    }

    private fun parseCommandAck(obj: JSONObject) {
        val reqId = obj.optString("requestId", "")
        val ackCmd = obj.optString("command", "")
        val accepted = obj.optBoolean("accepted", true)
        val reason = obj.optString("reason", "OK")

        if (pendingRequestId == null || reqId.isEmpty() || reqId == pendingRequestId) {
            clearPendingCommand()
        }

        if (accepted) {
            emitToast("$ackCmd confirmed")
            recordActivityLog("ACK [$ackCmd]: $reason", "COMMAND")
        } else {
            emitToast("$ackCmd rejected: $reason")
            recordActivityLog("REJECTED [$ackCmd]: $reason", "WARNING")
        }
    }

    private fun reconcilePendingCommandWithTelemetry(data: TelemetryData) {
        val pending = _pendingCommandName.value ?: return
        val confirmed = when (pending) {
            ScadaCommand.AUTO -> data.fsmState != FsmState.STATE_MANUAL_OVERRIDE
            ScadaCommand.OVERRIDE_ON -> data.fsmState == FsmState.STATE_MANUAL_OVERRIDE
            ScadaCommand.STOP_ALL -> !data.pump && !data.inValve && !data.outValve && !data.alarm
            ScadaCommand.RESET -> !data.hasEffectiveDryRunFault && !data.alarm
            ScadaCommand.IN_OPEN -> data.inValve
            ScadaCommand.IN_CLOSE -> !data.inValve
            ScadaCommand.OUT_OPEN -> data.outValve
            ScadaCommand.OUT_CLOSE -> !data.outValve
            ScadaCommand.PUMP_ON -> data.pump
            ScadaCommand.PUMP_OFF -> !data.pump
            ScadaCommand.ALARM_ON -> data.alarm
            ScadaCommand.ALARM_OFF -> !data.alarm
            else -> false
        }
        if (confirmed) {
            clearPendingCommand()
        }
    }

    private fun clearPendingCommand() {
        commandTimeoutJob?.cancel()
        commandTimeoutJob = null
        pendingRequestId = null
        _pendingCommandName.value = null
    }

    private fun recordStateTransitionLogs(previous: TelemetryData, next: TelemetryData, useFive: Boolean) {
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

    private fun persistSnapshotThrottled(data: TelemetryData, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSnapshotSavedMs < 2000L) return
        lastSnapshotSavedMs = now

        viewModelScope.launch(Dispatchers.IO) {
            try {
                dao.insertSnapshot(
                    TelemetrySnapshot(
                        timestamp = now,
                        levelPercent = data.levelPercent,
                        flowRateLpm = data.flowLPM,
                        totalLiters = data.totalLiters,
                        pulses = data.pulses,
                        fsmState = data.fsmState.wireName,
                        inValve = data.inValve,
                        outValve = data.outValve,
                        pumpOn = data.pump,
                        alarm = data.alarm,
                        probeFault = data.probeFault,
                        dryRunFault = data.dryRunFault
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "DB snapshot insert error: ${e.message}")
            }
        }
    }

    private fun recordActivityLog(message: String, type: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                dao.insertLog(ActivityLog(message = message, type = type))
            } catch (e: Exception) {
                Log.e(TAG, "DB log insert error: ${e.message}")
            }
        }
    }

    private fun emitToast(message: String) {
        _toastEvents.tryEmit(message)
    }

    // --- SCADA Command Dispatcher with Safety Interlocks & Anti-Spam Lock ---
    fun dispatchCommand(command: String) {
        // 1. Offline Watchdog Interlock
        if (_watchdogState.value.isOffline) {
            emitToast("ESP32 OFFLINE — Edge Safety Active. Remote commands disabled.")
            return
        }

        // 2. Anti-Spam Debounce Lock (allow STOP ALL to preempt any non-STOP pending lock)
        val currentlyPending = _pendingCommandName.value
        if (currentlyPending != null && command != ScadaCommand.STOP_ALL) {
            return
        }

        val current = _telemetry.value

        // 3. Mode Lockout Interlock for Manual Actuators
        if (ScadaCommand.isManualOnly(command) && !current.isManualOverrideConfirmed) {
            emitToast("Manual controls locked — switch to OVERRIDE ON first.")
            return
        }

        // 4. Dead-Head Pump Guard (Hard-Block PUMP ON while IN_VALVE is closed)
        if (command == ScadaCommand.PUMP_ON && !current.inValve) {
            emitToast("Dead-Head Guard: Open IN VALVE before starting PUMP.")
            recordActivityLog("BLOCKED [PUMP ON]: IN_VALVE is closed (Dead-Head Guard)", "WARNING")
            return
        }

        _pendingCommandName.value = command
        recordActivityLog("TX Command: $command", "COMMAND")

        if (_appConfig.value.simulationMode) {
            commandTimeoutJob?.cancel()
            commandTimeoutJob = viewModelScope.launch {
                delay(350L)
                applySimulatedCommand(command)
                clearPendingCommand()
                emitToast("$command confirmed (SIM)")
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
            emitToast("Endpoint saved: ws://$cleanIp:$port")
            recordActivityLog("Server endpoint updated -> ws://$cleanIp:$port", "INFO")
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
            lastTelemetryReceivedMs = 0L
            wsClient.connect(cfg.serverIp, cfg.serverPort)
            emitToast("Reconnecting to ws://${cfg.serverIp}:${cfg.serverPort}...")
        }
    }

    // --- v13.0 8-State FSM Hardware Simulator & QA Test Deck ---
    fun setSimulatedSteppedLevel(levelPercent: Int) {
        if (!_appConfig.value.simulationMode) return
        val useFive = _appConfig.value.useFiveProbes
        val probes = ProbeStates.forLevel(levelPercent, useFive)
        val current = _telemetry.value

        val updated = if (current.fsmState == FsmState.STATE_MANUAL_OVERRIDE) {
            current.copy(
                levelPercent = levelPercent,
                probes = probes,
                probeFault = false,
                oledLines = formatOledLines(current.fsmState, levelPercent, current.flowLPM, current.inValve, current.pump, current.outValve),
                timestamp = System.currentTimeMillis()
            )
        } else {
            evaluateAutoFsmFromProbes(
                current.copy(levelPercent = levelPercent, probes = probes, probeFault = false),
                useFive
            )
        }

        _telemetry.value = updated
        recordStateTransitionLogs(current, updated, useFive)
        persistSnapshotThrottled(updated, force = true)
    }

    fun triggerQaScenario(scenario: QaScenario) {
        if (!_appConfig.value.simulationMode) {
            emitToast("Enable Simulation Mode to run QA scenarios")
            return
        }
        val useFive = _appConfig.value.useFiveProbes
        val now = System.currentTimeMillis()
        val prev = _telemetry.value
        simulatedWifiDropped = false
        lastTelemetryReceivedMs = now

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
                    oledLines = formatOledLines(FsmState.STATE_FILLING, 40, 4.6f, true, true, true),
                    timestamp = now
                )
            }

            QaScenario.FULL_STABILITY -> {
                val probes = ProbeStates.forLevel(100, useFive)
                prev.copy(
                    levelPercent = 100,
                    probes = probes,
                    flowLPM = 3.8f,
                    fsmState = FsmState.STATE_FILLING,
                    inValve = true,
                    outValve = true,
                    pump = true,
                    alarm = false,
                    probeFault = false,
                    dryRunFault = false,
                    fullStabilitySec = 1,
                    dryRunSec = 0,
                    oledLines = listOf("FULL CHECK: 1/3s", "100% STABILIZING"),
                    timestamp = now
                )
            }

            QaScenario.CRITICAL_LOW -> {
                val lowPct = if (useFive) 10 else 0
                val probes = ProbeStates.forLevel(lowPct, useFive)
                prev.copy(
                    levelPercent = lowPct,
                    probes = probes,
                    flowLPM = 0.0f,
                    fsmState = FsmState.STATE_CRITICAL_LOW,
                    inValve = true,
                    outValve = false, // Locked closed below 20%
                    pump = true,
                    alarm = true,
                    probeFault = false,
                    dryRunFault = false,
                    fullStabilitySec = 0,
                    dryRunSec = 0,
                    oledLines = listOf("CRIT LOW: $lowPct% ALM", "OUT:LOCKED CLOSED"),
                    timestamp = now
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
                    dryRunSec = 61,
                    oledLines = listOf("DRY-RUN FAULT >60s", "FLOW:0.0L/m RESET!"),
                    timestamp = now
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
                    oledLines = listOf("PROBE WIRING FAULT", "P2:DRY < P3:WET!"),
                    timestamp = now
                )
            }

            QaScenario.WIFI_DROP -> {
                simulatedWifiDropped = true
                lastTelemetryReceivedMs = now - 7_000L
                _watchdogState.value = WatchdogState(
                    isOffline = true,
                    staleSeconds = 7L,
                    lastSeenMs = lastTelemetryReceivedMs,
                    simulatedOffline = true
                )
                recordActivityLog("QA Scenario: Simulated ESP32 Wi-Fi drop (>6s stale)", "WARNING")
                emitToast("Simulated Wi-Fi Drop — Offline Watchdog Active")
                return
            }
        }

        _telemetry.value = next
        _watchdogState.value = WatchdogState(isOffline = false, staleSeconds = 0L, lastSeenMs = now)
        recordStateTransitionLogs(prev, next, useFive)
        persistSnapshotThrottled(next, force = true)
        emitToast("QA Scenario active: ${scenario.label}")
    }

    fun restoreSimulatedWifi() {
        simulatedWifiDropped = false
        val now = System.currentTimeMillis()
        lastTelemetryReceivedMs = now
        _watchdogState.value = WatchdogState(isOffline = false, staleSeconds = 0L, lastSeenMs = now)
        recordActivityLog("Simulated ESP32 Wi-Fi link restored", "INFO")
        emitToast("Simulated ESP32 Wi-Fi restored")
    }

    private fun applySimulatedCommand(command: String) {
        val current = _telemetry.value
        val useFive = _appConfig.value.useFiveProbes
        val now = System.currentTimeMillis()

        val updated = when (command) {
            ScadaCommand.STOP_ALL -> current.copy(
                fsmState = FsmState.STATE_IDLE,
                inValve = false,
                outValve = false,
                pump = false,
                alarm = false,
                flowLPM = 0f,
                fullStabilitySec = 0,
                dryRunSec = 0,
                oledLines = listOf("STOP ALL EXECUTED", "ALL ACTUATORS OFF"),
                timestamp = now
            )

            ScadaCommand.OVERRIDE_ON -> current.copy(
                fsmState = FsmState.STATE_MANUAL_OVERRIDE,
                oledLines = formatOledLines(
                    FsmState.STATE_MANUAL_OVERRIDE,
                    current.levelPercent,
                    current.flowLPM,
                    current.inValve,
                    current.pump,
                    current.outValve
                ),
                timestamp = now
            )

            ScadaCommand.AUTO -> evaluateAutoFsmFromProbes(
                current.copy(fsmState = FsmState.STATE_IDLE, timestamp = now),
                useFive
            )

            ScadaCommand.RESET -> {
                val cleanProbes = ProbeStates.forLevel(current.levelPercent, useFive)
                evaluateAutoFsmFromProbes(
                    current.copy(
                        probes = cleanProbes,
                        dryRunFault = false,
                        probeFault = false,
                        alarm = false,
                        dryRunSec = 0,
                        fsmState = FsmState.STATE_IDLE,
                        timestamp = now
                    ),
                    useFive
                )
            }

            ScadaCommand.IN_OPEN -> current.copy(
                inValve = true,
                oledLines = formatOledLines(current.fsmState, current.levelPercent, current.flowLPM, true, current.pump, current.outValve),
                timestamp = now
            )

            ScadaCommand.IN_CLOSE -> {
                // Closing inlet also shuts pump off safely to prevent dead-heading
                current.copy(
                    inValve = false,
                    pump = false,
                    flowLPM = 0f,
                    oledLines = formatOledLines(current.fsmState, current.levelPercent, 0f, false, false, current.outValve),
                    timestamp = now
                )
            }

            ScadaCommand.OUT_OPEN -> current.copy(
                outValve = true,
                oledLines = formatOledLines(current.fsmState, current.levelPercent, current.flowLPM, current.inValve, current.pump, true),
                timestamp = now
            )

            ScadaCommand.OUT_CLOSE -> current.copy(
                outValve = false,
                oledLines = formatOledLines(current.fsmState, current.levelPercent, current.flowLPM, current.inValve, current.pump, false),
                timestamp = now
            )

            ScadaCommand.PUMP_ON -> current.copy(
                pump = true,
                flowLPM = 4.8f,
                oledLines = formatOledLines(current.fsmState, current.levelPercent, 4.8f, current.inValve, true, current.outValve),
                timestamp = now
            )

            ScadaCommand.PUMP_OFF -> current.copy(
                pump = false,
                flowLPM = 0f,
                dryRunSec = 0,
                oledLines = formatOledLines(current.fsmState, current.levelPercent, 0f, current.inValve, false, current.outValve),
                timestamp = now
            )

            ScadaCommand.ALARM_ON -> current.copy(
                alarm = true,
                oledLines = listOf("MANUAL: ALARM ON", "PIEZO BUZZER ACTIVE"),
                timestamp = now
            )

            ScadaCommand.ALARM_OFF -> current.copy(
                alarm = false,
                oledLines = formatOledLines(current.fsmState, current.levelPercent, current.flowLPM, current.inValve, current.pump, current.outValve),
                timestamp = now
            )

            else -> current
        }

        _telemetry.value = updated
        recordStateTransitionLogs(current, updated, useFive)
        persistSnapshotThrottled(updated, force = true)
    }

    private fun evaluateAutoFsmFromProbes(base: TelemetryData, useFive: Boolean): TelemetryData {
        val now = System.currentTimeMillis()
        if (base.hasEffectiveDryRunFault) {
            return base.copy(
                fsmState = FsmState.STATE_DRY_RUN_FAULT,
                inValve = false,
                pump = false,
                outValve = false,
                flowLPM = 0f,
                alarm = true,
                oledLines = listOf("DRY-RUN FAULT >60s", "FLOW:0.0L/m RESET!"),
                timestamp = now
            )
        }
        val level = base.levelPercent
        return when {
            level < 20 -> base.copy(
                fsmState = FsmState.STATE_CRITICAL_LOW,
                inValve = true,
                pump = true,
                outValve = false,
                alarm = true,
                flowLPM = 4.2f,
                fullStabilitySec = 0,
                oledLines = listOf("CRIT LOW: $level% ALM", "OUT:LOCKED CLOSED"),
                timestamp = now
            )

            level <= 40 -> base.copy(
                fsmState = FsmState.STATE_FILLING,
                inValve = true,
                pump = true,
                outValve = true,
                alarm = false,
                flowLPM = 4.6f,
                fullStabilitySec = 0,
                oledLines = formatOledLines(FsmState.STATE_FILLING, level, 4.6f, true, true, true),
                timestamp = now
            )

            level >= 100 -> base.copy(
                fsmState = FsmState.STATE_FULL,
                inValve = false,
                pump = false,
                outValve = true,
                alarm = false,
                flowLPM = 0f,
                fullStabilitySec = 3,
                oledLines = formatOledLines(FsmState.STATE_FULL, 100, 0f, false, false, true),
                timestamp = now
            )

            else -> base.copy(
                fsmState = FsmState.STATE_IDLE,
                inValve = false,
                pump = false,
                outValve = true,
                alarm = false,
                flowLPM = 0f,
                fullStabilitySec = 0,
                oledLines = formatOledLines(FsmState.STATE_IDLE, level, 0f, false, false, true),
                timestamp = now
            )
        }
    }

    private fun realignSimulatedProbes(useFive: Boolean) {
        val current = _telemetry.value
        val updatedProbes = ProbeStates.forLevel(current.levelPercent, useFive)
        _telemetry.value = current.copy(probes = updatedProbes)
    }

    private fun startSimulation() {
        stopSimulation()
        wsClient.disconnect()
        simTickCounter = 0

        simulationJob = viewModelScope.launch {
            val useFive = _appConfig.value.useFiveProbes
            val now = System.currentTimeMillis()
            lastTelemetryReceivedMs = now
            _watchdogState.value = WatchdogState(isOffline = false, staleSeconds = 0L, lastSeenMs = now)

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
                oledLines = formatOledLines(FsmState.STATE_FILLING, 40, 4.6f, true, true, true),
                timestamp = now
            )
            _telemetry.value = initial
            _systemMetrics.value = SystemMetrics(
                latencyMs = 8,
                serverUptime = "SIM v13.0",
                connectedClients = 1,
                uptimeMs = 0L
            )
            persistSnapshotThrottled(initial, force = true)

            while (isActive) {
                delay(1000L)
                if (simulatedWifiDropped) continue

                simTickCounter++
                val tickNow = System.currentTimeMillis()
                lastTelemetryReceivedMs = tickNow

                val cur = _telemetry.value
                val fiveProbes = _appConfig.value.useFiveProbes
                val next = advanceSimulatorTick(cur, fiveProbes, tickNow)
                _telemetry.value = next

                if (next.fsmState != cur.fsmState) {
                    recordStateTransitionLogs(cur, next, fiveProbes)
                }
                if (simTickCounter % 2 == 0) {
                    persistSnapshotThrottled(next)
                }
            }
        }
    }

    private fun advanceSimulatorTick(cur: TelemetryData, useFive: Boolean, now: Long): TelemetryData {
        // Don't auto-mutate fault states or manual override except flow integration
        if (cur.hasEffectiveDryRunFault || cur.hasEffectiveProbeFault(useFive)) {
            return cur.copy(timestamp = now)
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
                oledLines = formatOledLines(cur.fsmState, cur.levelPercent, flow, cur.inValve, cur.pump, cur.outValve),
                timestamp = now
            )
        }

        // Handle 3-second full stability timer at 100%
        if (cur.levelPercent >= 100 && cur.fsmState == FsmState.STATE_FILLING) {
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
                    oledLines = formatOledLines(FsmState.STATE_FULL, 100, 0f, false, false, true),
                    timestamp = now
                )
            } else {
                cur.copy(
                    totalLiters = newTotal,
                    pulses = newPulses,
                    fullStabilitySec = nextStab,
                    oledLines = listOf("FULL CHECK: $nextStab/3s", "100% STABILIZING"),
                    timestamp = now
                )
            }
        }

        // Handle smooth stepped progression during STATE_FILLING every 8 ticks
        if (cur.fsmState == FsmState.STATE_FILLING && simTickCounter % 8 == 0) {
            val steps = ProbeStates.steppedLevels(useFive)
            val currentIdx = steps.indexOfLast { it <= cur.levelPercent }.coerceAtLeast(0)
            val nextLevel = steps.getOrElse(currentIdx + 1) { 100 }
            val nextProbes = ProbeStates.forLevel(nextLevel, useFive)
            val nextStab = if (nextLevel >= 100) 1 else 0
            return cur.copy(
                levelPercent = nextLevel,
                probes = nextProbes,
                totalLiters = newTotal,
                pulses = newPulses,
                fullStabilitySec = nextStab,
                oledLines = if (nextLevel >= 100) {
                    listOf("FULL CHECK: 1/3s", "100% STABILIZING")
                } else {
                    formatOledLines(FsmState.STATE_FILLING, nextLevel, cur.flowLPM, cur.inValve, cur.pump, cur.outValve)
                },
                timestamp = now
            )
        }

        return cur.copy(
            totalLiters = newTotal,
            pulses = newPulses,
            timestamp = now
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
    }
}
