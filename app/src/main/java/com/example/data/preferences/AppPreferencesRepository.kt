package com.example.data.preferences

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.models.TankCalibration
import com.example.data.models.TransportMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.UUID

private val Context.dataStore by preferencesDataStore(name = "aqua_settings")

@Immutable
data class NotificationPreferences(
    val criticalEnabled: Boolean = true,
    val liveActivityEnabled: Boolean = true,
    val milestonesEnabled: Boolean = true,
    val systemSyncEnabled: Boolean = true,
    val smartAdvisorEnabled: Boolean = true,
    val alwaysOnMonitorEnabled: Boolean = false,
    val quietHoursEnabled: Boolean = false,
    val quietStartMinutes: Int = 22 * 60 + 30, // 22:30
    val quietEndMinutes: Int = 6 * 60 + 30,    // 06:30
    val criticalOverridesQuietHours: Boolean = true
) {
    fun formatMinutes(totalMinutes: Int): String {
        val norm = ((totalMinutes % 1440) + 1440) % 1440
        val h = norm / 60
        val m = norm % 60
        return "%02d:%02d".format(h, m)
    }
}

@Immutable
data class AppConfig(
    val transportMode: TransportMode = TransportMode.FIREBASE_CLOUD,
    val deviceId: String = "aquaintel_01",
    val esp32AuthUid: String = AppPreferencesRepository.DEFAULT_ESP32_AUTH_UID,
    val serverIp: String = "192.168.1.105",
    val serverPort: Int = 80,
    val simulationMode: Boolean = false,
    val isProMode: Boolean = false,
    val auxRelayLabel: String = "Aux / Spare",
    val alarmSoundEnabled: Boolean = true,
    val alarmHapticsEnabled: Boolean = true,
    val autoFailoverEnabled: Boolean = true,
    val calibration: TankCalibration = TankCalibration(),
    val notifications: NotificationPreferences = NotificationPreferences(),
    val fcmInstallId: String = ""
)

class AppPreferencesRepository(private val context: Context) {

    companion object {
        val TRANSPORT_MODE_KEY = stringPreferencesKey("transport_mode")
        val DEVICE_ID_KEY = stringPreferencesKey("device_id")
        val ESP32_AUTH_UID_KEY = stringPreferencesKey("esp32_auth_uid")
        val SERVER_IP_KEY = stringPreferencesKey("server_ip")
        val SERVER_PORT_KEY = intPreferencesKey("server_port")
        val SIMULATION_MODE_KEY = booleanPreferencesKey("simulation_mode")
        val IS_PRO_MODE_KEY = booleanPreferencesKey("is_pro_mode")
        val AUX_RELAY_LABEL_KEY = stringPreferencesKey("aux_relay_label")
        val ALARM_SOUND_KEY = booleanPreferencesKey("alarm_sound_enabled")
        val ALARM_HAPTICS_KEY = booleanPreferencesKey("alarm_haptics_enabled")
        val AUTO_FAILOVER_KEY = booleanPreferencesKey("auto_failover_enabled")

        val CAL_TANK_HEIGHT_KEY = floatPreferencesKey("cal_tank_height_cm")
        val CAL_BLIND_SPOT_KEY = floatPreferencesKey("cal_blind_spot_cm")
        val CAL_CAPACITY_KEY = floatPreferencesKey("cal_tank_capacity_liters")
        val CAL_START_PCT_KEY = floatPreferencesKey("cal_auto_fill_start_pct")
        val CAL_STOP_PCT_KEY = floatPreferencesKey("cal_auto_fill_stop_pct")

        // Notification Service Preferences
        val NOTIF_CRITICAL_KEY = booleanPreferencesKey("notif_critical_enabled")
        val NOTIF_LIVE_ACTIVITY_KEY = booleanPreferencesKey("notif_live_activity_enabled")
        val NOTIF_MILESTONES_KEY = booleanPreferencesKey("notif_milestones_enabled")
        val NOTIF_SYSTEM_SYNC_KEY = booleanPreferencesKey("notif_system_sync_enabled")
        val NOTIF_SMART_ADVISOR_KEY = booleanPreferencesKey("notif_smart_advisor_enabled")
        val NOTIF_ALWAYS_ON_MONITOR_KEY = booleanPreferencesKey("notif_always_on_monitor_enabled")
        val NOTIF_QUIET_HOURS_KEY = booleanPreferencesKey("notif_quiet_hours_enabled")
        val NOTIF_QUIET_START_MIN_KEY = intPreferencesKey("notif_quiet_start_minutes")
        val NOTIF_QUIET_END_MIN_KEY = intPreferencesKey("notif_quiet_end_minutes")
        val NOTIF_CRITICAL_OVERRIDE_QUIET_KEY = booleanPreferencesKey("notif_critical_override_quiet")
        val FCM_INSTALL_ID_KEY = stringPreferencesKey("fcm_install_id")

        const val DEFAULT_PORT = 80
        const val DEFAULT_DEVICE_ID = "aquaintel_01"
        const val DEFAULT_ESP32_AUTH_UID = "89HwEBkAIyarurEhK24EQ6AmGU42"
    }

