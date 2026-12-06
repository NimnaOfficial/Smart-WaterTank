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
import kotlinx.coroutines.flow.map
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

class AquaWebSocketClient : AquaTransport {

    private val client = OkHttpClient.Builder()
        .pingInterval(15, TimeUnit.SECONDS) // ESP32 Core 0 friendly ping cadence (6s watchdog handles fast drop detection)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val connectionLock = Any()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var intentionalDisconnect = false

    @Volatile
    private var reconnectAttempts = 0

    @Volatile
    private var activeEndpoint: Pair<String, Int>? = null

    private var reconnectJob: Job? = null
    private val requestSeq = AtomicInteger(1000)

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    override val events: Flow<TransportEvent> = messages.map { TransportEvent.RawJsonMessage(it) }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    fun connect(serverIp: String, serverPort: Int = 8765) {
        synchronized(connectionLock) {
            closeCurrentSocketLocked("Reconnecting")
            intentionalDisconnect = false
            reconnectAttempts = 0
            activeEndpoint = serverIp to serverPort
            _connectionState.value = ConnectionState.CONNECTING
            connectInternalLocked(serverIp, serverPort)
        }
    }

    private fun closeCurrentSocketLocked(reason: String) {
        reconnectJob?.cancel()
        reconnectJob = null
        val old = webSocket
        webSocket = null
        if (old != null) {
            try {
                old.close(1000, reason)
            } catch (e: Exception) {
                runCatching { Log.w(TAG, "Error closing previous socket: ${e.message}") }
            }
        }
    }

    private fun connectInternalLocked(serverIp: String, serverPort: Int) {
        val url = buildWebSocketUrl(serverIp, serverPort)
        val request = try {
            Request.Builder().url(url).build()
        } catch (e: IllegalArgumentException) {
            runCatching { Log.e(TAG, "Invalid WebSocket URL: $url") }
            _connectionState.value = ConnectionState.ERROR
            return
        }

        try {
            webSocket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    synchronized(connectionLock) {
                        if (this@AquaWebSocketClient.webSocket !== webSocket) return
                        reconnectAttempts = 0
                        reconnectJob?.cancel()
                        reconnectJob = null
                        _connectionState.value = ConnectionState.CONNECTED
                    }
                    runCatching { Log.d(TAG, "WebSocket connected to $url") }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (this@AquaWebSocketClient.webSocket !== webSocket) return
                    scope.launch { _messages.send(text) }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    synchronized(connectionLock) {
                        if (this@AquaWebSocketClient.webSocket !== webSocket) return
                        this@AquaWebSocketClient.webSocket = null
                        _connectionState.value = ConnectionState.ERROR
                        if (!intentionalDisconnect) {
                            scheduleReconnectLocked(serverIp, serverPort)
                        }
                    }
                    runCatching {
                        Log.w(TAG, "ESP32 unreachable at $url (${t.javaClass.simpleName}): ${t.message}")
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    if (this@AquaWebSocketClient.webSocket !== webSocket) return
                    runCatching { Log.d(TAG, "WebSocket closing: $reason") }
                    try {
                        webSocket.close(1000, null)
                    } catch (e: Exception) {
                        runCatching { Log.w(TAG, "Error closing WebSocket: ${e.message}") }
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    synchronized(connectionLock) {
                        if (this@AquaWebSocketClient.webSocket !== webSocket) return
                        this@AquaWebSocketClient.webSocket = null
                        _connectionState.value = ConnectionState.DISCONNECTED
                        if (!intentionalDisconnect) {
                            scheduleReconnectLocked(serverIp, serverPort)
                        }
                    }
                    runCatching { Log.d(TAG, "WebSocket closed: $reason") }
                }
            })
        } catch (e: Exception) {
            runCatching { Log.e(TAG, "Failed to open WebSocket: ${e.message}") }
            _connectionState.value = ConnectionState.ERROR
            if (!intentionalDisconnect) {
                scheduleReconnectLocked(serverIp, serverPort)
            }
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
            val currentSocket = synchronized(connectionLock) { webSocket }
            val sent = currentSocket?.send(json.toString()) ?: false
            if (!sent) {
                runCatching { Log.w(TAG, "Command not sent (socket disconnected): $command") }
                null
            } else {
                runCatching { Log.d(TAG, "Sent v13.0 command [$requestId]: $command") }
                requestId
            }
        } catch (e: Exception) {
            runCatching { Log.e(TAG, "Failed to send command '$command': ${e.message}") }
            null
        }
    }

    override suspend fun sendCommand(command: String, targetSessionId: String): String? {
        return sendCommand(command)
    }

    override fun disconnect() {
        synchronized(connectionLock) {
            intentionalDisconnect = true
            activeEndpoint = null
            closeCurrentSocketLocked("Client disconnect")
            _connectionState.value = ConnectionState.DISCONNECTED
        }
    }

    /**
     * Self-healing exponential backoff (2s -> 4s -> 8s -> 16s -> 30s), then maintains
     * a steady 30-second retry heartbeat indefinitely while not intentionally disconnected.
     */
    private fun scheduleReconnectLocked(serverIp: String, serverPort: Int) {
        reconnectJob?.cancel()
        reconnectAttempts++

        val shift = (reconnectAttempts - 1).coerceAtMost(4)
        val delayMs = (BASE_DELAY_MS * (1L shl shift)).coerceAtMost(MAX_RETRY_DELAY_MS)

        reconnectJob = scope.launch {
            runCatching {
                Log.d(TAG, "Self-healing reconnect attempt #$reconnectAttempts in ${delayMs}ms...")
            }
            delay(delayMs)
            synchronized(connectionLock) {
                val target = activeEndpoint
                if (!intentionalDisconnect && target != null && target.first == serverIp && target.second == serverPort) {
                    _connectionState.value = ConnectionState.CONNECTING
                    connectInternalLocked(serverIp, serverPort)
                }
            }
        }
    }

    override fun destroy() {
        disconnect()
        scope.cancel()
    }

    companion object {
        private const val TAG = "AquaWebSocket"
        private const val BASE_DELAY_MS = 2_000L
        private const val MAX_RETRY_DELAY_MS = 30_000L

        /**
         * Normalizes user-entered host/IP/URL into a valid ws:// or wss:// endpoint,
         * always appending :$serverPort when a scheme or bare host omits an explicit port.
         */
        fun buildWebSocketUrl(serverIp: String, serverPort: Int): String {
            val trimmed = serverIp.trim()
            val safePort = serverPort.coerceIn(1, 65535)

            val (scheme, remainder) = when {
                trimmed.startsWith("wss://", ignoreCase = true) -> "wss://" to trimmed.substring(6)
                trimmed.startsWith("ws://", ignoreCase = true) -> "ws://" to trimmed.substring(5)
                else -> "ws://" to trimmed
            }

            val slashIndex = remainder.indexOf('/')
            val authority = if (slashIndex >= 0) remainder.substring(0, slashIndex) else remainder
            val path = if (slashIndex >= 0) remainder.substring(slashIndex) else ""

            val hasExplicitPort = if (authority.startsWith("[")) {
                authority.contains("]:")
            } else {
                authority.count { it == ':' } == 1
            }

            val normalizedAuthority = if (hasExplicitPort || authority.isEmpty()) {
                authority
            } else {
                "$authority:$safePort"
            }

            return "$scheme$normalizedAuthority$path"
        }
    }
}
