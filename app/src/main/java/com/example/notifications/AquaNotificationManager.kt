package com.example.notifications

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unified Android System Notification Manager for AquaIntel IoT v13.0:
 * - Posts 5-tier channel notifications with BigTextStyle & colorized accents
 * - Pinned AliExpress-style determinate Live Fill/Drain progress notification
 * - Lockscreen quick actions (EMERGENCY STOP, MUTE ALARM, RESET FAULT, STOP NOW, OPEN LIVE)
 * - Smart Grouping ("AQUAINTEL_EVENTS") with InboxStyle summary when 2+ non-critical notifications stack
 * - Exact deep-link routing into MainActivity tabs
 */
class AquaNotificationManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val nm = NotificationManagerCompat.from(appContext)
    private val recentNonCriticalLines = CopyOnWriteArrayList<String>()

    init {
        AquaNotificationChannels.registerAll(appContext)
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun postEventNotification(event: NotificationEvent) {
        if (!hasNotificationPermission()) {
            Log.d(TAG, "POST_NOTIFICATIONS not granted — skipping shade notification for ${event.title}")
            return
        }
        AquaNotificationChannels.registerAll(appContext)

        val channelId = AquaNotificationChannels.channelIdFor(event.category)
        val contentIntent = buildDeepLinkPendingIntent(
            targetTab = event.targetTab,
            highlightFault = event.faultCode,
            requestCode = NEXT_REQUEST_CODE.incrementAndGet()
        )

        val accentColor = when (event.category) {
            NotificationCategory.CRITICAL -> COLOR_BLOOD_RED
            NotificationCategory.WATER_CYCLES -> COLOR_LUMINOUS_CYAN
            NotificationCategory.SYSTEM_SYNC -> COLOR_PRO_PURPLE
            NotificationCategory.SMART_ADVISOR -> COLOR_WARNING_AMBER
        }

        val expandedBody = if (event.telemetrySnapshot.isNotBlank()) {
            "${event.body}\nSnapshot: ${event.telemetrySnapshot}"
        } else {
            event.body
        }

        val builder = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(event.title)
            .setContentText(event.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedBody))
            .setColor(accentColor)
            .setContentIntent(contentIntent)
            .setWhen(event.timestampMs)
            .setShowWhen(true)
            .setAutoCancel(event.category != NotificationCategory.CRITICAL)

        if (event.category == NotificationCategory.CRITICAL) {
            builder
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setColorized(true)
                .addAction(
                    android.R.drawable.ic_lock_power_off,
                    "EMERGENCY STOP",
                    buildShadeActionPendingIntent(ShadeActionType.EMERGENCY_STOP, ID_CRITICAL_SAFETY)
                )
                .addAction(
                    android.R.drawable.ic_lock_silent_mode,
                    "MUTE ALARM",
                    buildShadeActionPendingIntent(ShadeActionType.MUTE_ALARM, ID_CRITICAL_SAFETY)
                )

            if (event.faultCode != "NONE" && event.faultCode != "ESP32_OFFLINE") {
                builder.addAction(
                    android.R.drawable.ic_menu_revert,
                    "RESET FAULT",
                    buildShadeActionPendingIntent(ShadeActionType.RESET_FAULT, ID_CRITICAL_SAFETY)
                )
            }
            safeNotify(ID_CRITICAL_SAFETY, builder.build())
        } else {
            val notifId = ID_EVENT_BASE + (NEXT_EVENT_ID.incrementAndGet() % 400)
            builder
                .setPriority(
                    if (event.severity == NotificationSeverity.HIGH) NotificationCompat.PRIORITY_DEFAULT
                    else NotificationCompat.PRIORITY_LOW
                )
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setGroup(GROUP_AQUAINTEL_EVENTS)

            if (event.inlineAction == NotificationInlineAction.STOP_PUMP) {
                builder.addAction(
                    android.R.drawable.ic_lock_power_off,
                    "STOP NOW",
                    buildShadeActionPendingIntent(ShadeActionType.STOP_FILL, notifId)
                )
            }

            safeNotify(notifId, builder.build())

            // Maintain smart InboxStyle group summary when 2+ non-critical notifications stack
            recentNonCriticalLines.add(0, "${event.title} — ${event.body}")
            while (recentNonCriticalLines.size > 6) {
                recentNonCriticalLines.removeAt(recentNonCriticalLines.lastIndex)
            }
            if (recentNonCriticalLines.size >= 2) {
                postGroupSummary()
            }
        }
    }

    /**
     * Updates the pinned Critical Safety notification immediately when operator taps
     * EMERGENCY STOP from the lockscreen/shade.
     */
    fun updateCriticalToEmergencyStopPending() {
        if (!hasNotificationPermission()) return
        val contentIntent = buildDeepLinkPendingIntent(
            targetTab = NotificationTargetTab.CONTROLS,
            highlightFault = "EMERGENCY_STOP",
            requestCode = 9101
        )
        val notification = NotificationCompat.Builder(appContext, AquaNotificationChannels.CHANNEL_CRITICAL_SAFETY)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("Emergency Stop Sent — Confirming...")
            .setContentText("All 4 ESP32 relays commanded OFF. Awaiting hardware ACK confirmation.")
            .setColor(COLOR_BLOOD_RED)
            .setColorized(true)
            .setSilent(true)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        safeNotify(ID_CRITICAL_SAFETY, notification)
    }

    /**
     * AliExpress-style live determinate Fill/Drain tracking notification.
     */
    fun postOrUpdateLiveActivity(state: LiveActivityState): Notification? {
        AquaNotificationChannels.registerAll(appContext)
        val openLiveIntent = buildDeepLinkPendingIntent(
            targetTab = NotificationTargetTab.DASHBOARD,
            highlightFault = "NONE",
            requestCode = 9201
        )
        val stopNowIntent = buildShadeActionPendingIntent(ShadeActionType.STOP_FILL, ID_LIVE_ACTIVITY)

        val title = if (state.isFilling) {
            "Filling Tank • ${state.levelPercent}%"
        } else {
            "Draining Tank • ${state.levelPercent}%"
        }
        val tint = if (state.isFilling) COLOR_LUMINOUS_CYAN else COLOR_PRO_PURPLE

        val notification = NotificationCompat.Builder(appContext, AquaNotificationChannels.CHANNEL_LIVE_ACTIVITY)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(title)
            .setContentText(state.subtext)
            .setSubText(if (state.isFilling) "ACTIVE FILL" else "ACTIVE DRAIN")
            .setProgress(100, state.levelPercent.coerceIn(0, 100), false)
            .setColor(tint)
            .setColorized(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openLiveIntent)
            .addAction(android.R.drawable.ic_lock_power_off, "STOP NOW", stopNowIntent)
            .addAction(android.R.drawable.ic_menu_view, "OPEN LIVE", openLiveIntent)
            .build()

        if (hasNotificationPermission()) {
            safeNotify(ID_LIVE_ACTIVITY, notification)
        }
        return notification
    }

    fun dismissLiveActivity() {
        runCatching { nm.cancel(ID_LIVE_ACTIVITY) }
    }

    fun buildMonitorForegroundNotification(statusLine: String): Notification {
        AquaNotificationChannels.registerAll(appContext)
        val openIntent = buildDeepLinkPendingIntent(
            targetTab = NotificationTargetTab.DASHBOARD,
            highlightFault = "NONE",
            requestCode = 9301
        )
        return NotificationCompat.Builder(appContext, AquaNotificationChannels.CHANNEL_SYSTEM_SYNC)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("AquaIntel Real-Time SCADA Monitor")
            .setContentText(statusLine)
            .setColor(COLOR_PRO_PURPLE)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .build()
    }

    private fun postGroupSummary() {
        val inbox = NotificationCompat.InboxStyle()
            .setBigContentTitle("AquaIntel IoT Events (${recentNonCriticalLines.size})")
        recentNonCriticalLines.take(5).forEach { inbox.addLine(it) }

        val summary = NotificationCompat.Builder(appContext, AquaNotificationChannels.CHANNEL_WATER_MILESTONES)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("AquaIntel Water Alerts")
            .setContentText("${recentNonCriticalLines.size} recent tank updates")
            .setStyle(inbox)
            .setColor(COLOR_LUMINOUS_CYAN)
            .setGroup(GROUP_AQUAINTEL_EVENTS)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(
                buildDeepLinkPendingIntent(
                    targetTab = NotificationTargetTab.DASHBOARD,
                    highlightFault = "NONE",
                    requestCode = 9401
                )
            )
            .build()

        safeNotify(ID_GROUP_SUMMARY, summary)
    }

    private fun buildDeepLinkPendingIntent(
        targetTab: NotificationTargetTab,
        highlightFault: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AquaNotificationBus.EXTRA_TARGET_TAB, targetTab.route)
            putExtra(AquaNotificationBus.EXTRA_HIGHLIGHT_FAULT, highlightFault)
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun buildShadeActionPendingIntent(
        actionType: ShadeActionType,
        notificationId: Int
    ): PendingIntent {
        val intent = Intent(appContext, AquaNotificationActionReceiver::class.java).apply {
            action = "com.example.notifications.ACTION_${actionType.name}"
            putExtra(AquaNotificationBus.EXTRA_ACTION_TYPE, actionType.name)
            putExtra(AquaNotificationBus.EXTRA_NOTIFICATION_ID, notificationId)
        }
        return PendingIntent.getBroadcast(
            appContext,
            (actionType.ordinal + 1) * 1000 + (notificationId % 900),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun safeNotify(id: Int, notification: Notification) {
        try {
            nm.notify(id, notification)
        } catch (se: SecurityException) {
            Log.w(TAG, "Notification notify skipped (permission revoked): ${se.message}")
        }
    }

    companion object {
        private const val TAG = "AquaNotifManager"
        const val GROUP_AQUAINTEL_EVENTS = "AQUAINTEL_EVENTS"
        const val ID_CRITICAL_SAFETY = 1001
        const val ID_LIVE_ACTIVITY = 1002
        const val ID_MONITOR_FOREGROUND = 1003
        const val ID_GROUP_SUMMARY = 1004
        const val ID_EVENT_BASE = 2000

        private const val COLOR_LUMINOUS_CYAN = 0xFF00D4FF.toInt()
        private const val COLOR_PRO_PURPLE = 0xFF8B5CF6.toInt()
        private const val COLOR_BLOOD_RED = 0xFFEF4444.toInt()
        private const val COLOR_WARNING_AMBER = 0xFFF59E0B.toInt()

        private val NEXT_EVENT_ID = AtomicInteger(1)
        private val NEXT_REQUEST_CODE = AtomicInteger(5000)
    }
}
