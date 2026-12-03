package com.example.data.firebase

import androidx.annotation.Keep
import com.example.data.local.ActivityLog
import com.example.data.local.TelemetrySnapshot
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudUserConfig(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String? = null,
    val serverIp: String = "192.168.1.100",
    val simulationMode: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudTelemetrySnapshot(
    @DocumentId val id: String = "",
    val userId: String = "",
    val waterLevelPct: Double = 0.0,
    val flowRateLpm: Double = 0.0,
    val totalLiters: Double = 0.0,
    val pulses: Long = 0L,
    val leakDetected: Boolean = false,
    val pumpOn: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun toLocalSnapshot(): TelemetrySnapshot {
        val timestampMs = (createdAt ?: Timestamp.now()).toDate().time
        return TelemetrySnapshot(
            id = id.hashCode().toLong(),
            timestamp = timestampMs,
            waterLevelPct = waterLevelPct.toFloat().coerceIn(0f, 100f),
            flowRateLpm = flowRateLpm.toFloat().coerceAtLeast(0f),
            totalLiters = totalLiters.toFloat().coerceAtLeast(0f),
            pulses = pulses.toInt().coerceAtLeast(0),
            leak = leakDetected,
            pumpOn = pumpOn
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudActivityLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val message: String = "",
    val type: String = "INFO",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun toLocalLog(): ActivityLog {
        val timestampMs = (createdAt ?: Timestamp.now()).toDate().time
        val safeType = normalizeLogType(type)
        return ActivityLog(
            id = id.hashCode().toLong(),
            timestamp = timestampMs,
            message = message,
            type = safeType
        )
    }

    companion object {
        val ALLOWED_TYPES = setOf("INFO", "COMMAND", "WARNING", "ERROR", "LEAK")

        fun normalizeLogType(raw: String): String {
            val upper = raw.trim().uppercase()
            return if (upper in ALLOWED_TYPES) upper else "INFO"
        }
    }
}

sealed interface CloudSyncState {
    data object Loading : CloudSyncState
    data object Synced : CloudSyncState
    data class Error(val message: String) : CloudSyncState
}
