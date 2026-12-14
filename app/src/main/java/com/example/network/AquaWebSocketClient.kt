package com.example.network

import android.util.Log
import com.example.data.models.ScadaCommandPayload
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
import java.util.concurrent.TimeUnit

class AquaWebSocketClient : AquaTransport {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .pingInterval(15, TimeUnit.SECONDS)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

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

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    override val events: Flow<TransportEvent> = _messages.receiveAsFlow().map {
        TransportEvent.RawJsonMessage(it)
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    fun connect(serverIp: String, serverPort: Int = 80) {
        val cleanIp = serverIp.trim()
        if (cleanIp.isEmpty()) return
        synchronized(connectionLock) {
            if (activeEndpoint == (cleanIp to serverPort) &&
                (_connectionState.value == ConnectionState.CONNECTED || _connectionState.value == ConnectionState.CONNECTING)
            ) {
                return
            }
            closeCurrentSocketLocked("Reconnecting")
            intentionalDisconnect = false
            reconnectAttempts = 0
            activeEndpoint = cleanIp to serverPort
            _connectionState.value = ConnectionState.CONNECTING
            scope.launch {
                synchronized(connectionLock) {
                    if (!intentionalDisconnect && activeEndpoint == (cleanIp to serverPort)) {
                        connectInternalLocked(cleanIp, serverPort)
                    }
                }
            }
        }
    }

    private fun closeCurrentSocketLocked(reason: String) {
        reconnectJob?.cancel()
        reconnectJob = null
        val old = webSocket
        webSocket = null
        if (old != null) {
            runCatching { old.close(1000, reason) }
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
                    runCatching { Log.d(TAG, "LAN WebSocket connected: $url") }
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
                    runCatching { Log.w(TAG, "LAN WebSocket failure ($url): ${t.message}") }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    if (this@AquaWebSocketClient.webSocket !== webSocket) return
                    runCatching { webSocket.close(1000, null) }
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
                }
            })
        } catch (e: Exception) {
            runCatching { Log.e(TAG, "Failed to open LAN WebSocket: ${e.message}") }
            _connectionState.value = ConnectionState.ERROR
            if (!intentionalDisconnect) {
                scheduleReconnectLocked(serverIp, serverPort)
            }
        }
    }

    override suspend fun sendCommandPayload(payload: ScadaCommandPayload): Boolean {
        return try {
            val json = TelemetryJsonParser.serializeCommandJson(payload)
            val currentSocket = synchronized(connectionLock) { webSocket }
            val sent = currentSocket?.send(json) ?: false
            if (!sent) {
                runCatching { Log.w(TAG, "LAN command not sent (disconnected): ${payload.cmdId}") }
            }
            sent
        } catch (e: Exception) {
            runCatching { Log.e(TAG, "Failed sending LAN command: ${e.message}") }
            false
        }
    }

    override fun disconnect() {
        synchronized(connectionLock) {
            intentionalDisconnect = true
            activeEndpoint = null
            closeCurrentSocketLocked("Client disconnect")
            _connectionState.value = ConnectionState.DISCONNECTED
        }
    }

    private fun scheduleReconnectLocked(serverIp: String, serverPort: Int) {
        reconnectJob?.cancel()
        reconnectAttempts++
        val shift = (reconnectAttempts - 1).coerceAtMost(4)
        val delayMs = (BASE_DELAY_MS * (1L shl shift)).coerceAtMost(MAX_RETRY_DELAY_MS)

        reconnectJob = scope.launch {
            delay(delayMs)
            synchronized(connectionLock) {
                val target = activeEndpoint
                if (!intentionalDisconnect && target == (serverIp to serverPort)) {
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
         * Normalizes ESP32 LAN IP/host into ws://<localIp>/ws (or ws://<ip>:<port>/ws when port != 80).
         */
        fun buildWebSocketUrl(serverIp: String, serverPort: Int = 80): String {
            val trimmed = serverIp.trim()
            val safePort = serverPort.coerceIn(1, 65535)

            val (scheme, remainder) = when {
                trimmed.startsWith("wss://", ignoreCase = true) -> "wss://" to trimmed.substring(6)
                trimmed.startsWith("ws://", ignoreCase = true) -> "ws://" to trimmed.substring(5)
                else -> "ws://" to trimmed
            }

            val slashIndex = remainder.indexOf('/')
            val authority = if (slashIndex >= 0) remainder.substring(0, slashIndex) else remainder
            val rawPath = if (slashIndex >= 0) remainder.substring(slashIndex) else ""
            val path = if (rawPath.isBlank() || rawPath == "/") "/ws" else rawPath

            val hasExplicitPort = if (authority.startsWith("[")) {
                authority.contains("]:")
            } else {
                authority.count { it == ':' } == 1
            }

            val normalizedAuthority = when {
                authority.isEmpty() -> ""
                hasExplicitPort -> authority
                safePort == 80 && scheme == "ws://" -> authority
                safePort == 443 && scheme == "wss://" -> authority
                else -> "$authority:$safePort"
            }

            return "$scheme$normalizedAuthority$path"
        }
    }
}
