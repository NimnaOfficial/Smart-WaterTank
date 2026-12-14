package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.data.local.AquaDatabase
import com.example.data.models.RelayStates
import com.example.data.models.ScadaCommandPayload
import com.example.data.models.SystemMode
import com.example.data.models.TransportMode
import com.example.data.preferences.AppPreferencesRepository
import com.example.network.AquaFirebaseClient
import com.example.network.AquaWebSocketClient
import com.example.network.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Handles interactive lockscreen and notification shade quick actions:
 * - EMERGENCY_STOP / STOP_FILL: dispatches emergencyStop = true & updates shade immediately
 * - MUTE_ALARM: silences headless mobile alarm & acknowledges active critical alerts
 * - RESET_FAULT: dispatches resetFault = true to active Cloud/LAN transport
 */
class AquaNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val rawAction = intent.getStringExtra(AquaNotificationBus.EXTRA_ACTION_TYPE) ?: return
        val actionType = runCatching { ShadeActionType.valueOf(rawAction) }.getOrNull() ?: return
        val appContext = context.applicationContext
        val notifManager = AquaNotificationManager(appContext)

        Log.d(TAG, "Received shade quick action: $actionType")

        // Notify active in-process ViewModel immediately if running
        val deliveredInProcess = AquaNotificationBus.emitShadeAction(actionType)

        if (actionType == ShadeActionType.EMERGENCY_STOP || actionType == ShadeActionType.STOP_FILL) {
            notifManager.updateCriticalToEmergencyStopPending()
            notifManager.dismissLiveActivity()
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (actionType) {
                    ShadeActionType.MUTE_ALARM -> {
                        AquaDatabase.getDatabase(appContext)
                            .notificationDao()
                            .acknowledgeAllActiveCritical()
                    }

                    ShadeActionType.EMERGENCY_STOP,
                    ShadeActionType.STOP_FILL,
                    ShadeActionType.RESET_FAULT -> {
                        // When app is killed/backgrounded (no active ViewModel collector), dispatch directly
                        if (!deliveredInProcess || !AquaNotificationBus.isAppInForeground) {
                            dispatchBackgroundHardwareCommand(appContext, actionType)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed handling shade action $actionType: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun dispatchBackgroundHardwareCommand(
        context: Context,
        actionType: ShadeActionType
    ) {
        val cfg = AppPreferencesRepository(context).appConfig.first()
        val isReset = actionType == ShadeActionType.RESET_FAULT
        val payload = ScadaCommandPayload(
            cmdId = UUID.randomUUID().toString(),
            mode = if (isReset) SystemMode.AUTO else SystemMode.MANUAL,
            relays = RelayStates(false, false, false, false),
            emergencyStop = !isReset,
            resetFault = isReset,
            calibration = cfg.calibration.sanitized()
        )

        var cloudSent = false
        if (cfg.transportMode == TransportMode.FIREBASE_CLOUD) {
            val fb = runCatching { AquaFirebaseClient(context) }.getOrNull()
            if (fb != null) {
                cloudSent = fb.sendBackgroundCommandPayload(cfg.deviceId, payload)
                fb.destroy()
            }
        }

        if (!cloudSent && cfg.serverIp.isNotBlank() && cfg.transportMode != TransportMode.SIMULATOR) {
            val ws = AquaWebSocketClient()
            try {
                ws.connect(cfg.serverIp, cfg.serverPort)
                val connected = withTimeoutOrNull(2_500L) {
                    ws.connectionState.first { it == ConnectionState.CONNECTED }
                } != null
                if (connected) {
                    ws.sendCommandPayload(payload)
                    delay(350L)
                } else {
                    Log.w(TAG, "LAN WebSocket fallback timed out connecting to ${cfg.serverIp}:${cfg.serverPort}")
                }
            } finally {
                ws.destroy()
            }
        }
    }

    companion object {
        private const val TAG = "AquaNotifReceiver"
    }
}
