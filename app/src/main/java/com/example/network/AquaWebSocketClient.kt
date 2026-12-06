package com.example.network

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class ConnectionState { CONNECTING, CONNECTED, DISCONNECTED, ERROR }

class AquaWebSocketClient {

    private val TAG = "AquaWebSocket"
    private val client = OkHttpClient.Builder()
        .pingInterval(5, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private val requestSeq = AtomicInteger(1000)

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private var reconnectJob: Job? = null
    private var intentionalDisconnect = false
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var reconnectAttempts = 0
    private val MAX_RECONNECT_ATTEMPTS = 20
    private val BASE_DELAY_MS = 2000L

    fun connect(serverIp: String, serverPort: Int = 8765) {
        disconnect()
        intentionalDisconnect = false
        _connectionState.value = ConnectionState.CONNECTING
        reconnectAttempts = 0
        connectInternal(serverIp, serverPort)
    }

    private fun buildWebSocketUrl(serverIp: String, serverPort: Int): String {
        val trimmed = serverIp.trim()
        if (trimmed.startsWith("ws://") || trimmed.startsWith("wss://")) {
            return trimmed
        }
        // If user already included host:port (non-IPv6), respect it; otherwise append configured port
        val hasExplicitPort = trimmed.count { it == ':' } == 1
        return if (hasExplicitPort) {
            "ws://$trimmed"
        } else {
            "ws://$trimmed:${serverPort.coerceIn(1, 65535)}"
        }
    }

    private fun connectInternal(serverIp: String, serverPort: Int) {
        val url = buildWebSocketUrl(serverIp, serverPort)
        val request = try {
            Request.Builder().url(url).build()
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Invalid WebSocket URL: $url")
            _connectionState.value = ConnectionState.ERROR
            return
        }

        try {
            webSocket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(ws: WebSocket, response: Response) {
                    if (this@AquaWebSocketClient.webSocket !== ws) return
                    Log.d(TAG, "WebSocket connected to $url")
                    _connectionState.value = ConnectionState.CONNECTED
                    reconnectAttempts = 0
                    reconnectJob?.cancel()
                }

                override fun onMessage(ws: WebSocket, text: String) {
                    if (this@AquaWebSocketClient.webSocket !== ws) return
                    scope.launch { _messages.send(text) }
                }

                override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                    if (this@AquaWebSocketClient.webSocket !== ws) return
                    Log.w(TAG, "ESP32 unreachable at $url (${t.javaClass.simpleName}): ${t.message}")
                    _connectionState.value = ConnectionState.ERROR
                    if (!intentionalDisconnect) {
                        scheduleReconnect(serverIp, serverPort)
                    }
                }

                override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                    if (this@AquaWebSocketClient.webSocket !== ws) return
                    Log.d(TAG, "WebSocket closing: $reason")
                    try {
                        ws.close(1000, null)
                    } catch (e: Exception) {
                        Log.w(TAG, "Error closing WebSocket: ${e.message}")
                    }
                }

                override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                    if (this@AquaWebSocketClient.webSocket !== ws) return
                    Log.d(TAG, "WebSocket closed: $reason")
                    _connectionState.value = ConnectionState.DISCONNECTED
                    if (!intentionalDisconnect) {
                        scheduleReconnect(serverIp, serverPort)
                    }
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open WebSocket: ${e.message}")
            _connectionState.value = ConnectionState.ERROR
        }
    }

    /**
     * Dispatches an idempotent AquaIntel IoT v13.0 SCADA command with unique requestId & timestamp.
     * Returns the generated requestId if queued onto the socket, or null if not connected.
     */
    fun sendCommand(command: String): String? {
        val nowMs = System.currentTimeMillis()
        val requestId = "cmd-$nowMs-${requestSeq.incrementAndGet()}"
        return try {
            val json = JSONObject().apply {
                put("type", "command")
                put("command", command)
                put("requestId", requestId)
                put("timestamp", nowMs)
            }
            val sent = webSocket?.send(json.toString()) ?: false
            if (!sent) {
                Log.w(TAG, "Command not sent (socket disconnected): $command")
                null
            } else {
                Log.d(TAG, "Sent v13.0 command [$requestId]: $command")
                requestId
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send command '$command': ${e.message}")
            null
        }
    }

    fun disconnect() {
        intentionalDisconnect = true
        reconnectJob?.cancel()
        try {
            webSocket?.close(1000, "Client disconnect")
        } catch (e: Exception) {
            Log.e(TAG, "Error during disconnect: ${e.message}")
        }
        webSocket = null
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    private fun scheduleReconnect(serverIp: String, serverPort: Int) {
        if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
            Log.w(TAG, "Max reconnect attempts ($MAX_RECONNECT_ATTEMPTS) reached.")
            _connectionState.value = ConnectionState.ERROR
            return
        }

        reconnectJob?.cancel()
        reconnectAttempts++

        val delayMs = (BASE_DELAY_MS * (1L shl (reconnectAttempts - 1).coerceAtMost(4)))
            .coerceAtMost(30_000L)

        reconnectJob = scope.launch {
            Log.d(TAG, "Reconnect attempt $reconnectAttempts/$MAX_RECONNECT_ATTEMPTS in ${delayMs}ms...")
            delay(delayMs)
            if (!intentionalDisconnect) {
                _connectionState.value = ConnectionState.CONNECTING
                connectInternal(serverIp, serverPort)
            }
        }
    }

    fun destroy() {
        disconnect()
        scope.cancel()
    }
}
