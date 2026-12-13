package com.example.notifications

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.local.AquaDatabase
import com.example.data.local.NotificationEntity
import com.example.data.models.ActiveLinkSource
import com.example.data.models.TelemetryData
import com.example.data.models.TransportMode
import com.example.data.models.WatchdogState
import com.example.data.preferences.AppConfig
import com.example.data.preferences.AppPreferencesRepository
import com.example.network.AquaFirebaseClient
import com.example.network.AquaWebSocketClient
import com.example.network.TelemetryJsonParser
import com.example.network.TransportEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Opt-in battery-conscious Android dataSync ForegroundService ("Always-On Real-Time Monitor").
 * OFF by default; when enabled in Settings, keeps Cloud Firestore + Local LAN WebSocket
 * auto-failover telemetry monitoring alive while the screen is locked or app is minimized.
 */
class AquaScadaMonitorService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var notifManager: AquaNotificationManager
    private lateinit var prefsRepo: AppPreferencesRepository
    private val engine = NotificationIntelligenceEngine()
    private val wsClient = AquaWebSocketClient()
    private var firebaseClient: AquaFirebaseClient? = null
    private var monitorJob: Job? = null

    @Volatile
    private var latestConfig = AppConfig()
    @Volatile
    private var lastCloudElapsedMs = 0L
    @Volatile
    private var lastLanElapsedMs = 0L
    @Volatile
    private var lanFailoverActive = false
    @Volatile
    private var lastTelemetry = TelemetryData()

    override fun onCreate() {
        super.onCreate()
        notifManager = AquaNotificationManager(applicationContext)
        prefsRepo = AppPreferencesRepository(applicationContext)
        firebaseClient = runCatching { AquaFirebaseClient(applicationContext) }.getOrNull()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = notifManager.buildMonitorForegroundNotification(
            "Monitoring ESP32 ultrasonic telemetry & safety interlocks"
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    AquaNotificationManager.ID_MONITOR_FOREGROUND,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(AquaNotificationManager.ID_MONITOR_FOREGROUND, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unable to enter foreground mode: ${e.message}", e)
            stopSelf()
            return START_NOT_STICKY
        }

        if (monitorJob == null) {
            startMonitoringLoop()
        }
        return START_STICKY
    }

    private fun startMonitoringLoop() {
        monitorJob = scope.launch {
            launch {
                prefsRepo.appConfig.collect { cfg ->
                    latestConfig = cfg
                    if (!cfg.notifications.alwaysOnMonitorEnabled) {
                        stopSelf()
                        return@collect
                    }
                    when (cfg.transportMode) {
                        TransportMode.FIREBASE_CLOUD -> {
                            firebaseClient?.connectDevice(cfg.deviceId, cfg.esp32AuthUid)
                        }
                        TransportMode.LOCAL_WEBSOCKET -> {
                            firebaseClient?.disconnect()
                            if (cfg.serverIp.isNotBlank()) {
                                wsClient.connect(cfg.serverIp, cfg.serverPort)
                            }
                        }
                        TransportMode.SIMULATOR -> {
                            firebaseClient?.disconnect()
                            wsClient.disconnect()
                        }
                    }
                }
            }

            firebaseClient?.let { fb ->
                launch {
                    fb.events.collect { evt ->
                        if (evt is TransportEvent.CloudTelemetrySnapshot && !evt.isFromCache) {
                            lastCloudElapsedMs = SystemClock.elapsedRealtime()
                            if (lanFailoverActive) {
                                lanFailoverActive = false
                                wsClient.disconnect()
                            }
                            processBackgroundTelemetry(evt.telemetry, ActiveLinkSource.CLOUD_SYNC)
                        }
                    }
                }
            }

            launch {
                wsClient.events.collect { evt ->
                    if (evt is TransportEvent.RawJsonMessage) {
                        val parsed = TelemetryJsonParser.parseJsonTelemetry(evt.json, latestConfig.calibration)
                            ?: return@collect
                        lastLanElapsedMs = SystemClock.elapsedRealtime()
                        processBackgroundTelemetry(parsed, ActiveLinkSource.LOCAL_LAN)
                    }
                }
            }

            // Watchdog & automatic Cloud -> LAN failover check every 3s (battery-friendly)
            launch {
                while (isActive) {
                    delay(3_000L)
                    val cfg = latestConfig
                    if (cfg.transportMode == TransportMode.SIMULATOR) continue
                    val now = SystemClock.elapsedRealtime()
                    val cloudAge = if (lastCloudElapsedMs > 0L) now - lastCloudElapsedMs else Long.MAX_VALUE
                    val lanAge = if (lastLanElapsedMs > 0L) now - lastLanElapsedMs else Long.MAX_VALUE

                    if (cfg.transportMode == TransportMode.FIREBASE_CLOUD &&
                        cloudAge > 10_000L &&
                        cfg.autoFailoverEnabled &&
                        cfg.serverIp.isNotBlank() &&
                        !lanFailoverActive
                    ) {
                        lanFailoverActive = true
                        wsClient.connect(cfg.serverIp, cfg.serverPort)
                    }

                    val bothStale = cloudAge > 10_000L && lanAge > 10_000L && (lastCloudElapsedMs > 0L || lastLanElapsedMs > 0L)
                    if (bothStale && !AquaNotificationBus.isAppInForeground) {
                        val latestSeen = maxOf(lastCloudElapsedMs, lastLanElapsedMs)
                        val staleSec = ((now - latestSeen) / 1000L).coerceAtLeast(10L)
                        evaluateAndDispatch(
                            telemetry = lastTelemetry,
                            watchdog = WatchdogState(isOffline = true, staleSeconds = staleSec, lastSeenElapsedMs = latestSeen),
                            activeLink = ActiveLinkSource.OFFLINE
                        )
                    }
                }
            }
        }
    }

    private suspend fun processBackgroundTelemetry(
        telemetry: TelemetryData,
        source: ActiveLinkSource
    ) {
        lastTelemetry = telemetry
        // Avoid duplicate notifications when the foreground ViewModel is already active & driving UI
        if (AquaNotificationBus.isAppInForeground) return
        evaluateAndDispatch(
            telemetry = telemetry,
            watchdog = WatchdogState(isOffline = false, staleSeconds = 0L, lastSeenElapsedMs = SystemClock.elapsedRealtime()),
            activeLink = source
        )
    }

    private suspend fun evaluateAndDispatch(
        telemetry: TelemetryData,
        watchdog: WatchdogState,
        activeLink: ActiveLinkSource
    ) {
        val cfg = latestConfig
        val cal = Calendar.getInstance()
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val evaluation = engine.evaluateTelemetry(
            telemetry = telemetry,
            calibration = cfg.calibration,
            watchdog = watchdog,
            activeLink = activeLink,
            prefs = cfg.notifications,
            nowMs = System.currentTimeMillis(),
            minuteOfDay = minuteOfDay
        )

        val dao = AquaDatabase.getDatabase(applicationContext).notificationDao()
        evaluation.events.forEach { evt ->
            dao.insert(
                NotificationEntity(
                    title = evt.title,
                    body = evt.body,
                    category = evt.category.wireName,
                    severity = evt.severity.wireName,
                    telemetrySnapshot = evt.telemetrySnapshot,
                    faultCode = evt.faultCode,
                    targetTab = evt.targetTab.route,
                    isRead = false,
                    isAcknowledged = false,
                    isActiveCritical = evt.isActiveCritical,
                    timestamp = evt.timestampMs
                )
            )
            notifManager.postEventNotification(evt)
        }
        if (evaluation.events.isNotEmpty()) {
            dao.pruneOld(250)
        }

        when (val live = evaluation.liveActivity) {
            is LiveActivityDecision.ShowOrUpdate -> notifManager.postOrUpdateLiveActivity(live.state)
            is LiveActivityDecision.Dismiss -> notifManager.dismissLiveActivity()
            is LiveActivityDecision.Unchanged -> Unit
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        monitorJob?.cancel()
        firebaseClient?.destroy()
        wsClient.destroy()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AquaScadaMonitorSvc"
        private const val ACTION_STOP = "com.example.notifications.ACTION_STOP_MONITOR"

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, AquaScadaMonitorService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }.onFailure {
                Log.w(TAG, "Failed to start AquaScadaMonitorService: ${it.message}")
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context.applicationContext, AquaScadaMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching {
                context.applicationContext.stopService(intent)
            }
        }
    }
}
