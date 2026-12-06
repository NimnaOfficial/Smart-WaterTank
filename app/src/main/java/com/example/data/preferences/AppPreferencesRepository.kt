package com.example.data.preferences

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.models.TransportMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore by preferencesDataStore(name = "aqua_settings")

@Immutable
data class AppConfig(
    val transportMode: TransportMode = TransportMode.FIREBASE_CLOUD,
    val deviceId: String = "aquaintel_01",
    val esp32AuthUid: String = "",
    val serverIp: String = "192.168.1.100",
    val serverPort: Int = 8765,
    val simulationMode: Boolean = false,
    val useFiveProbes: Boolean = false,
    val isProMode: Boolean = false
)

class AppPreferencesRepository(private val context: Context) {

    companion object {
        val TRANSPORT_MODE_KEY = stringPreferencesKey("transport_mode")
        val DEVICE_ID_KEY = stringPreferencesKey("device_id")
        val ESP32_AUTH_UID_KEY = stringPreferencesKey("esp32_auth_uid")
        val SERVER_IP_KEY = stringPreferencesKey("server_ip")
        val SERVER_PORT_KEY = intPreferencesKey("server_port")
        val SIMULATION_MODE_KEY = booleanPreferencesKey("simulation_mode")
        val USE_FIVE_PROBES_KEY = booleanPreferencesKey("use_five_probes")
        val IS_PRO_MODE_KEY = booleanPreferencesKey("is_pro_mode")
        const val DEFAULT_PORT = 8765
        const val DEFAULT_DEVICE_ID = "aquaintel_01"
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
            AppConfig(
                transportMode = resolvedMode,
                deviceId = (prefs[DEVICE_ID_KEY] ?: DEFAULT_DEVICE_ID).trim().ifEmpty { DEFAULT_DEVICE_ID },
                esp32AuthUid = (prefs[ESP32_AUTH_UID_KEY] ?: "").trim(),
                serverIp = prefs[SERVER_IP_KEY] ?: "192.168.1.100",
                serverPort = (prefs[SERVER_PORT_KEY] ?: DEFAULT_PORT).coerceIn(1, 65535),
                simulationMode = resolvedMode == TransportMode.SIMULATOR,
                useFiveProbes = prefs[USE_FIVE_PROBES_KEY] ?: false,
                isProMode = prefs[IS_PRO_MODE_KEY] ?: false
            )
        }

    suspend fun updateProMode(enabled: Boolean) {
        try {
            context.dataStore.edit { it[IS_PRO_MODE_KEY] = enabled }
        } catch (_: IOException) {
            // Silently fail
        }
    }

    suspend fun updateTransportMode(mode: TransportMode) {
        try {
            context.dataStore.edit {
                it[TRANSPORT_MODE_KEY] = mode.wireName
                it[SIMULATION_MODE_KEY] = (mode == TransportMode.SIMULATOR)
            }
        } catch (_: IOException) {
            // Silently fail — preference will use default next read
        }
    }

    suspend fun updateDeviceId(deviceId: String) {
        val clean = deviceId.trim().ifEmpty { DEFAULT_DEVICE_ID }
        try {
            context.dataStore.edit {
                it[DEVICE_ID_KEY] = clean
            }
        } catch (_: IOException) {
            // Silently fail
        }
    }

    suspend fun updateEsp32AuthUid(uid: String) {
        try {
            context.dataStore.edit {
                it[ESP32_AUTH_UID_KEY] = uid.trim()
            }
        } catch (_: IOException) {
            // Silently fail
        }
    }

    suspend fun updateServerEndpoint(ip: String, port: Int) {
        try {
            context.dataStore.edit {
                it[SERVER_IP_KEY] = ip
                it[SERVER_PORT_KEY] = port.coerceIn(1, 65535)
            }
        } catch (_: IOException) {
            // Silently fail — preference will use default next read
        }
    }

    suspend fun updateSimulationMode(enabled: Boolean) {
        updateTransportMode(if (enabled) TransportMode.SIMULATOR else TransportMode.FIREBASE_CLOUD)
    }

    suspend fun updateUseFiveProbes(enabled: Boolean) {
        try {
            context.dataStore.edit { it[USE_FIVE_PROBES_KEY] = enabled }
        } catch (_: IOException) {
            // Silently fail — preference will use default next read
        }
    }
}
