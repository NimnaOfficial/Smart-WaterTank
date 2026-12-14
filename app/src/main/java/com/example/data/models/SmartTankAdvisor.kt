package com.example.data.models

import androidx.compose.runtime.Immutable
import com.example.network.ConnectionState
import kotlin.math.ceil

enum class SmartAdvisorTone {
    HEALTHY,
    ACTIVE,
    ATTENTION,
    CRITICAL
}

enum class SmartQuickAction(val label: String) {
    START_FILL("Start Fill"),
    EMERGENCY_STOP("Emergency Stop"),
    RESUME_AUTO("Resume Auto"),
    RESET_FAULT("Reset Fault"),
    RECONNECT("Reconnect Now"),
    GOOGLE_SIGN_IN("Sign In to Cloud"),
    START_BENCH_SIM("Try Bench Simulator")
}

@Immutable
data class SmartAdvisorState(
    val tone: SmartAdvisorTone = SmartAdvisorTone.HEALTHY,
    val statusPill: String = "STANDBY",
    val headline: String = "Monitoring Water Tank",
    val explanation: String = "AJ-SR04T ultrasonic sensor and safety interlocks are active.",
    val etaLabel: String? = null,
    val primaryAction: SmartQuickAction? = null,
    val secondaryAction: SmartQuickAction? = null
)

object SmartTankAdvisor {

    fun estimateMinutesRemaining(
        levelPercent: Float,
        flowRateLpm: Float,
        calibration: TankCalibration,
        isFilling: Boolean,
        isDraining: Boolean
    ): Int? {
        if (flowRateLpm < 0.25f) return null
        val cap = calibration.tankCapacityLiters.coerceAtLeast(10f)
        return when {
            isFilling && levelPercent < calibration.autoFillStopPct -> {
                val targetLiters = (calibration.autoFillStopPct / 100f) * cap
                val currentLiters = (levelPercent.coerceIn(0f, 100f) / 100f) * cap
                val remaining = (targetLiters - currentLiters).coerceAtLeast(0f)
                ceil(remaining / flowRateLpm).toInt().coerceAtLeast(1)
            }
            isDraining && levelPercent > 5f -> {
                val currentLiters = (levelPercent.coerceIn(0f, 100f) / 100f) * cap
                ceil(currentLiters / flowRateLpm).toInt().coerceAtLeast(1)
            }
            else -> null
        }
    }