    val appConfig: Flow<AppConfig> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val rawMode = prefs[TRANSPORT_MODE_KEY]
            val legacySim = prefs[SIMULATION_MODE_KEY] ?: false
            val resolvedMode = when {
                rawMode != null -> TransportMode.fromWire(rawMode)
                legacySim -> TransportMode.SIMULATOR
                else -> TransportMode.FIREBASE_CLOUD
            }
            val calibration = TankCalibration(
                tankHeightCm = prefs[CAL_TANK_HEIGHT_KEY] ?: 68f,
                blindSpotCm = prefs[CAL_BLIND_SPOT_KEY] ?: 22f,
                tankCapacityLiters = prefs[CAL_CAPACITY_KEY] ?: 500f,
                autoFillStartPct = prefs[CAL_START_PCT_KEY] ?: 30f,
                autoFillStopPct = prefs[CAL_STOP_PCT_KEY] ?: 95f
            ).sanitized()

            val notifPrefs = NotificationPreferences(
                criticalEnabled = prefs[NOTIF_CRITICAL_KEY] ?: true,
                liveActivityEnabled = prefs[NOTIF_LIVE_ACTIVITY_KEY] ?: true,
                milestonesEnabled = prefs[NOTIF_MILESTONES_KEY] ?: true,
                systemSyncEnabled = prefs[NOTIF_SYSTEM_SYNC_KEY] ?: true,
                smartAdvisorEnabled = prefs[NOTIF_SMART_ADVISOR_KEY] ?: true,
                alwaysOnMonitorEnabled = prefs[NOTIF_ALWAYS_ON_MONITOR_KEY] ?: false,
                quietHoursEnabled = prefs[NOTIF_QUIET_HOURS_KEY] ?: false,
                quietStartMinutes = (prefs[NOTIF_QUIET_START_MIN_KEY] ?: (22 * 60 + 30)).coerceIn(0, 1439),
                quietEndMinutes = (prefs[NOTIF_QUIET_END_MIN_KEY] ?: (6 * 60 + 30)).coerceIn(0, 1439),
                criticalOverridesQuietHours = prefs[NOTIF_CRITICAL_OVERRIDE_QUIET_KEY] ?: true
            )

