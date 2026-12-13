package com.example.network

import com.example.data.models.ScadaCommandPayload
import com.example.data.models.TankCalibration
import com.example.data.models.TelemetryData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class ConnectionState {
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
    ERROR,
    AUTH_REQUIRED,
    WAITING_HEARTBEAT
}

sealed class TransportEvent {
    data class RawJsonMessage(val json: String) : TransportEvent()
    data class CloudTelemetrySnapshot(
        val telemetry: TelemetryData,
        val isFromCache: Boolean,
        val latencyMs: Long = 0L
    ) : TransportEvent()
    data class CloudCalibrationSnapshot(
        val calibration: TankCalibration
    ) : TransportEvent()
    data class CloudCommandStatus(
        val cmdId: String,
        val status: String
    ) : TransportEvent()
    data class TransportError(val message: String) : TransportEvent()
}

interface AquaTransport {
    val connectionState: StateFlow<ConnectionState>
    val events: Flow<TransportEvent>
    suspend fun sendCommandPayload(payload: ScadaCommandPayload): Boolean
    fun disconnect()
    fun destroy()
}
