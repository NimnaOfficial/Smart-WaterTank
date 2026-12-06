package com.example.data.preferences

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore by preferencesDataStore(name = "aqua_settings")

@Immutable
data class AppConfig(
    val serverIp: String = "192.168.1.100",
    val serverPort: Int = 8765,
    val simulationMode: Boolean = false,
    val useFiveProbes: Boolean = false
)

class AppPreferencesRepository(private val context: Context) {

    companion object {
        val SERVER_IP_KEY = stringPreferencesKey("server_ip")
        val SERVER_PORT_KEY = intPreferencesKey("server_port")
        val SIMULATION_MODE_KEY = booleanPreferencesKey("simulation_mode")
        val USE_FIVE_PROBES_KEY = booleanPreferencesKey("use_five_probes")
        const val DEFAULT_PORT = 8765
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
            AppConfig(
                serverIp = prefs[SERVER_IP_KEY] ?: "192.168.1.100",
                serverPort = (prefs[SERVER_PORT_KEY] ?: DEFAULT_PORT).coerceIn(1, 65535),
                simulationMode = prefs[SIMULATION_MODE_KEY] ?: false,
                useFiveProbes = prefs[USE_FIVE_PROBES_KEY] ?: false
            )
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
        try {
            context.dataStore.edit { it[SIMULATION_MODE_KEY] = enabled }
        } catch (_: IOException) {
            // Silently fail — preference will use default next read
        }
    }

    suspend fun updateUseFiveProbes(enabled: Boolean) {
        try {
            context.dataStore.edit { it[USE_FIVE_PROBES_KEY] = enabled }
        } catch (_: IOException) {
            // Silently fail — preference will use default next read
        }
    }
}
