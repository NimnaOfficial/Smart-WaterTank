package com.example.network

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.models.FsmState
import com.example.data.models.ProbeStates
import com.example.data.models.ScadaCommand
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
import java.util.concurrent.atomic.AtomicInteger

/**
 * Cloud Firestore IoT transport for AquaIntel IoT v13.0.
 *
 * Flat shared paths (ESP32 Core 0 REST <-> Android SDK):
 * - devices/{deviceId}                  (ownerUid + authorizedUids allowlist)
 * - devices/{deviceId}/live/telemetry   (single flat telemetry doc)
 * - devices/{deviceId}/live/command     (reboot-safe PENDING command doc)
 * - devices/{deviceId}/live/command_ack (ESP32 ACK confirmation doc)
 * - devices/{deviceId}/events/{eventId} (immutable critical safety audit log)
 */
class AquaFirebaseClient(
    private val db: FirebaseFirestore
) : AquaTransport {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val clientLock = Any()
    private val requestSeq = AtomicInteger(2000)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile
    private var activeDeviceId: String? = null

    @Volatile
    private var cachedAuthorizedUids: List<String> = emptyList()

    private var connectJob: Job? = null
    private var telemetryListener: ListenerRegistration? = null
    private var ackListener: ListenerRegistration? = null

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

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

        val uid = currentUserIdOrNull()
        if (uid == null) {
            synchronized(clientLock) {
                detachListenersLocked()
                activeDeviceId = null
            }
            _connectionState.value = ConnectionState.AUTH_REQUIRED
            return
        }

        synchronized(clientLock) {
            detachListenersLocked()
            activeDeviceId = cleanDeviceId
            _connectionState.value = ConnectionState.CONNECTING
        }

        connectJob = scope.launch {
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
                Log.d(TAG, "Claimed new device registry at $path for uid=${ownerUid.take(8)}...")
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
                    Log.d(TAG, "Updated authorizedUids on $path (${desiredAuth.size} principals)")
                }
                Result.success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun attachListenersLocked(deviceId: String) {
        val telemetryPath = "devices/$deviceId/live/telemetry"
        val ackPath = "devices/$deviceId/live/command_ack"

        telemetryListener = db.collection(COLLECTION_DEVICES)
            .document(deviceId)
            .collection(SUBCOLLECTION_LIVE)
            .document(DOC_TELEMETRY)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.GET, telemetryPath)
                    _connectionState.value = ConnectionState.ERROR
                    scope.launch {
                        _events.send(
                            TransportEvent.TransportError(
                                "Firestore telemetry listener error: ${error.message ?: error.code}"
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
                    (System.currentTimeMillis() - serverTsMs).coerceIn(0L, 60_000L)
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

        ackListener = db.collection(COLLECTION_DEVICES)
            .document(deviceId)
            .collection(SUBCOLLECTION_LIVE)
            .document(DOC_COMMAND_ACK)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.GET, ackPath)
                    return@addSnapshotListener
                }
                if (snapshot == null || !snapshot.exists()) return@addSnapshotListener
                // Ignore local cache replays for command ACKs so stale ACKs never unlock buttons
                if (snapshot.metadata.isFromCache) return@addSnapshotListener

                val data = snapshot.data ?: return@addSnapshotListener
                val requestId = data["requestId"] as? String ?: ""
                val command = data["command"] as? String ?: ""
                if (requestId.isBlank() || command.isBlank()) return@addSnapshotListener

                val accepted = data["accepted"] as? Boolean ?: false
                val reason = data["reason"] as? String ?: ""
                val fsmState = FsmState.fromWire(data["fsmState"] as? String)

                scope.launch {
                    _events.send(
                        TransportEvent.CloudCommandAck(
                            requestId = requestId,
                            command = command,
                            accepted = accepted,
                            reason = reason,
                            fsmState = fsmState
                        )
                    )
                }
            }
    }

    override suspend fun sendCommand(command: String, targetSessionId: String): String? {
        return withContext(Dispatchers.IO) {
            val deviceId = activeDeviceId ?: return@withContext null
            val uid = currentUserIdOrNull() ?: return@withContext null
            val requestId = "cmd-${System.currentTimeMillis()}-${requestSeq.incrementAndGet()}"
            val path = "devices/$deviceId/live/command"
            val payload = mapOf(
                "command" to command,
                "requestId" to requestId,
                "status" to "PENDING",
                "targetSessionId" to targetSessionId.take(64),
                "issuedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            try {
                db.collection(COLLECTION_DEVICES)
                    .document(deviceId)
                    .collection(SUBCOLLECTION_LIVE)
                    .document(DOC_COMMAND)
                    .set(payload)
                    .await()
                Log.d(TAG, "Queued cloud command [$requestId]: $command -> $path")
                requestId
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, path)
                null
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
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, path)
                Result.failure(e)
            }
        }
    }

    /**
     * Writes a server-timestamped nominal test telemetry document (and matching ACK) so operators
     * can verify end-to-end Android <-> Cloud Firestore connectivity prior to flashing ESP32 Core 0.
     */
    suspend fun writeLoopbackTestTelemetry(
        deviceId: String,
        currentSeq: Long,
        useFiveProbes: Boolean
    ): Result<Long> = withContext(Dispatchers.IO) {
        val cleanDeviceId = sanitizeDeviceId(deviceId)
        val telemetryPath = "devices/$cleanDeviceId/live/telemetry"
        try {
            val uid = requireUserId()
            // Guarantee registry doc exists before writing live subdocuments
            val reg = ensureDeviceRegistry(cleanDeviceId, uid, "")
            if (reg.isFailure) return@withContext Result.failure(reg.exceptionOrNull()!!)

            val nextSeq = (currentSeq.coerceAtLeast(0L)) + 1L
            val probesMap = buildMap<String, Any?> {
                if (useFiveProbes) put("p0", true)
                put("p1", true)
                put("p2", true)
                put("p3", false)
                put("p4", false)
            }
            val telemetryPayload = mapOf(
                "levelPercent" to 40,
                "probes" to probesMap,
                "flowLPM" to 4.4,
                "totalLiters" to 12.6 + (nextSeq * 0.2),
                "pulses" to (5670 + nextSeq.toInt() * 90),
                "fsmState" to FsmState.STATE_FILLING.wireName,
                "inValve" to true,
                "outValve" to true,
                "pump" to true,
                "alarm" to false,
                "probeFault" to false,
                "dryRunFault" to false,
                "fullStabilitySec" to 0,
                "dryRunSec" to 0,
                "oledLines" to listOf("FILLING: 40% 4.4L/m", "CLOUD LOOPBACK #$nextSeq"),
                "bootSessionId" to "cloud-loopback-v13",
                "deviceIp" to "cloud-loopback",
                "heartbeatSeq" to nextSeq,
                "uptimeMs" to (nextSeq * 5000L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection(COLLECTION_DEVICES)
                .document(cleanDeviceId)
                .collection(SUBCOLLECTION_LIVE)
                .document(DOC_TELEMETRY)
                .set(telemetryPayload)
                .await()

            val ackPayload = mapOf(
                "requestId" to "loopback-$nextSeq",
                "command" to ScadaCommand.AUTO,
                "accepted" to true,
                "reason" to "Cloud loopback verified (#$nextSeq)",
                "fsmState" to FsmState.STATE_FILLING.wireName,
                "processedAt" to FieldValue.serverTimestamp()
            )
            db.collection(COLLECTION_DEVICES)
                .document(cleanDeviceId)
                .collection(SUBCOLLECTION_LIVE)
                .document(DOC_COMMAND_ACK)
                .set(ackPayload)
                .await()

            Result.success(nextSeq)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, telemetryPath)
            Result.failure(e)
        }
    }

    /**
     * Appends an immutable critical safety audit event (only STATE_DRY_RUN_FAULT, PROBE_WIRING_FAULT,
     * STATE_CRITICAL_LOW, STOP ALL, or RESET) to devices/{deviceId}/events/{autoId}.
     */
    suspend fun recordCriticalSafetyEvent(
        deviceId: String,
        eventType: String,
        message: String,
        telemetry: TelemetryData
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (eventType !in ALLOWED_CRITICAL_EVENTS) {
            return@withContext Result.success(Unit)
        }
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
                "levelPercent" to telemetry.levelPercent.coerceIn(0, 100),
                "flowLPM" to telemetry.flowLPM.toDouble().coerceIn(0.0, 500.0),
                "bootSessionId" to telemetry.bootSessionId.take(64),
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

    private fun parseTelemetryDocument(data: Map<String, Any>): TelemetryData {
        val probesRaw = data["probes"] as? Map<*, *>
        val p0Val = if (probesRaw != null && probesRaw.containsKey("p0")) {
            probesRaw["p0"] as? Boolean
        } else {
            null
        }
        val probes = ProbeStates(
            p0 = p0Val,
            p1 = probesRaw?.get("p1") as? Boolean ?: false,
            p2 = probesRaw?.get("p2") as? Boolean ?: false,
            p3 = probesRaw?.get("p3") as? Boolean ?: false,
            p4 = probesRaw?.get("p4") as? Boolean ?: false
        )

        val levelPct = (data["levelPercent"] as? Number)?.toInt()?.coerceIn(0, 100)
            ?: probes.derivedLevelPercent(useFiveProbes = p0Val != null)
        val flowLpm = (data["flowLPM"] as? Number)?.toFloat()?.coerceAtLeast(0f) ?: 0f
        val totalLiters = (data["totalLiters"] as? Number)?.toFloat()?.coerceAtLeast(0f) ?: 0f
        val pulses = (data["pulses"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
        val fsm = FsmState.fromWire(data["fsmState"] as? String)
        val inValve = data["inValve"] as? Boolean ?: false
        val outValve = data["outValve"] as? Boolean ?: false
        val pump = data["pump"] as? Boolean ?: false
        val alarm = data["alarm"] as? Boolean ?: false
        val probeFault = data["probeFault"] as? Boolean ?: false
        val dryRunFault = data["dryRunFault"] as? Boolean ?: false
        val fullStabilitySec = (data["fullStabilitySec"] as? Number)?.toInt()?.coerceIn(0, 3) ?: 0
        val dryRunSec = (data["dryRunSec"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
        val oledLines = (data["oledLines"] as? List<*>)
            ?.mapNotNull { it as? String }
            ?.take(4)
            ?.ifEmpty { null }
            ?: listOf(
                "${fsm.shortLabel}: $levelPct% ${"%.1f".format(flowLpm)}L/m",
                "IN:${if (inValve) "ON" else "OFF"} PMP:${if (pump) "ON" else "OFF"} OUT:${if (outValve) "ON" else "OFF"}"
            )
        val bootSessionId = (data["bootSessionId"] as? String).orEmpty()
        val deviceIp = (data["deviceIp"] as? String).orEmpty()
        val heartbeatSeq = (data["heartbeatSeq"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        val uptimeMs = (data["uptimeMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        val tsMs = (data["updatedAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()

        return TelemetryData(
            levelPercent = levelPct,
            probes = probes,
            flowLPM = flowLpm,
            totalLiters = totalLiters,
            pulses = pulses,
            fsmState = fsm,
            inValve = inValve,
            outValve = outValve,
            pump = pump,
            alarm = alarm,
            probeFault = probeFault,
            dryRunFault = dryRunFault,
            fullStabilitySec = fullStabilitySec,
            dryRunSec = dryRunSec,
            oledLines = oledLines,
            timestamp = tsMs,
            bootSessionId = bootSessionId,
            deviceIp = deviceIp,
            heartbeatSeq = heartbeatSeq,
            uptimeMs = uptimeMs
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
            // Keep any additional pre-authorized UIDs when esp32AuthUid wasn't cleared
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
        ackListener?.remove()
        ackListener = null
    }

    override fun disconnect() {
        synchronized(clientLock) {
            detachListenersLocked()
            activeDeviceId = null
            _connectionState.value = ConnectionState.DISCONNECTED
        }
    }

    override fun destroy() {
        disconnect()
        scope.cancel()
    }

    companion object {
        private const val TAG = "AquaFirebaseClient"
        private const val COLLECTION_DEVICES = "devices"
        private const val SUBCOLLECTION_LIVE = "live"
        private const val SUBCOLLECTION_EVENTS = "events"
        private const val DOC_TELEMETRY = "telemetry"
        private const val DOC_COMMAND = "command"
        private const val DOC_COMMAND_ACK = "command_ack"

        val DEVICE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{1,128}$")

        private val ALLOWED_CRITICAL_EVENTS = setOf(
            "STATE_DRY_RUN_FAULT",
            "PROBE_WIRING_FAULT",
            "STATE_CRITICAL_LOW",
            "STOP ALL",
            "RESET"
        )

        fun sanitizeDeviceId(raw: String): String {
            return raw.trim().ifEmpty { "aquaintel_01" }
        }
    }
}
