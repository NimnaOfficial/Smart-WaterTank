package com.example.network

import com.example.data.models.FsmState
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
    data class CloudCommandAck(
        val requestId: String,
        val command: String,
        val accepted: Boolean,
        val reason: String,
        val fsmState: FsmState
    ) : TransportEvent()
    data class TransportError(val message: String) : TransportEvent()
}

interface AquaTransport {
    val connectionState: StateFlow<ConnectionState>
    val events: Flow<TransportEvent>
    suspend fun sendCommand(command: String, targetSessionId: String = ""): String?
    fun disconnect()
    fun destroy()
}
