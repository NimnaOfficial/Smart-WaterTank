package com.example.network

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.models.FaultCode
import com.example.data.models.FaultStatus
import com.example.data.models.FsmState
import com.example.data.models.PairingDiagnostics
import com.example.data.models.RelayStates
import com.example.data.models.ScadaCommandPayload
import com.example.data.models.SystemMode
import com.example.data.models.SystemTelemetry
import com.example.data.models.TankCalibration
import com.example.data.models.TelemetryData
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Hardened Cloud Firestore IoT transport for AquaIntel IoT v13.0 (AJ-SR04T Ultrasonic Rig).
 *
 * Uses the named Firestore database from R.string.firestore_database_id with Multi-UID paths:
 * - devices/{deviceId}                  (ownerUid + bounded authorizedUids 1..10)
 * - devices/{deviceId}/live/telemetry   (nested ultrasonic, flow, relays, faults, system)
 * - devices/{deviceId}/live/command     (cmdId, mode, relays, emergencyStop, resetFault, calibration)
 * - devices/{deviceId}/live/calibration (authoritative Tank & Ultrasonic calibration)
 * - devices/{deviceId}/events/{eventId} (immutable critical safety audit log)
 */
class AquaFirebaseClient private constructor(
    private val dbProvider: () -> FirebaseFirestore
) : AquaTransport {

    constructor(db: FirebaseFirestore) : this({ db })

    constructor(context: Context) : this({
        val appContext = context.applicationContext
        FirebaseFirestore.getInstance(
            appContext.getString(R.string.firestore_database_id)
        )
    })

    private val db: FirebaseFirestore by lazy { dbProvider() }

    private val clientLock = Any()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile
    private var activeDeviceId: String? = null

    @Volatile
    private var cachedAuthorizedUids: List<String> = emptyList()

    private var connectJob: Job? = null
    private var telemetryListener: ListenerRegistration? = null
    private var commandListener: ListenerRegistration? = null
    private var calibrationListener: ListenerRegistration? = null

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _pairingDiagnostics = MutableStateFlow(PairingDiagnostics())
    val pairingDiagnostics: StateFlow<PairingDiagnostics> = _pairingDiagnostics.asStateFlow()

    private val _events = Channel<TransportEvent>(Channel.BUFFERED)
    override val events: Flow<TransportEvent> = _events.receiveAsFlow()

    private fun currentUserIdOrNull(): String? {
        return runCatching { Firebase.auth.currentUser?.uid }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun requireUserId(): String {
        return currentUserIdOrNull()
            ?: throw IllegalStateException("Google Sign-In required for Firebase Cloud transport.")
    }

    fun connectDevice(deviceId: String, esp32AuthUid: String = "") {
        val cleanDeviceId = sanitizeDeviceId(deviceId)
        if (!DEVICE_ID_REGEX.matches(cleanDeviceId)) {
            _connectionState.value = ConnectionState.ERROR
            scope.launch {
                _events.send(
                    TransportEvent.TransportError(
                        "Invalid Device ID '$deviceId'. Use letters, numbers, '_' or '-' only."
                    )
                )
            }
            return
        }

        synchronized(clientLock) {
            detachListenersLocked()
            activeDeviceId = cleanDeviceId
            _connectionState.value = ConnectionState.CONNECTING
            connectJob = scope.launch {
                val uid = currentUserIdOrNull()
                if (uid == null) {
                    synchronized(clientLock) {
                        if (activeDeviceId == cleanDeviceId) {
                            detachListenersLocked()
                            activeDeviceId = null
                            _connectionState.value = ConnectionState.AUTH_REQUIRED
                        }
                    }
                    return@launch
                }

                val registryResult = ensureDeviceRegistry(cleanDeviceId, uid, esp32AuthUid.trim())
                if (registryResult.isFailure) {
                    val errMsg = registryResult.exceptionOrNull()?.message ?: "Device authorization failed"
                    synchronized(clientLock) {
                        if (activeDeviceId == cleanDeviceId) {
                            _connectionState.value = ConnectionState.ERROR
                        }
                    }
                    _events.send(TransportEvent.TransportError(errMsg))
                    return@launch
                }

                synchronized(clientLock) {
                    if (activeDeviceId != cleanDeviceId) return@launch
                    attachListenersLocked(cleanDeviceId)
                }
            }
        }
    }

    private suspend fun ensureDeviceRegistry(
        deviceId: String,
        ownerUid: String,
        esp32AuthUid: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val path = "devices/$deviceId"
        val docRef = db.collection(COLLECTION_DEVICES).document(deviceId)
        try {
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                val authorized = buildAuthorizedList(ownerUid, esp32AuthUid)
                val payload = mapOf(
                    "ownerUid" to ownerUid,
                    "authorizedUids" to authorized,
                    "deviceName" to "AquaIntel v13.0",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
                cachedAuthorizedUids = authorized
                _pairingDiagnostics.value = PairingDiagnostics(
                    deviceId = deviceId,
                    deviceRegistered = true,
                    isOwner = true,
                    esp32UidConfigured = esp32AuthUid,
                    esp32UidAuthorized = esp32AuthUid.isNotBlank() && esp32AuthUid in authorized,
                    authorizedCount = authorized.size,
                    lastError = null
                )
                Log.d(TAG, "Claimed device registry at $path")
                Result.success(Unit)
            } else {
                val existingOwner = snapshot.getString("ownerUid").orEmpty()
                val existingAuth = (snapshot.get("authorizedUids") as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?.filter { it.isNotBlank() }
                    ?: listOf(existingOwner).filter { it.isNotBlank() }

                val desiredAuth = if (existingOwner == ownerUid) {
                    buildAuthorizedList(ownerUid, esp32AuthUid, existingAuth)
                } else {
                    existingAuth
                }

                cachedAuthorizedUids = desiredAuth

                if (existingOwner == ownerUid && desiredAuth != existingAuth) {
                    docRef.update(
                        mapOf(
                            "authorizedUids" to desiredAuth,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                _pairingDiagnostics.value = PairingDiagnostics(
                    deviceId = deviceId,
                    deviceRegistered = true,
                    isOwner = (existingOwner == ownerUid),
                    esp32UidConfigured = esp32AuthUid,
                    esp32UidAuthorized = esp32AuthUid.isNotBlank() && esp32AuthUid in desiredAuth,
                    authorizedCount = desiredAuth.size,
                    lastError = null
                )
                Result.success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            _pairingDiagnostics.value = PairingDiagnostics(
                deviceId = deviceId,
                deviceRegistered = false,
                isOwner = false,
                esp32UidConfigured = esp32AuthUid,
                esp32UidAuthorized = false,
                authorizedCount = 0,
                lastError = e.message ?: "Device registry error"
            )
            Result.failure(e)
        }
    }

    private fun attachListenersLocked(deviceId: String) {
        val liveCol = db.collection(COLLECTION_DEVICES)
            .document(deviceId)
            .collection(SUBCOLLECTION_LIVE)

        val telemetryPath = "devices/$deviceId/live/telemetry"
        telemetryListener = liveCol.document(DOC_TELEMETRY)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.GET, telemetryPath)
                    _connectionState.value = ConnectionState.ERROR
                    scope.launch {
                        _events.send(
                            TransportEvent.TransportError(
                                "Cloud telemetry error: ${error.message ?: error.code}"
                            )
                        )
                    }
                    return@addSnapshotListener
                }

                if (snapshot == null || !snapshot.exists()) {
                    if (snapshot?.metadata?.isFromCache == false) {
                        _connectionState.value = ConnectionState.WAITING_HEARTBEAT
                    }
                    return@addSnapshotListener
                }

                val isFromCache = snapshot.metadata.isFromCache
                val data = snapshot.data ?: return@addSnapshotListener
                val parsed = parseTelemetryDocument(data)
                if (!isFromCache) {
                    _connectionState.value = ConnectionState.CONNECTED
                }

                val serverTsMs = (data["updatedAt"] as? Timestamp)?.toDate()?.time
                val latencyMs = if (!isFromCache && serverTsMs != null) {
                    (System.currentTimeMillis() - serverTsMs).coerceIn(12L, 60_000L)
                } else {
                    0L
                }

                scope.launch {
                    _events.send(
                        TransportEvent.CloudTelemetrySnapshot(
                            telemetry = parsed,
                            isFromCache = isFromCache,
                            latencyMs = latencyMs
                        )
                    )
                }
            }

        val commandPath = "devices/$deviceId/live/command"
        commandListener = liveCol.document(DOC_COMMAND)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.GET, commandPath)
                    return@addSnapshotListener
                }
                if (snapshot == null || !snapshot.exists() || snapshot.metadata.isFromCache) return@addSnapshotListener
                val data = snapshot.data ?: return@addSnapshotListener
                val cmdId = data["cmdId"] as? String ?: return@addSnapshotListener
                val status = data["status"] as? String ?: return@addSnapshotListener
                if (status == "EXECUTED" || status == "REJECTED") {
                    scope.launch {
                        _events.send(TransportEvent.CloudCommandStatus(cmdId = cmdId, status = status))
                    }
                }
            }

        val calPath = "devices/$deviceId/live/calibration"
        calibrationListener = liveCol.document(DOC_CALIBRATION)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.GET, calPath)
                    return@addSnapshotListener
                }
                if (snapshot == null || !snapshot.exists()) return@addSnapshotListener
                val data = snapshot.data ?: return@addSnapshotListener
                val cal = TankCalibration(
                    tankHeightCm = (data["tankHeightCm"] as? Number)?.toFloat() ?: 68f,
                    blindSpotCm = (data["blindSpotCm"] as? Number)?.toFloat() ?: 22f,
                    tankCapacityLiters = (data["tankCapacityLiters"] as? Number)?.toFloat() ?: 500f,
                    autoFillStartPct = (data["autoFillStartPct"] as? Number)?.toFloat() ?: 30f,
                    autoFillStopPct = (data["autoFillStopPct"] as? Number)?.toFloat() ?: 95f
                ).sanitized()
                scope.launch {
                    _events.send(TransportEvent.CloudCalibrationSnapshot(cal))
                }
            }
    }

    override suspend fun sendCommandPayload(payload: ScadaCommandPayload): Boolean {
        return withContext(Dispatchers.IO) {
            val deviceId = activeDeviceId ?: return@withContext false
            val uid = currentUserIdOrNull() ?: return@withContext false
            val path = "devices/$deviceId/live/command"
            val docMap = mapOf(
                "cmdId" to payload.cmdId.take(96),
                "mode" to if (payload.mode == SystemMode.MANUAL) "MANUAL" else "AUTO",
                "relays" to payload.relays.toFirestoreMap(),
                "emergencyStop" to payload.emergencyStop,
                "resetFault" to payload.resetFault,
                "calibration" to payload.calibration.toFirestoreMap(),
                "status" to "PENDING",
                "issuedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            try {
                db.collection(COLLECTION_DEVICES)
                    .document(deviceId)
                    .collection(SUBCOLLECTION_LIVE)
                    .document(DOC_COMMAND)
                    .set(docMap)
                    .await()
                Log.d(TAG, "Queued cloud command [${payload.cmdId}] -> $path")
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, path)
                false
            }
        }
    }

    suspend fun saveCalibration(deviceId: String, calibration: TankCalibration): Result<Unit> {
        return withContext(Dispatchers.IO) {
            val cleanDeviceId = sanitizeDeviceId(deviceId)
            val path = "devices/$cleanDeviceId/live/calibration"
            try {
                val uid = requireUserId()
                val safe = calibration.sanitized()
                val payload = mapOf(
                    "tankHeightCm" to safe.tankHeightCm.toDouble(),
                    "blindSpotCm" to safe.blindSpotCm.toDouble(),
                    "tankCapacityLiters" to safe.tankCapacityLiters.toDouble(),
                    "autoFillStartPct" to safe.autoFillStartPct.toDouble(),
                    "autoFillStopPct" to safe.autoFillStopPct.toDouble(),
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                db.collection(COLLECTION_DEVICES)
                    .document(cleanDeviceId)
                    .collection(SUBCOLLECTION_LIVE)
                    .document(DOC_CALIBRATION)
                    .set(payload)
                    .await()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, path)
                Result.failure(e)
            }
        }
    }

    suspend fun updateAuthorizedEsp32Uid(deviceId: String, esp32Uid: String): Result<Unit> {
        return withContext(Dispatchers.IO) {
            val cleanDeviceId = sanitizeDeviceId(deviceId)
            val path = "devices/$cleanDeviceId"
            try {
                val uid = requireUserId()
                val docRef = db.collection(COLLECTION_DEVICES).document(cleanDeviceId)
                val snapshot = docRef.get().await()
                if (!snapshot.exists()) {
                    val authorized = buildAuthorizedList(uid, esp32Uid.trim())
                    docRef.set(
                        mapOf(
                            "ownerUid" to uid,
                            "authorizedUids" to authorized,
                            "deviceName" to "AquaIntel v13.0",
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    cachedAuthorizedUids = authorized
                    _pairingDiagnostics.value = PairingDiagnostics(
                        deviceId = cleanDeviceId,
                        deviceRegistered = true,
                        isOwner = true,
                        esp32UidConfigured = esp32Uid.trim(),
                        esp32UidAuthorized = esp32Uid.trim().isNotBlank() && esp32Uid.trim() in authorized,
                        authorizedCount = authorized.size,
                        lastError = null
                    )
                } else {
                    val existingOwner = snapshot.getString("ownerUid").orEmpty()
                    if (existingOwner != uid) {
                        return@withContext Result.failure(
                            IllegalAccessException("Only device owner can update ESP32 authorized UIDs.")
                        )
                    }
                    val authorized = buildAuthorizedList(uid, esp32Uid.trim())
                    docRef.update(
                        mapOf(
                            "authorizedUids" to authorized,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    cachedAuthorizedUids = authorized
                    _pairingDiagnostics.value = PairingDiagnostics(
                        deviceId = cleanDeviceId,
                        deviceRegistered = true,
                        isOwner = true,
                        esp32UidConfigured = esp32Uid.trim(),
                        esp32UidAuthorized = esp32Uid.trim().isNotBlank() && esp32Uid.trim() in authorized,
                        authorizedCount = authorized.size,
                        lastError = null
                    )
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, path)
                _pairingDiagnostics.value = _pairingDiagnostics.value.copy(
                    lastError = e.message ?: "Failed to update authorized UIDs"
                )
                Result.failure(e)
            }
        }
    }

    /**
     * Writes a valid nested AJ-SR04T ultrasonic test telemetry document so operators can verify
     * end-to-end Android <-> Cloud Firestore sync before flashing the ESP32.
     */
    suspend fun writeLoopbackTestTelemetry(
        deviceId: String,
        calibration: TankCalibration,
        uptimeSec: Long,
        localIp: String
    ): Result<Long> = withContext(Dispatchers.IO) {
        val cleanDeviceId = sanitizeDeviceId(deviceId)
        val telemetryPath = "devices/$cleanDeviceId/live/telemetry"
        try {
            val uid = requireUserId()
            val reg = ensureDeviceRegistry(cleanDeviceId, uid, "")
            if (reg.isFailure) return@withContext Result.failure(reg.exceptionOrNull()!!)

            val safeCal = calibration.sanitized()
            val nextUptime = uptimeSec.coerceAtLeast(0L) + 5L
            val levelPct = 64.5f
            val distanceCm = safeCal.computeDistanceForLevel(levelPct)
            val waterDepthCm = safeCal.computeWaterDepthCm(distanceCm)
            val volumeLiters = safeCal.computeVolumeLiters(levelPct)

            val payload = mapOf(
                "levelPercent" to levelPct.toDouble(),
                "distanceCm" to distanceCm.toDouble(),
                "waterDepthCm" to waterDepthCm.toDouble(),
                "volumeLiters" to volumeLiters.toDouble(),
                "flowRateLpm" to 4.8,
                "sessionLiters" to 18.4,
                "dailyTotalLiters" to 142.0,
                "mode" to SystemMode.AUTO.wireName,
                "fsmState" to FsmState.FILLING.wireName,
                "relays" to RelayStates(inValve = true, outValve = false, pump = true, aux = false).toFirestoreMap(),
                "faults" to FaultStatus(active = false, code = FaultCode.NONE, message = "").toFirestoreMap(),
                "system" to SystemTelemetry(
                    rssiDbm = -58,
                    uptimeSec = nextUptime,
                    core0LoadPct = 22,
                    core1LoadPct = 14,
                    localIp = localIp.ifBlank { "192.168.1.105" },
                    oledOnline = true,
                    timestamp = System.currentTimeMillis()
                ).toFirestoreMap(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            db.collection(COLLECTION_DEVICES)
                .document(cleanDeviceId)
                .collection(SUBCOLLECTION_LIVE)
                .document(DOC_TELEMETRY)
                .set(payload)
                .await()

            Result.success(nextUptime)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, telemetryPath)
            Result.failure(e)
        }
    }

    suspend fun recordCriticalSafetyEvent(
        deviceId: String,
        eventType: String,
        message: String,
        telemetry: TelemetryData
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (eventType !in ALLOWED_CRITICAL_EVENTS) return@withContext Result.success(Unit)
        val cleanDeviceId = sanitizeDeviceId(deviceId)
        val path = "devices/$cleanDeviceId/events"
        try {
            val uid = currentUserIdOrNull() ?: return@withContext Result.failure(
                IllegalStateException("Unauthenticated: skipping cloud audit event")
            )
            val authorized = cachedAuthorizedUids
                .ifEmpty { listOf(uid) }
                .let { list -> if (uid in list) list else listOf(uid) + list }
                .distinct()
                .take(10)

            val payload = mapOf(
                "eventType" to eventType,
                "message" to message.trim().take(280).ifEmpty { eventType },
                "fsmState" to telemetry.fsmState.wireName,
                "levelPercent" to telemetry.levelPercent.toDouble().coerceIn(0.0, 100.0),
                "flowRateLpm" to telemetry.flowRateLpm.toDouble().coerceIn(0.0, 500.0),
                "issuedBy" to uid,
                "authorizedUids" to authorized,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection(COLLECTION_DEVICES)
                .document(cleanDeviceId)
                .collection(SUBCOLLECTION_EVENTS)
                .add(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Persists this Android installation's FCM push token under the signed-in user's
     * owner-scoped Firestore path: users/{uid}/fcmTokens/{installId}.
     */
    suspend fun syncFcmToken(
        installId: String,
        token: String,
        deviceId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        val cleanInstallId = installId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "").take(64).ifEmpty { "android_default" }
        val cleanDeviceId = sanitizeDeviceId(deviceId)
        if (cleanToken.length < 20 || cleanToken.length > 512) {
            return@withContext Result.failure(IllegalArgumentException("Invalid FCM token length"))
        }
        val uid = currentUserIdOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Unauthenticated: skipping FCM token sync"))
        val path = "users/$uid/fcmTokens/$cleanInstallId"
        try {
            val payload = mapOf(
                "token" to cleanToken,
                "platform" to "android",
                "deviceId" to cleanDeviceId,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection(COLLECTION_USERS)
                .document(uid)
                .collection(SUBCOLLECTION_FCM_TOKENS)
                .document(cleanInstallId)
                .set(payload)
                .await()
            Log.d(TAG, "Synced FCM token -> $path")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteFcmToken(installId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanInstallId = installId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "").take(64)
        if (cleanInstallId.isEmpty()) return@withContext Result.success(Unit)
        val uid = currentUserIdOrNull() ?: return@withContext Result.success(Unit)
        val path = "users/$uid/fcmTokens/$cleanInstallId"
        try {
            db.collection(COLLECTION_USERS)
                .document(uid)
                .collection(SUBCOLLECTION_FCM_TOKENS)
                .document(cleanInstallId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    /**
     * Dispatches a command directly to Firestore from a BroadcastReceiver (e.g., lockscreen
     * EMERGENCY STOP or RESET FAULT) without requiring an active listener session.
     */
    suspend fun sendBackgroundCommandPayload(
        deviceId: String,
        payload: ScadaCommandPayload
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanDeviceId = sanitizeDeviceId(deviceId)
        val uid = currentUserIdOrNull() ?: return@withContext false
        val path = "devices/$cleanDeviceId/live/command"
        val docMap = mapOf(
            "cmdId" to payload.cmdId.take(96),
            "mode" to if (payload.mode == SystemMode.MANUAL) "MANUAL" else "AUTO",
            "relays" to payload.relays.toFirestoreMap(),
            "emergencyStop" to payload.emergencyStop,
            "resetFault" to payload.resetFault,
            "calibration" to payload.calibration.toFirestoreMap(),
            "status" to "PENDING",
            "issuedBy" to uid,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            db.collection(COLLECTION_DEVICES)
                .document(cleanDeviceId)
                .collection(SUBCOLLECTION_LIVE)
                .document(DOC_COMMAND)
                .set(docMap)
                .await()
            Log.d(TAG, "Background lockscreen command queued [${payload.cmdId}] -> $path")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            false
        }
    }

    private fun parseTelemetryDocument(data: Map<String, Any>): TelemetryData {
        val relaysMap = data["relays"] as? Map<*, *>
        val relays = RelayStates(
            inValve = relaysMap?.get("inValve") as? Boolean ?: false,
            outValve = relaysMap?.get("outValve") as? Boolean ?: false,
            pump = relaysMap?.get("pump") as? Boolean ?: false,
            aux = relaysMap?.get("aux") as? Boolean ?: false
        )

        val faultsMap = data["faults"] as? Map<*, *>
        val faultCode = FaultCode.fromWire(faultsMap?.get("code") as? String)
        val faultActive = (faultsMap?.get("active") as? Boolean ?: false) || faultCode != FaultCode.NONE
        val faults = FaultStatus(
            active = faultActive,
            code = faultCode,
            message = (faultsMap?.get("message") as? String).orEmpty()
        )

        val sysMap = data["system"] as? Map<*, *>
        val serverTsMs = (data["updatedAt"] as? Timestamp)?.toDate()?.time
        val system = SystemTelemetry(
            rssiDbm = (sysMap?.get("rssiDbm") as? Number)?.toInt()?.coerceIn(-120, 0) ?: -60,
            uptimeSec = (sysMap?.get("uptimeSec") as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
            core0LoadPct = (sysMap?.get("core0LoadPct") as? Number)?.toInt()?.coerceIn(0, 100) ?: 0,
            core1LoadPct = (sysMap?.get("core1LoadPct") as? Number)?.toInt()?.coerceIn(0, 100) ?: 0,
            localIp = (sysMap?.get("localIp") as? String).orEmpty(),
            oledOnline = sysMap?.get("oledOnline") as? Boolean ?: true,
            timestamp = (sysMap?.get("timestamp") as? Number)?.toLong() ?: serverTsMs ?: System.currentTimeMillis()
        )

        val levelPct = (data["levelPercent"] as? Number)?.toFloat()?.coerceIn(0f, 100f) ?: 0f
        return TelemetryData(
            levelPercent = levelPct,
            smoothedLevelPercent = levelPct,
            distanceCm = (data["distanceCm"] as? Number)?.toFloat()?.coerceAtLeast(0f) ?: 0f,
            waterDepthCm = (data["waterDepthCm"] as? Number)?.toFloat()?.coerceAtLeast(0f) ?: 0f,
            volumeLiters = (data["volumeLiters"] as? Number)?.toFloat()?.coerceAtLeast(0f) ?: 0f,
            flowRateLpm = (data["flowRateLpm"] as? Number)?.toFloat()?.coerceAtLeast(0f) ?: 0f,
            sessionLiters = (data["sessionLiters"] as? Number)?.toFloat()?.coerceAtLeast(0f) ?: 0f,
            dailyTotalLiters = (data["dailyTotalLiters"] as? Number)?.toFloat()?.coerceAtLeast(0f) ?: 0f,
            mode = SystemMode.fromWire(data["mode"] as? String),
            fsmState = FsmState.fromWire(data["fsmState"] as? String),
            relays = relays,
            faults = faults,
            system = system
        )
    }

    private fun buildAuthorizedList(
        ownerUid: String,
        esp32AuthUid: String,
        existing: List<String> = emptyList()
    ): List<String> {
        return buildList {
            add(ownerUid)
            if (esp32AuthUid.isNotBlank()) add(esp32AuthUid)
            if (esp32AuthUid.isBlank()) {
                existing.filter { it != ownerUid && it.isNotBlank() }.forEach { add(it) }
            }
        }.distinct().take(10)
    }

    private fun detachListenersLocked() {
        connectJob?.cancel()
        connectJob = null
        telemetryListener?.remove()
        telemetryListener = null
        commandListener?.remove()
        commandListener = null
        calibrationListener?.remove()
        calibrationListener = null
    }

    override fun disconnect() {
        synchronized(clientLock) {
            detachListenersLocked()
            activeDeviceId = null
            _connectionState.value = ConnectionState.DISCONNECTED
            _pairingDiagnostics.value = PairingDiagnostics()
        }
    }

    override fun destroy() {
        disconnect()
        scope.cancel()
    }

    companion object {
        private const val TAG = "AquaFirebaseClient"
        private const val COLLECTION_DEVICES = "devices"
        private const val COLLECTION_USERS = "users"
        private const val SUBCOLLECTION_LIVE = "live"
        private const val SUBCOLLECTION_EVENTS = "events"
        private const val SUBCOLLECTION_FCM_TOKENS = "fcmTokens"
        private const val DOC_TELEMETRY = "telemetry"
        private const val DOC_COMMAND = "command"
        private const val DOC_CALIBRATION = "calibration"

        val DEVICE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{1,128}$")

        private val ALLOWED_CRITICAL_EVENTS = setOf(
            "DRY_RUN_FAULT",
            "ULTRASONIC_BLIND_SPOT",
            "ULTRASONIC_TIMEOUT",
            "OVERFLOW_RISK",
            "EMERGENCY_STOP",
            "RESET_FAULT",
            "CALIBRATION_UPDATE"
        )

        fun sanitizeDeviceId(raw: String): String = raw.trim().ifEmpty { "aquaintel_01" }
    }
}