            AppConfig(
                transportMode = resolvedMode,
                deviceId = (prefs[DEVICE_ID_KEY] ?: DEFAULT_DEVICE_ID).trim().ifEmpty { DEFAULT_DEVICE_ID },
                esp32AuthUid = (prefs[ESP32_AUTH_UID_KEY] ?: DEFAULT_ESP32_AUTH_UID).trim().ifEmpty { DEFAULT_ESP32_AUTH_UID },
                serverIp = (prefs[SERVER_IP_KEY] ?: "192.168.1.105").trim(),
                serverPort = (prefs[SERVER_PORT_KEY] ?: DEFAULT_PORT).coerceIn(1, 65535),
                simulationMode = resolvedMode == TransportMode.SIMULATOR,
                isProMode = prefs[IS_PRO_MODE_KEY] ?: false,
                auxRelayLabel = (prefs[AUX_RELAY_LABEL_KEY] ?: "Aux / Spare").trim().ifEmpty { "Aux / Spare" },
                alarmSoundEnabled = prefs[ALARM_SOUND_KEY] ?: true,
                alarmHapticsEnabled = prefs[ALARM_HAPTICS_KEY] ?: true,
                autoFailoverEnabled = prefs[AUTO_FAILOVER_KEY] ?: true,
                calibration = calibration,
                notifications = notifPrefs,
                fcmInstallId = (prefs[FCM_INSTALL_ID_KEY] ?: "").trim()
            )
        }

    suspend fun getOrCreateFcmInstallId(): String {
        var resolved = ""
        runCatching {
            context.dataStore.edit { prefs ->
                val existing = prefs[FCM_INSTALL_ID_KEY]?.trim().orEmpty()
                if (existing.isNotEmpty()) {
                    resolved = existing
                } else {
                    val fresh = "android_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                    prefs[FCM_INSTALL_ID_KEY] = fresh
                    resolved = fresh
                }
            }
        }
        return resolved.ifEmpty { "android_default" }
    }

    suspend fun updateProMode(enabled: Boolean) {
        runCatching { context.dataStore.edit { it[IS_PRO_MODE_KEY] = enabled } }
    }

    suspend fun updateTransportMode(mode: TransportMode) {
        runCatching {
            context.dataStore.edit {
                it[TRANSPORT_MODE_KEY] = mode.wireName
                it[SIMULATION_MODE_KEY] = (mode == TransportMode.SIMULATOR)
            }
        }
    }

    suspend fun updateDeviceId(deviceId: String) {
        val clean = deviceId.trim().ifEmpty { DEFAULT_DEVICE_ID }
        runCatching { context.dataStore.edit { it[DEVICE_ID_KEY] = clean } }
    }

    suspend fun updateEsp32AuthUid(uid: String) {
        runCatching { context.dataStore.edit { it[ESP32_AUTH_UID_KEY] = uid.trim() } }
    }

    suspend fun updateServerEndpoint(ip: String, port: Int) {
        runCatching {
            context.dataStore.edit {
                it[SERVER_IP_KEY] = ip.trim()
                it[SERVER_PORT_KEY] = port.coerceIn(1, 65535)
            }
        }
    }

    suspend fun updateAuxRelayLabel(label: String) {
        val clean = label.trim().take(24).ifEmpty { "Aux / Spare" }
        runCatching { context.dataStore.edit { it[AUX_RELAY_LABEL_KEY] = clean } }
    }

    suspend fun updateAlarmPreferences(soundEnabled: Boolean, hapticsEnabled: Boolean) {
        runCatching {
            context.dataStore.edit {
                it[ALARM_SOUND_KEY] = soundEnabled
                it[ALARM_HAPTICS_KEY] = hapticsEnabled
            }
        }
    }

    suspend fun updateAutoFailover(enabled: Boolean) {
        runCatching { context.dataStore.edit { it[AUTO_FAILOVER_KEY] = enabled } }
    }

    suspend fun updateCalibration(calibration: TankCalibration) {
        val safe = calibration.sanitized()
        runCatching {
            context.dataStore.edit {
                it[CAL_TANK_HEIGHT_KEY] = safe.tankHeightCm
                it[CAL_BLIND_SPOT_KEY] = safe.blindSpotCm
                it[CAL_CAPACITY_KEY] = safe.tankCapacityLiters
                it[CAL_START_PCT_KEY] = safe.autoFillStartPct
                it[CAL_STOP_PCT_KEY] = safe.autoFillStopPct
            }
        }
    }

    suspend fun updateNotificationPreferences(prefs: NotificationPreferences) {
        runCatching {
            context.dataStore.edit {
                it[NOTIF_CRITICAL_KEY] = prefs.criticalEnabled
                it[NOTIF_LIVE_ACTIVITY_KEY] = prefs.liveActivityEnabled
                it[NOTIF_MILESTONES_KEY] = prefs.milestonesEnabled
                it[NOTIF_SYSTEM_SYNC_KEY] = prefs.systemSyncEnabled
                it[NOTIF_SMART_ADVISOR_KEY] = prefs.smartAdvisorEnabled
                it[NOTIF_ALWAYS_ON_MONITOR_KEY] = prefs.alwaysOnMonitorEnabled
                it[NOTIF_QUIET_HOURS_KEY] = prefs.quietHoursEnabled
                it[NOTIF_QUIET_START_MIN_KEY] = prefs.quietStartMinutes.coerceIn(0, 1439)
                it[NOTIF_QUIET_END_MIN_KEY] = prefs.quietEndMinutes.coerceIn(0, 1439)
                it[NOTIF_CRITICAL_OVERRIDE_QUIET_KEY] = prefs.criticalOverridesQuietHours
            }
        }
    }
}
