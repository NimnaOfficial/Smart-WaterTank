package com.example.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

/**
 * Registers AquaIntel IoT v13.0's 5 multi-tier Android 8–16 Notification Channels.
 */
object AquaNotificationChannels {

    const val CHANNEL_CRITICAL_SAFETY = "aquaintel_critical_safety_v1"
    const val CHANNEL_LIVE_ACTIVITY = "aquaintel_live_activity_v1"
    const val CHANNEL_WATER_MILESTONES = "aquaintel_water_milestones_v1"
    const val CHANNEL_SYSTEM_SYNC = "aquaintel_system_sync_v1"
    const val CHANNEL_SMART_ADVISOR = "aquaintel_smart_advisor_v1"

    private val URGENT_DOUBLE_PULSE_PATTERN = longArrayOf(0L, 260L, 140L, 260L, 180L, 420L)

    fun registerAll(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val alarmAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // 1. Critical Safety & Pump Faults (HIGH, heads-up, lockscreen public, urgent double-pulse)
        val critical = NotificationChannel(
            CHANNEL_CRITICAL_SAFETY,
            "Critical Safety & Pump Faults",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "High-priority alerts for DRY_RUN_FAULT, OVERFLOW_RISK, ultrasonic faults, and ESP32 offline lockouts."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableLights(true)
            lightColor = 0xFFEF4444.toInt()
            enableVibration(true)
            vibrationPattern = URGENT_DOUBLE_PULSE_PATTERN
            setSound(alarmSound, alarmAttrs)
            setBypassDnd(true)
        }

        // 2. Live Tank Fill / Drain Tracker (LOW, silent ongoing determinate progress bar)
        val liveActivity = NotificationChannel(
            CHANNEL_LIVE_ACTIVITY,
            "Live Tank Fill / Drain Tracker",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Pinned real-time progress bar showing tank level, liters, flow rate, and ETA during active fill or drain cycles."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        // 3. Water Level & Cycle Milestones (DEFAULT)
        val milestones = NotificationChannel(
            CHANNEL_WATER_MILESTONES,
            "Water Level & Cycle Milestones",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Auto-fill start/completion, low-water warnings, critical reserve alerts, and daily usage summaries."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableLights(true)
            lightColor = 0xFF00D4FF.toInt()
        }

        // 4. Connection & Hardware Sync (LOW)
        val systemSync = NotificationChannel(
            CHANNEL_SYSTEM_SYNC,
            "Connection & Hardware Sync",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Cloud to Local LAN automatic failover, Cloud Sync recovery, calibration confirmation, and ACK timeouts."
            setSound(null, null)
            enableVibration(false)
        }

        // 5. Smart Water Advisor & Insights (LOW)
        val smartAdvisor = NotificationChannel(
            CHANNEL_SMART_ADVISOR,
            "Smart Water Advisor & Insights",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Abnormal continuous flow / leak detection, daily water spikes, and ultrasonic sensor noise diagnostics."
            setSound(null, null)
            enableVibration(false)
        }

        nm.createNotificationChannels(
            listOf(critical, liveActivity, milestones, systemSync, smartAdvisor)
        )
    }

    fun channelIdFor(category: NotificationCategory): String = when (category) {
        NotificationCategory.CRITICAL -> CHANNEL_CRITICAL_SAFETY
        NotificationCategory.WATER_CYCLES -> CHANNEL_WATER_MILESTONES
        NotificationCategory.SYSTEM_SYNC -> CHANNEL_SYSTEM_SYNC
        NotificationCategory.SMART_ADVISOR -> CHANNEL_SMART_ADVISOR
    }
}
