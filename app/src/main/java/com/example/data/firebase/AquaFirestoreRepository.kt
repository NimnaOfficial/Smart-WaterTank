package com.example.data.firebase

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class AquaFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireAuthenticatedUid(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
        check(!uid.isNullOrBlank()) {
            "User must be signed in with Google before accessing Firestore."
        }
        check(uid == expectedUserId) {
            "Signed-in user changed; refusing cross-user Firestore operation."
        }
        return uid
    }

    fun observeUserConfig(userId: String): Flow<CloudUserConfig?> = flow {
        val uid = requireAuthenticatedUid(userId)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            CloudUserConfig::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeTelemetrySnapshots(
        userId: String,
        limit: Long = 30L
    ): Flow<List<CloudTelemetrySnapshot>> = flow {
        val uid = requireAuthenticatedUid(userId)
        val path = "users/$uid/telemetry_snapshots"
        emitAll(
            db.collection("users").document(uid).collection("telemetry_snapshots")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(limit)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudTelemetrySnapshot::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeActivityLogs(
        userId: String,
        limit: Long = 50L
    ): Flow<List<CloudActivityLog>> = flow {
        val uid = requireAuthenticatedUid(userId)
        val path = "users/$uid/activity_logs"
        emitAll(
            db.collection("users").document(uid).collection("activity_logs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(limit)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudActivityLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveUserConfig(
        userId: String,
        serverIp: String,
        simulationMode: Boolean,
        displayName: String? = null
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val cleanIp = serverIp.trim().take(120)
            require(cleanIp.isNotEmpty()) { "Server IP must not be blank." }
            val cleanDisplayName = displayName?.trim()?.take(100)?.takeIf { it.isNotEmpty() }

            val docRef = db.collection("users").document(uid)
            val existingSnap = docRef.get().await()

            if (existingSnap.exists()) {
                val updatePayload = buildMap<String, Any> {
                    if (cleanDisplayName != null) {
                        put("displayName", cleanDisplayName)
                    }
                    put("serverIp", cleanIp)
                    put("simulationMode", simulationMode)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updatePayload).await()
            } else {
                val createPayload = buildMap<String, Any> {
                    put("userId", uid)
                    if (cleanDisplayName != null) {
                        put("displayName", cleanDisplayName)
                    }
                    put("serverIp", cleanIp)
                    put("simulationMode", simulationMode)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun addTelemetrySnapshot(
        userId: String,
        waterLevelPct: Float,
        flowRateLpm: Float,
        totalLiters: Float,
        pulses: Int,
        leakDetected: Boolean,
        pumpOn: Boolean
    ): Result<Unit> {
        var docPath = "users/$userId/telemetry_snapshots"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val docRef = db.collection("users").document(uid)
                .collection("telemetry_snapshots").document()
            docPath = docRef.path

            val safeWaterPct = waterLevelPct.toDouble().let { if (it.isFinite()) it else 0.0 }
                .coerceIn(0.0, 100.0)
            val safeFlowRate = flowRateLpm.toDouble().let { if (it.isFinite()) it else 0.0 }
                .coerceIn(0.0, 10000.0)
            val safeTotalLiters = totalLiters.toDouble().let { if (it.isFinite()) it else 0.0 }
                .coerceIn(0.0, 100000000.0)
            val safePulses = pulses.toLong().coerceAtLeast(0L)

            val payload = mapOf<String, Any>(
                "userId" to uid,
                "waterLevelPct" to safeWaterPct,
                "flowRateLpm" to safeFlowRate,
                "totalLiters" to safeTotalLiters,
                "pulses" to safePulses,
                "leakDetected" to leakDetected,
                "pumpOn" to pumpOn,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addActivityLog(
        userId: String,
        message: String,
        type: String
    ): Result<Unit> {
        var docPath = "users/$userId/activity_logs"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val docRef = db.collection("users").document(uid)
                .collection("activity_logs").document()
            docPath = docRef.path

            val cleanMessage = message.trim().take(500).ifBlank { "System event" }
            val safeType = CloudActivityLog.normalizeLogType(type)

            val payload = mapOf<String, Any>(
                "userId" to uid,
                "message" to cleanMessage,
                "type" to safeType,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }
}
