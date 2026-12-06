package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AquaDao {
    @Insert
    suspend fun insertSnapshot(snapshot: TelemetrySnapshot)

    @Query("SELECT * FROM telemetry_snapshots ORDER BY timestamp DESC LIMIT 40")
    fun getRecentSnapshots(): Flow<List<TelemetrySnapshot>>

    @Insert
    suspend fun insertLog(log: ActivityLog)

    @Query("SELECT * FROM activity_logs ORDER BY timestamp DESC LIMIT 100")
    fun getRecentLogs(): Flow<List<ActivityLog>>

    @Query("DELETE FROM activity_logs")
    suspend fun clearLogs()
}