    fun evaluate(
        telemetry: TelemetryData,
        calibration: TankCalibration,
        watchdog: WatchdogState,
        connectionState: ConnectionState,
        transportMode: TransportMode,
        cloudAuthRequired: Boolean,
        activeLink: ActiveLinkSource,
        activeMacroStatus: String? = null
    ): SmartAdvisorState {
        if (activeMacroStatus != null) {
            return SmartAdvisorState(
                tone = SmartAdvisorTone.ACTIVE,
                statusPill = "SYNCING",
                headline = activeMacroStatus,
                explanation = "Waiting for ESP32 hardware confirmation before continuing.",
                primaryAction = SmartQuickAction.EMERGENCY_STOP
            )
        }

        if (cloudAuthRequired && activeLink != ActiveLinkSource.LOCAL_LAN) {
            return SmartAdvisorState(
                tone = SmartAdvisorTone.ATTENTION,
                statusPill = "SIGN-IN REQUIRED",
                headline = "Connect Cloud SCADA",
                explanation = "Sign in with Email & Password or Google to sync your ESP32 over Firebase Cloud, or launch Bench Simulator offline.",
                primaryAction = SmartQuickAction.GOOGLE_SIGN_IN,
                secondaryAction = SmartQuickAction.START_BENCH_SIM
            )
        }

        if (watchdog.isOffline) {
            val staleText = if (watchdog.staleSeconds > 0L) {
                "Last packet ${watchdog.staleSeconds}s ago."
            } else {
                "Waiting for ESP32 heartbeat."
            }
            return SmartAdvisorState(
                tone = SmartAdvisorTone.CRITICAL,
                statusPill = "OFFLINE SAFE",
                headline = "Hardware Offline",
                explanation = "$staleText Last-known readings are preserved and actuator switches are locked.",
                primaryAction = SmartQuickAction.RECONNECT,
                secondaryAction = if (transportMode != TransportMode.SIMULATOR) SmartQuickAction.START_BENCH_SIM else null
            )
        }

        val fault = telemetry.effectiveFault(calibration)
        if (fault.active) {
            return SmartAdvisorState(
                tone = SmartAdvisorTone.CRITICAL,
                statusPill = fault.code.wireName.replace('_', ' '),
                headline = fault.code.title,
                explanation = fault.displayMessage(),
                primaryAction = SmartQuickAction.RESET_FAULT,
                secondaryAction = SmartQuickAction.EMERGENCY_STOP
            )
        }

        val isFilling = telemetry.fsmState == FsmState.FILLING || telemetry.relays.pump
        val isDraining = telemetry.fsmState == FsmState.DRAINING || (telemetry.relays.outValve && !telemetry.relays.pump)
        val etaMin = estimateMinutesRemaining(
            levelPercent = telemetry.levelPercent,
            flowRateLpm = telemetry.flowRateLpm,
            calibration = calibration,
            isFilling = isFilling,
            isDraining = isDraining
        )
        val etaText = etaMin?.let {
            if (isFilling) "~$it min to ${calibration.autoFillStopPct.toInt()}% full"
            else "~$it min reserve at current draw"
        }

        if (telemetry.mode == SystemMode.MANUAL) {
            return SmartAdvisorState(
                tone = SmartAdvisorTone.ATTENTION,
                statusPill = "MANUAL OVERRIDE",
                headline = if (telemetry.relays.pump) {
                    "Manual Fill • ${"%.1f".format(telemetry.flowRateLpm)} L/min"
                } else {
                    "Manual Control Active"
                },
                explanation = "Auto-fill automation is paused. Return to Auto mode when finished.",
                etaLabel = etaText,
                primaryAction = SmartQuickAction.RESUME_AUTO,
                secondaryAction = SmartQuickAction.EMERGENCY_STOP
            )
        }

        if (isFilling) {
            return SmartAdvisorState(
                tone = SmartAdvisorTone.ACTIVE,
                statusPill = "FILLING",
                headline = "Filling Tank • ${"%.1f".format(telemetry.flowRateLpm)} L/min",
                explanation = "AJ-SR04T ultrasonic level rising smoothly; auto-cutoff armed at ${calibration.autoFillStopPct.toInt()}%.",
                etaLabel = etaText,
                primaryAction = SmartQuickAction.EMERGENCY_STOP
            )
        }

        if (telemetry.fsmState == FsmState.FULL || telemetry.levelPercent >= calibration.autoFillStopPct) {
            return SmartAdvisorState(
                tone = SmartAdvisorTone.HEALTHY,
                statusPill = "TANK FULL",
                headline = "Tank Full • ${telemetry.volumeLiters.toInt()} L Ready",
                explanation = "Inlet valve and 12V pump are off. Automatic refill will start below ${calibration.autoFillStartPct.toInt()}%.",
                primaryAction = null
            )
        }

        if (isDraining) {
            return SmartAdvisorState(
                tone = SmartAdvisorTone.ACTIVE,
                statusPill = "DRAINING",
                headline = "Water In Use • ${"%.1f".format(telemetry.flowRateLpm)} L/min",
                explanation = "Outlet valve active. Auto-fill will engage automatically at ${calibration.autoFillStartPct.toInt()}%.",
                etaLabel = etaText,
                primaryAction = if (telemetry.levelPercent < 95f) SmartQuickAction.START_FILL else null
            )
        }

        return SmartAdvisorState(
            tone = SmartAdvisorTone.HEALTHY,
            statusPill = if (connectionState == ConnectionState.CONNECTED) "AUTO READY" else "STANDBY",
            headline = "Tank Healthy • ${"%.1f".format(telemetry.levelPercent)}%",
            explanation = "${telemetry.volumeLiters.toInt()} L of ${calibration.tankCapacityLiters.toInt()} L available. Auto-fill starts at ${calibration.autoFillStartPct.toInt()}%.",
            primaryAction = if (telemetry.levelPercent < calibration.autoFillStopPct) SmartQuickAction.START_FILL else null
        )
    }

    fun humanizeLogMessage(raw: String): String {
        return when {
            raw.contains("DRY_RUN_FAULT", ignoreCase = true) ->
                "Pump paused automatically because water flow dropped below 0.2 L/min."
            raw.contains("ULTRASONIC_BLIND_SPOT", ignoreCase = true) ->
                "Water got too close to the ultrasonic sensor (< 22 cm) — overflow guard engaged."
            raw.contains("ULTRASONIC_TIMEOUT", ignoreCase = true) ->
                "Ultrasonic sensor echo lost — please check the tank probe cable."
            raw.contains("OVERFLOW_RISK", ignoreCase = true) ->
                "Tank exceeded 98% — pump blocked to prevent overflow."
            raw.contains("EMERGENCY_STOP", ignoreCase = true) || raw.contains("STOP ALL", ignoreCase = true) ->
                "Emergency Stop triggered — all valves and pump switched OFF."
            raw.contains("LOCAL LAN", ignoreCase = true) && raw.contains("failover", ignoreCase = true) ->
                "Switched automatically to Local Wi-Fi backup while Cloud was unreachable."
            raw.contains("CLOUD SYNC", ignoreCase = true) && raw.contains("restored", ignoreCase = true) ->
                "Cloud Sync reconnected automatically."
            raw.contains("CALIBRATION", ignoreCase = true) ->
                "Tank height and ultrasonic calibration updated and synced."
            else -> raw
        }
    }
}
