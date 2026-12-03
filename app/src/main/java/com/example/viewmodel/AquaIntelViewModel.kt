package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.AquaFirestoreRepository
import com.example.data.firebase.CloudSyncState
import com.example.data.local.ActivityLog
import com.example.data.local.AquaDao
import com.example.data.local.TelemetrySnapshot
import com.example.data.models.SystemMetrics
import com.example.data.models.TelemetryData
import com.example.data.preferences.AppConfig
import com.example.data.preferences.AppPreferencesRepository
import com.example.network.AquaWebSocketClient
import com.example.network.ConnectionState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

class AquaIntelViewModel(
    private val currentUserId: String,
    private val userDisplayName: String?,
    private val prefsRepo: AppPreferencesRepository,
    private val dao: AquaDao,
    private val firestoreRepo: AquaFirestoreRepository,
    private val wsClient: AquaWebSocketClient = AquaWebSocketClient()
) : ViewModel() {

    // --- State Flows ---
    private val _telemetry = MutableStateFlow(TelemetryData())
    val telemetry: StateFlow<TelemetryData> = _telemetry.asStateFlow()

    val connectionState: StateFlow<ConnectionState> = wsClient.connectionState

    private val _systemMetrics = MutableStateFlow(SystemMetrics())
    val systemMetrics: StateFlow<SystemMetrics> = _systemMetrics.asStateFlow()

    private val _appConfig = MutableStateFlow(AppConfig())
    val appConfig: StateFlow<AppConfig> = _appConfig.asStateFlow()

    private val _pumpMode = MutableStateFlow("AUTO")
    val pumpMode: StateFlow<String> = _pumpMode.asStateFlow()

    private val _isCommandPending = MutableStateFlow(false)
    val isCommandPending: StateFlow<Boolean> = _isCommandPending.asStateFlow()

    private val _pendingCommandName = MutableStateFlow("")
    val pendingCommandName: StateFlow<String> = _pendingCommandName.asStateFlow()

    private val _dutyCycleValveOpen = MutableStateFlow(false)
    val dutyCycleValveOpen: StateFlow<Boolean> = _dutyCycleValveOpen.asStateFlow()

    private val _dutyCycleSecondsLeft = MutableStateFlow(0)
    val dutyCycleSecondsLeft: StateFlow<Int> = _dutyCycleSecondsLeft.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>()
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private val _cloudSyncState = MutableStateFlow<CloudSyncState>(CloudSyncState.Loading)
    val cloudSyncState: StateFlow<CloudSyncState> = _cloudSyncState.asStateFlow()

    // --- Cloud + Local Hybrid Streams (Two-Tier Flow Error Unwrapping) ---
    private val cloudSnapshotsFlow: StateFlow<List<TelemetrySnapshot>> =
        firestoreRepo.observeTelemetrySnapshots(currentUserId, limit = 30L)
            .map { list -> list.map { it.toLocalSnapshot() } }
            .onEach { _cloudSyncState.value = CloudSyncState.Synced }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Cloud snapshot stream error; falling back to Room cache", rootError)
                _cloudSyncState.value = CloudSyncState.Error(
                    rootError.localizedMessage ?: "Cloud sync unavailable (using local cache)"
                )
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList()
            )

    private val cloudLogsFlow: StateFlow<List<ActivityLog>> =
        firestoreRepo.observeActivityLogs(currentUserId, limit = 50L)
            .map { list -> list.map { it.toLocalLog() } }
            .onEach { _cloudSyncState.value = CloudSyncState.Synced }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Cloud logs stream error; falling back to Room cache", rootError)
                _cloudSyncState.value = CloudSyncState.Error(
                    rootError.localizedMessage ?: "Cloud sync unavailable (using local cache)"
                )
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList()
            )

    val recentSnapshots: StateFlow<List<TelemetrySnapshot>> =
        combine(cloudSnapshotsFlow, dao.getRecentSnapshots()) { cloud, local ->
            if (cloud.isNotEmpty()) cloud else local
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val activityLogs: StateFlow<List<ActivityLog>> =
        combine(cloudLogsFlow, dao.getRecentLogs()) { cloud, local ->
            if (cloud.isNotEmpty()) cloud else local
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    // Internal jobs & throttling state
    private var simulationJob: Job? = null
    private var lastCloudSnapshotTimeMs: Long = 0L
    private var lastCloudLeakFlag: Boolean? = null
    private var lastCloudPumpFlag: Boolean? = null
    private var initializedCloudConfig: Boolean = false

    init {
        observeLocalPreferences()
        observeCloudConfig()
        observeWebSocketMessages()
    }

    private fun observeLocalPreferences() {
        viewModelScope.launch {
            prefsRepo.appConfig.collect { config ->
                _appConfig.value = config
                if (config.simulationMode) {
                    startSimulation()
                } else {
                    stopSimulation()
                    if (config.serverIp.isNotBlank()) {
                        wsClient.connect(config.serverIp)
                    } else {
                        Log.e(TAG, "Server IP is blank, cannot connect")
                    }
                }
            }
        }
    }

    private fun observeCloudConfig() {
        viewModelScope.launch {
            firestoreRepo.observeUserConfig(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Cloud config stream error", rootError)
                    _cloudSyncState.value = CloudSyncState.Error(
                        rootError.localizedMessage ?: "Unable to sync settings"
                    )
                }
                .collect { remoteConfig ->
                    if (remoteConfig != null) {
                        _cloudSyncState.value = CloudSyncState.Synced
                        val local = _appConfig.value
                        if (remoteConfig.serverIp.isNotBlank() && remoteConfig.serverIp != local.serverIp) {
                            prefsRepo.updateServerIp(remoteConfig.serverIp)
                        }
                        if (remoteConfig.simulationMode != local.simulationMode) {
                            prefsRepo.updateSimulationMode(remoteConfig.simulationMode)
                        }
                    } else if (!initializedCloudConfig) {
                        initializedCloudConfig = true
                        val local = _appConfig.value
                        val result = firestoreRepo.saveUserConfig(
                            userId = currentUserId,
                            serverIp = local.serverIp.ifBlank { DEFAULT_SERVER_IP },
                            simulationMode = local.simulationMode,
                            displayName = userDisplayName
                        )
                        result.onSuccess {
                            _cloudSyncState.value = CloudSyncState.Synced
                        }.onFailure { err ->
                            _cloudSyncState.value = CloudSyncState.Error(
                                err.localizedMessage ?: "Failed to initialize cloud config"
                            )
                        }
                    }
                }
        }
    }

    private fun observeWebSocketMessages() {
        viewModelScope.launch {
            wsClient.messages.collect { msg ->
                parseTelemetry(msg)
            }
        }
    }

    private fun parseTelemetry(json: String) {
        try {
            val obj = JSONObject(json)
            val type = obj.optString("type", "telemetry")

            when (type) {
                "telemetry" -> {
                    val previous = _telemetry.value
                    val newData = TelemetryData(
                        waterLevelPct = obj.optDouble("waterLevelPct", 0.0).toFloat(),
                        flowRateLpm = obj.optDouble("flowRateLpm", 0.0).toFloat(),
                        totalLiters = obj.optDouble("totalLiters", 0.0).toFloat(),
                        pulses = obj.optInt("pulses", 0),
                        leak = obj.optBoolean("leak", false),
                        pumpOn = obj.optBoolean("pumpOn", false),
                        autoMode = obj.optBoolean("autoMode", true)
                    )
                    _telemetry.value = newData
                    _pumpMode.value = if (newData.autoMode) "AUTO" else "MANUAL"

                    if (newData.leak && !previous.leak) {
                        recordActivityLog(
                            message = "CRITICAL WATER LEAK DETECTED (${newData.pulses} pulses, ${"%.1f".format(newData.flowRateLpm)} L/m)",
                            type = "LEAK"
                        )
                    }

                    persistTelemetrySnapshot(newData)
                }
                "metrics" -> {
                    _systemMetrics.value = SystemMetrics(
                        latencyMs = obj.optLong("latencyMs", 0),
                        serverUptime = obj.optString("serverUptime", "--"),
                        connectedClients = obj.optInt("connectedClients", 0),
                        uptimeMs = obj.optLong("uptimeMs", 0)
                    )
                }
                "command_ack" -> {
                    _isCommandPending.value = false
                    val ackCmd = obj.optString("command", "")
                    viewModelScope.launch {
                        _toastEvents.emit("$ackCmd acknowledged")
                    }
                    recordActivityLog(message = "Command ACK: $ackCmd", type = "COMMAND")
                }
                "duty_cycle" -> {
                    _dutyCycleValveOpen.value = obj.optBoolean("valveOpen", false)
                    _dutyCycleSecondsLeft.value = obj.optInt("secondsLeft", 0)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Parse error: ${e.message}")
        }
    }

    private fun persistTelemetrySnapshot(data: TelemetryData) {
        // 1. Always cache locally in Room for instant offline access
        viewModelScope.launch(Dispatchers.IO) {
            try {
                dao.insertSnapshot(
                    TelemetrySnapshot(
                        waterLevelPct = data.waterLevelPct,
                        flowRateLpm = data.flowRateLpm,
                        totalLiters = data.totalLiters,
                        pulses = data.pulses,
                        leak = data.leak,
                        pumpOn = data.pumpOn
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "Room snapshot insert error: ${e.message}")
            }
        }

        // 2. Sync to Firestore on throttle interval or critical state change
        val now = System.currentTimeMillis()
        val stateChanged = (lastCloudLeakFlag != data.leak) || (lastCloudPumpFlag != data.pumpOn)
        val intervalElapsed = (now - lastCloudSnapshotTimeMs) >= CLOUD_SNAPSHOT_INTERVAL_MS

        if (stateChanged || intervalElapsed) {
            lastCloudSnapshotTimeMs = now
            lastCloudLeakFlag = data.leak
            lastCloudPumpFlag = data.pumpOn

            viewModelScope.launch {
                val result = firestoreRepo.addTelemetrySnapshot(
                    userId = currentUserId,
                    waterLevelPct = data.waterLevelPct,
                    flowRateLpm = data.flowRateLpm,
                    totalLiters = data.totalLiters,
                    pulses = data.pulses,
                    leakDetected = data.leak,
                    pumpOn = data.pumpOn
                )
                result.onSuccess {
                    _cloudSyncState.value = CloudSyncState.Synced
                }.onFailure { err ->
                    _cloudSyncState.value = CloudSyncState.Error(
                        err.localizedMessage ?: "Snapshot cached locally (cloud offline)"
                    )
                }
            }
        }
    }

    private fun recordActivityLog(message: String, type: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                dao.insertLog(ActivityLog(message = message, type = type))
            } catch (e: Exception) {
                Log.e(TAG, "Room log insert error: ${e.message}")
            }
        }

        viewModelScope.launch {
            val result = firestoreRepo.addActivityLog(
                userId = currentUserId,
                message = message,
                type = type
            )
            result.onSuccess {
                _cloudSyncState.value = CloudSyncState.Synced
            }.onFailure { err ->
                _cloudSyncState.value = CloudSyncState.Error(
                    err.localizedMessage ?: "Activity log cached locally (cloud offline)"
                )
            }
        }
    }

    fun dispatchCommand(command: String) {
        _isCommandPending.value = true
        _pendingCommandName.value = command

        if (_appConfig.value.simulationMode) {
            viewModelScope.launch {
                delay(500)
                handleSimulatedCommand(command)
                _isCommandPending.value = false
                _toastEvents.emit("$command (simulated)")
            }
        } else {
            wsClient.sendCommand(command)
            viewModelScope.launch {
                delay(8000)
                if (_isCommandPending.value && _pendingCommandName.value == command) {
                    _isCommandPending.value = false
                    _toastEvents.emit("$command timed out")
                }
            }
        }

        recordActivityLog(message = "Sent command: $command", type = "COMMAND")
    }

    private fun handleSimulatedCommand(command: String) {
        val current = _telemetry.value
        val updated = when (command) {
            "PUMP_ON" -> current.copy(pumpOn = true)
            "PUMP_OFF" -> current.copy(pumpOn = false)
            "MODE_AUTO" -> {
                _pumpMode.value = "AUTO"
                current.copy(autoMode = true)
            }
            "MODE_MANUAL" -> {
                _pumpMode.value = "MANUAL"
                current.copy(autoMode = false)
            }
            "RESET_LEAK" -> current.copy(leak = false)
            else -> current
        }
        _telemetry.value = updated
        persistTelemetrySnapshot(updated)
    }

    // --- Settings Actions (Local DataStore + Cloud Firestore Sync) ---
    fun updateServerIp(ip: String) {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) {
            viewModelScope.launch { _toastEvents.emit("Server IP cannot be empty") }
            return
        }
        viewModelScope.launch {
            prefsRepo.updateServerIp(cleanIp)
            val result = firestoreRepo.saveUserConfig(
                userId = currentUserId,
                serverIp = cleanIp,
                simulationMode = _appConfig.value.simulationMode,
                displayName = userDisplayName
            )
            result.onSuccess {
                _cloudSyncState.value = CloudSyncState.Synced
                _toastEvents.emit("Server IP synced to cloud: $cleanIp")
            }.onFailure { err ->
                _cloudSyncState.value = CloudSyncState.Error(
                    err.localizedMessage ?: "Saved locally; cloud sync pending"
                )
                _toastEvents.emit("Server IP saved locally: $cleanIp")
            }
        }
    }

    fun toggleSimulationMode(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.updateSimulationMode(enabled)
            val result = firestoreRepo.saveUserConfig(
                userId = currentUserId,
                serverIp = _appConfig.value.serverIp.ifBlank { DEFAULT_SERVER_IP },
                simulationMode = enabled,
                displayName = userDisplayName
            )
            result.onSuccess {
                _cloudSyncState.value = CloudSyncState.Synced
            }.onFailure { err ->
                _cloudSyncState.value = CloudSyncState.Error(
                    err.localizedMessage ?: "Saved locally; cloud sync pending"
                )
            }
        }
    }

    fun toggleSimulatedLeak(leak: Boolean) {
        val updated = _telemetry.value.copy(leak = leak)
        _telemetry.value = updated
        if (leak) {
            recordActivityLog(message = "Simulated water leak alert triggered", type = "LEAK")
        } else {
            recordActivityLog(message = "Simulated water leak cleared", type = "INFO")
        }
        persistTelemetrySnapshot(updated)
    }

    fun setSimulatedWaterLevel(pct: Float) {
        val updated = _telemetry.value.copy(waterLevelPct = pct.coerceIn(0f, 100f))
        _telemetry.value = updated
        persistTelemetrySnapshot(updated)
    }

    fun prepareForSignOut() {
        stopSimulation()
        wsClient.disconnect()
    }

    // --- Simulation Engine ---
    private fun startSimulation() {
        stopSimulation()
        wsClient.disconnect()

        simulationJob = viewModelScope.launch {
            val initial = TelemetryData(
                waterLevelPct = 65f,
                flowRateLpm = 2.5f,
                totalLiters = 1250f,
                pulses = 5000,
                pumpOn = true,
                autoMode = true
            )
            _telemetry.value = initial
            _systemMetrics.value = SystemMetrics(
                latencyMs = 12,
                serverUptime = "SIM",
                connectedClients = 1,
                uptimeMs = 0
            )
            persistTelemetrySnapshot(initial)

            while (isActive) {
                delay(2000)
                val current = _telemetry.value
                val newLevel = (current.waterLevelPct + (Math.random() * 4 - 2).toFloat())
                    .coerceIn(0f, 100f)
                val newFlow = (current.flowRateLpm + (Math.random() * 1 - 0.5).toFloat())
                    .coerceIn(0f, 15f)
                val next = current.copy(
                    waterLevelPct = newLevel,
                    flowRateLpm = newFlow,
                    totalLiters = current.totalLiters + newFlow * (2f / 60f)
                )
                _telemetry.value = next
                persistTelemetrySnapshot(next)
            }
        }
    }

    private fun stopSimulation() {
        simulationJob?.cancel()
        simulationJob = null
    }

    override fun onCleared() {
        super.onCleared()
        wsClient.destroy()
        stopSimulation()
    }

    private companion object {
        const val TAG = "AquaIntelVM"
        const val DEFAULT_SERVER_IP = "192.168.1.100"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val CLOUD_SNAPSHOT_INTERVAL_MS = 10_000L
    }
}
