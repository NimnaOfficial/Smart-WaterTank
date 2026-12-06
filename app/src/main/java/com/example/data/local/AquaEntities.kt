package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "telemetry_snapshots")
data class TelemetrySnapshot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val levelPercent: Int = 0,
    val flowRateLpm: Float = 0f,
    val totalLiters: Float = 0f,
    val pulses: Int = 0,
    val fsmState: String = "STATE_IDLE",
    val inValve: Boolean = false,
    val outValve: Boolean = false,
    val pumpOn: Boolean = false,
    val alarm: Boolean = false,
    val probeFault: Boolean = false,
    val dryRunFault: Boolean = false
)

@Entity(tableName = "activity_logs")
data class ActivityLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val message: String = "",
    val type: String = "INFO" // INFO, COMMAND, FSM, FAULT, WARNING
)
