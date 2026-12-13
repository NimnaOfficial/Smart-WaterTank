package com.example.notifications

import android.util.Log
import com.example.data.local.AquaDatabase
import com.example.data.local.NotificationEntity
import com.example.data.preferences.AppPreferencesRepository
import com.example.network.AquaFirebaseClient
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Firebase Cloud Messaging service handling real-time background SCADA pushes when the app
 * is minimized or terminated, and syncing refreshed tokens to users/{uid}/fcmTokens/{tokenId}.
 */
class AquaFirebaseMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "Received refreshed FCM token (len=${token.length})")
        serviceScope.launch {
            runCatching {
                val prefsRepo = AppPreferencesRepository(applicationContext)
                val config = prefsRepo.appConfig.first()
                val installId = prefsRepo.getOrCreateFcmInstallId()
                val fb = AquaFirebaseClient(applicationContext)
                fb.syncFcmToken(installId = installId, token = token, deviceId = config.deviceId)
                fb.destroy()
            }.onFailure {
                Log.w(TAG, "FCM token Firestore sync deferred: ${it.message}")
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val notif = message.notification

        val rawType = data["type"] ?: if (data["faultCode"].orEmpty() != "NONE" && !data["faultCode"].isNullOrBlank()) {
            NotificationCategory.CRITICAL.wireName
        } else {
            NotificationCategory.WATER_CYCLES.wireName
        }
        val category = NotificationCategory.fromWire(rawType)
        val faultCode = data["faultCode"]?.takeIf { it.isNotBlank() } ?: "NONE"
        val title = data["title"]?.takeIf { it.isNotBlank() } ?: notif?.title ?: "AquaIntel Alert"
        val body = data["body"]?.takeIf { it.isNotBlank() } ?: notif?.body ?: "New water tank update received."
        val targetTab = NotificationTargetTab.fromWire(
            data["targetTab"] ?: when (category) {
                NotificationCategory.CRITICAL -> NotificationTargetTab.CONTROLS.route
                NotificationCategory.SMART_ADVISOR -> NotificationTargetTab.ANALYTICS.route
                NotificationCategory.SYSTEM_SYNC -> NotificationTargetTab.SETTINGS.route
                NotificationCategory.WATER_CYCLES -> NotificationTargetTab.DASHBOARD.route
            }
        )
        val levelStr = data["levelPercent"]?.takeIf { it.isNotBlank() }
        val flowStr = data["flowRateLpm"]?.takeIf { it.isNotBlank() }
        val snapshotPill = buildString {
            if (levelStr != null) append("$levelStr%")
            if (flowStr != null) {
                if (isNotEmpty()) append(" • ")
                append("$flowStr L/min")
            }
        }
        val ts = data["timestamp"]?.toLongOrNull() ?: System.currentTimeMillis()

        val event = NotificationEvent(
            dedupKey = "FCM_${category.wireName}_${faultCode}_${ts / 5000L}",
            title = title,
            body = body,
            category = category,
            severity = if (category == NotificationCategory.CRITICAL) NotificationSeverity.CRITICAL else NotificationSeverity.DEFAULT,
            telemetrySnapshot = snapshotPill,
            faultCode = faultCode,
            targetTab = targetTab,
            inlineAction = if (category == NotificationCategory.CRITICAL) NotificationInlineAction.STOP_PUMP else NotificationInlineAction.VIEW,
            timestampMs = ts,
            isActiveCritical = category == NotificationCategory.CRITICAL
        )

        serviceScope.launch {
            runCatching {
                val prefsRepo = AppPreferencesRepository(applicationContext)
                val notifPrefs = prefsRepo.appConfig.first().notifications
                val cal = Calendar.getInstance()
                val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
                val engine = NotificationIntelligenceEngine()
                val allowed = engine.evaluateExplicitEvent(
                    event = event,
                    prefs = notifPrefs,
                    nowMs = System.currentTimeMillis(),
                    minuteOfDay = minuteOfDay,
                    bypassCooldown = true
                )

                // Always persist into Room v4 Notification Center inbox
                val dao = AquaDatabase.getDatabase(applicationContext).notificationDao()
                dao.insert(
                    NotificationEntity(
                        title = event.title,
                        body = event.body,
                        category = event.category.wireName,
                        severity = event.severity.wireName,
                        telemetrySnapshot = event.telemetrySnapshot,
                        faultCode = event.faultCode,
                        targetTab = event.targetTab.route,
                        isRead = false,
                        isAcknowledged = false,
                        isActiveCritical = event.isActiveCritical,
                        timestamp = event.timestampMs
                    )
                )
                dao.pruneOld(250)

                if (allowed != null) {
                    AquaNotificationManager(applicationContext).postEventNotification(allowed)
                }
            }.onFailure {
                Log.e(TAG, "Error handling FCM message: ${it.message}", it)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        private const val TAG = "AquaFcmService"
    }
}
