package com.example.data.local

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "telemetry_snapshots")
data class TelemetrySnapshot(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val levelPercent: Float,
    val distanceCm: Float = 0f,
    val waterDepthCm: Float = 0f,
    val volumeLiters: Float = 0f,
    val flowRateLpm: Float = 0f,
    val sessionLiters: Float = 0f,
    val dailyTotalLiters: Float = 0f,
    val mode: String = "AUTO",
    val fsmState: String = "IDLE",
    val inValve: Boolean = false,
    val outValve: Boolean = false,
    val pumpOn: Boolean = false,
    val auxOn: Boolean = false,
    val faultCode: String = "NONE"
)

@Immutable
@Entity(tableName = "activity_logs")
data class ActivityLog(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val message: String,
    val type: String // INFO, COMMAND, FSM, WARNING, FAULT
)

/**
 * Persisted Notification Center inbox item (Room DB v4).
 * Category values: CRITICAL | WATER_CYCLES | SYSTEM_SYNC | SMART_ADVISOR
 * Target tab values: DASHBOARD | CONTROLS | ANALYTICS | SETTINGS
 */
@Immutable
@Entity(tableName = "notifications")
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val body: String,
    val category: String,
    val severity: String,
    val telemetrySnapshot: String = "",
    val faultCode: String = "NONE",
    val targetTab: String = "DASHBOARD",
    val isRead: Boolean = false,
    val isAcknowledged: Boolean = false,
    val isActiveCritical: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)
