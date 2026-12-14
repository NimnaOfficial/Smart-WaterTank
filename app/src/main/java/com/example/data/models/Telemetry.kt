package com.example.data.models

import android.util.Log
import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

private const val TAG_TELEMETRY = "AquaTelemetry"

enum class TransportMode(
    val wireName: String,
    val shortLabel: String
) {
    FIREBASE_CLOUD("FIREBASE_CLOUD", "Cloud Sync"),
    LOCAL_WEBSOCKET("LOCAL_WEBSOCKET", "Local LAN"),
    SIMULATOR("SIMULATOR", "Bench Sim");

    companion object {
        fun fromWire(raw: String?): TransportMode {
            if (raw.isNullOrBlank()) return FIREBASE_CLOUD
            return entries.firstOrNull { it.wireName.equals(raw.trim(), ignoreCase = true) }
                ?: FIREBASE_CLOUD
        }
    }
}

enum class ActiveLinkSource(val badgeLabel: String) {
    CLOUD_SYNC("CLOUD SYNC"),
    LOCAL_LAN("LOCAL LAN"),
    SIMULATOR("BENCH SIM"),
    OFFLINE("OFFLINE")
}

enum class SystemMode(
    val wireName: String,
    val label: String
) {
    AUTO("AUTO", "Auto"),
    MANUAL("MANUAL", "Manual"),
    SAFE_LOCK("SAFE_LOCK", "Safe Lock");

    companion object {
        fun fromWire(raw: String?): SystemMode {
            if (raw.isNullOrBlank()) return AUTO
            val normalized = raw.trim().uppercase()
            return entries.firstOrNull { it.wireName == normalized } ?: AUTO
        }
    }
}

enum class FsmState(
    val wireName: String,
    val shortLabel: String,
    val description: String
) {
    IDLE("IDLE", "IDLE", "Tank monitoring in automatic standby"),
    FILLING("FILLING", "FILLING", "Inlet valve and 12V pump actively filling tank"),
    DRAINING("DRAINING", "DRAINING", "Outlet distribution active"),
    FULL("FULL", "FULL", "Tank reached target stop threshold"),
    FAULT("FAULT", "FAULT", "Safety interlock tripped — operator attention required"),
    OFFLINE("OFFLINE", "OFFLINE", "Hardware link lost — controls locked in safe state");

    companion object {
        fun fromWire(raw: String?): FsmState {
            if (raw.isNullOrBlank()) return IDLE
            val normalized = raw.trim().uppercase().removePrefix("STATE_")
            return entries.firstOrNull { it.wireName == normalized } ?: run {
                runCatching { Log.w(TAG_TELEMETRY, "Unknown fsmState '$raw' -> IDLE") }
                IDLE
            }
        }
    }
}

enum class FaultCode(
    val wireName: String,
    val title: String,
    val defaultMessage: String
) {
    NONE("NONE", "System Nominal", ""),
    DRY_RUN_FAULT(
        "DRY_RUN_FAULT",
        "Dry-Run Pump Lockout",
        "Pump (IN3) ran with flow < 0.2 L/min for over 5 seconds. Inspect supply before resetting."
    ),
    ULTRASONIC_BLIND_SPOT(
        "ULTRASONIC_BLIND_SPOT",
        "Ultrasonic Blind-Spot Alert",
        "Water surface entered the < 22 cm AJ-SR04T blind zone — high overflow danger."
    ),
    ULTRASONIC_TIMEOUT(
        "ULTRASONIC_TIMEOUT",
        "Ultrasonic Echo Timeout",
        "AJ-SR04T returned 0 cm or invalid echo. Check waterproof probe wiring and clearance."
    ),
    OVERFLOW_RISK(
        "OVERFLOW_RISK",
        "Overflow Risk Detected",
        "Tank exceeded safe high-water limit (>= 98%). Pump has been locked out."
    );

    companion object {
        fun fromWire(raw: String?): FaultCode {
            if (raw.isNullOrBlank()) return NONE
            val normalized = raw.trim().uppercase()
            return entries.firstOrNull { it.wireName == normalized } ?: NONE
        }
    }
}

enum class RelayChannel(
    val id: String,
    val gpioLabel: String,
    val channelLabel: String,
    val defaultTitle: String
) {
    IN_VALVE("inValve", "GPIO 26", "IN1", "Inlet Valve"),
    OUT_VALVE("outValve", "GPIO 27", "IN2", "Outlet Valve"),
    PUMP("pump", "GPIO 4", "IN3", "12V Water Pump"),
    AUX("aux", "GPIO 15", "IN4", "Aux / Spare Relay")
}

enum class PendingControlKey {
    MODE_AUTO,
    MODE_MANUAL,
    IN_VALVE,
    OUT_VALVE,
    PUMP,
    AUX,
    EMERGENCY_STOP,
    RESET_FAULT,
    CALIBRATION
}

@Immutable
data class RelayStates(
    val inValve: Boolean = false,  // GPIO 26 (IN1)
    val outValve: Boolean = false, // GPIO 27 (IN2)
    val pump: Boolean = false,     // GPIO 4  (IN3)
    val aux: Boolean = false       // GPIO 15 (IN4)
) {
    fun isOn(channel: RelayChannel): Boolean = when (channel) {
        RelayChannel.IN_VALVE -> inValve
        RelayChannel.OUT_VALVE -> outValve
        RelayChannel.PUMP -> pump
        RelayChannel.AUX -> aux
    }

    fun withChannel(channel: RelayChannel, enabled: Boolean): RelayStates = when (channel) {
        RelayChannel.IN_VALVE -> copy(inValve = enabled)
        RelayChannel.OUT_VALVE -> copy(outValve = enabled)
        RelayChannel.PUMP -> copy(pump = enabled)
        RelayChannel.AUX -> copy(aux = enabled)
    }

    fun allOff(): RelayStates = RelayStates(false, false, false, false)

    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "inValve" to inValve,
        "outValve" to outValve,
        "pump" to pump,
        "aux" to aux
    )
}

@Immutable
data class FaultStatus(
    val active: Boolean = false,
    val code: FaultCode = FaultCode.NONE,
    val message: String = ""
) {
    fun displayMessage(): String = message.ifBlank { code.defaultMessage }

    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "active" to active,
        "code" to code.wireName,
        "message" to message.take(200)
    )
}

@Immutable
data class SystemTelemetry(
    val rssiDbm: Int = -60,
    val uptimeSec: Long = 0L,
    val core0LoadPct: Int = 0,
    val core1LoadPct: Int = 0,
    val localIp: String = "",
    val oledOnline: Boolean = true,
    val timestamp: Long = 0L
) {
    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "rssiDbm" to rssiDbm.coerceIn(-120, 0),
        "uptimeSec" to uptimeSec.coerceAtLeast(0L),
        "core0LoadPct" to core0LoadPct.coerceIn(0, 100),
        "core1LoadPct" to core1LoadPct.coerceIn(0, 100),
        "localIp" to localIp.take(64),
        "oledOnline" to oledOnline,
        "timestamp" to timestamp.coerceAtLeast(0L)
    )
}

@Immutable
data class TankCalibration(
    val tankHeightCm: Float = 68f,
    val blindSpotCm: Float = 22f,
    val tankCapacityLiters: Float = 500f,
    val autoFillStartPct: Float = 30f,
    val autoFillStopPct: Float = 95f
) {
    val usableColumnCm: Float
        get() = (tankHeightCm - blindSpotCm).coerceAtLeast(1f)

    fun validate(): String? {
        if (tankHeightCm < 25f || tankHeightCm > 1000f) return "Tank height must be 25–1000 cm"
        if (blindSpotCm < 10f || blindSpotCm > 100f) return "Blind spot must be 10–100 cm"
        if (tankHeightCm <= blindSpotCm) return "Tank height must exceed ultrasonic blind spot"
        if (tankCapacityLiters < 10f || tankCapacityLiters > 100000f) return "Capacity must be 10–100,000 L"
        if (autoFillStartPct < 5f || autoFillStartPct > 90f) return "Auto-fill start must be 5%–90%"
        if (autoFillStopPct < 20f || autoFillStopPct > 99f) return "Auto-fill stop must be 20%–99%"
        if (autoFillStartPct >= autoFillStopPct) return "Auto-fill start % must be below stop %"
        return null
    }

    fun sanitized(): TankCalibration {
        val h = tankHeightCm.coerceIn(25f, 1000f)
        val b = blindSpotCm.coerceIn(10f, (h - 5f).coerceAtLeast(10f).coerceAtMost(100f))
        val cap = tankCapacityLiters.coerceIn(10f, 100000f)
        val stop = autoFillStopPct.coerceIn(20f, 99f)
        val start = autoFillStartPct.coerceIn(5f, (stop - 5f).coerceAtLeast(5f).coerceAtMost(90f))
        return TankCalibration(h, b, cap, start, stop)
    }

    fun computeWaterDepthCm(distanceCm: Float): Float {
        if (distanceCm <= 0f) return 0f
        return (tankHeightCm - distanceCm).coerceIn(0f, tankHeightCm)
    }

    fun computeLevelPercent(distanceCm: Float): Float {
        if (distanceCm <= 0f) return 0f
        val depth = (tankHeightCm - distanceCm).coerceIn(0f, usableColumnCm)
        return ((depth / usableColumnCm) * 100f).coerceIn(0f, 100f)
    }

    fun computeDistanceForLevel(levelPct: Float): Float {
        val clamped = levelPct.coerceIn(0f, 100f)
        val depth = (clamped / 100f) * usableColumnCm
        return (tankHeightCm - depth).coerceIn(blindSpotCm, tankHeightCm)
    }

    fun computeVolumeLiters(levelPct: Float): Float {
        return ((levelPct.coerceIn(0f, 100f) / 100f) * tankCapacityLiters)
    }

    fun toFirestoreMap(): Map<String, Any> {
        val safe = sanitized()
        return mapOf(
            "tankHeightCm" to safe.tankHeightCm.toDouble(),
            "blindSpotCm" to safe.blindSpotCm.toDouble(),
            "tankCapacityLiters" to safe.tankCapacityLiters.toDouble(),
            "autoFillStartPct" to safe.autoFillStartPct.toDouble(),
            "autoFillStopPct" to safe.autoFillStopPct.toDouble()
        )
    }
}

@Immutable
data class ScadaCommandPayload(
    val cmdId: String,
    val mode: SystemMode, // AUTO or MANUAL
    val relays: RelayStates,
    val emergencyStop: Boolean = false,
    val resetFault: Boolean = false,
    val calibration: TankCalibration = TankCalibration()
)

@Immutable
data class VirtualLedStatus(
    val linkActive: Boolean = false,
    val isLocalLan: Boolean = false,
    val activeFill: Boolean = false,
    val faultActive: Boolean = false
)

@Immutable
data class TelemetryData(
    val levelPercent: Float = 0f,
    val smoothedLevelPercent: Float = 0f,
    val distanceCm: Float = 0f,
    val waterDepthCm: Float = 0f,
    val volumeLiters: Float = 0f,
    val flowRateLpm: Float = 0f,
    val sessionLiters: Float = 0f,
    val dailyTotalLiters: Float = 0f,
    val mode: SystemMode = SystemMode.AUTO,
    val fsmState: FsmState = FsmState.IDLE,
    val relays: RelayStates = RelayStates(),
    val faults: FaultStatus = FaultStatus(),
    val system: SystemTelemetry = SystemTelemetry(),
    val dryRunElapsedSec: Int = 0
) {
    val isManualMode: Boolean
        get() = mode == SystemMode.MANUAL

    val isSafeLock: Boolean
        get() = mode == SystemMode.SAFE_LOCK

    fun effectiveFault(calibration: TankCalibration): FaultStatus {
        if (faults.active && faults.code != FaultCode.NONE) return faults
        if (fsmState == FsmState.FAULT) {
            return FaultStatus(
                active = true,
                code = if (faults.code != FaultCode.NONE) faults.code else FaultCode.DRY_RUN_FAULT,
                message = faults.displayMessage().ifBlank { "Controller fault active" }
            )
        }
        if (system.timestamp > 0L && distanceCm <= 0f) {
            return FaultStatus(
                active = true,
                code = FaultCode.ULTRASONIC_TIMEOUT,
                message = FaultCode.ULTRASONIC_TIMEOUT.defaultMessage
            )
        }
        if (distanceCm > 0f && distanceCm < calibration.blindSpotCm) {
            return FaultStatus(
                active = true,
                code = FaultCode.ULTRASONIC_BLIND_SPOT,
                message = "Water ${"%.1f".format(distanceCm)} cm from AJ-SR04T probe (< ${calibration.blindSpotCm.toInt()} cm blind zone)."
            )
        }
        if (levelPercent >= 98f && relays.pump) {
            return FaultStatus(
                active = true,
                code = FaultCode.OVERFLOW_RISK,
                message = FaultCode.OVERFLOW_RISK.defaultMessage
            )
        }
        return FaultStatus(active = false, code = FaultCode.NONE, message = "")
    }

    fun virtualLeds(
        isOffline: Boolean,
        activeLink: ActiveLinkSource,
        calibration: TankCalibration
    ): VirtualLedStatus {
        val fault = effectiveFault(calibration)
        return VirtualLedStatus(
            linkActive = !isOffline && activeLink != ActiveLinkSource.OFFLINE,
            isLocalLan = activeLink == ActiveLinkSource.LOCAL_LAN,
            activeFill = !isOffline && (fsmState == FsmState.FILLING || relays.pump),
            faultActive = isOffline || fault.active
        )
    }
}

sealed class CommandGuardResult {
    data object Allowed : CommandGuardResult()
    data class Blocked(
        val toastMessage: String,
        val logMessage: String? = null,
        val logType: String = "WARNING"
    ) : CommandGuardResult()
}

object ScadaSafetyEngine {

    const val DRY_RUN_FLOW_THRESHOLD_LPM = 0.2f
    const val DRY_RUN_TRIP_SECONDS = 5
    const val OVERFLOW_PUMP_BLOCK_PCT = 98f
    const val AUTO_OUTLET_CUTOFF_PCT = 15f
    const val AUTO_OUTLET_REOPEN_PCT = 20f
    const val CLOUD_ACK_TIMEOUT_MS = 6_500L
    const val LAN_ACK_TIMEOUT_MS = 3_500L
    const val CLOUD_WATCHDOG_MS = 15_000L
    const val LAN_WATCHDOG_MS = 10_000L
    const val CLOUD_CONNECT_FAILOVER_GRACE_MS = 12_000L

    fun ackTimeoutMsFor(transportMode: TransportMode, activeLink: ActiveLinkSource): Long {
        return if (transportMode == TransportMode.LOCAL_WEBSOCKET || activeLink == ActiveLinkSource.LOCAL_LAN) {
            LAN_ACK_TIMEOUT_MS
        } else {
            CLOUD_ACK_TIMEOUT_MS
        }
    }

    fun watchdogTimeoutMsFor(transportMode: TransportMode, activeLink: ActiveLinkSource): Long {
        return if (transportMode == TransportMode.LOCAL_WEBSOCKET || activeLink == ActiveLinkSource.LOCAL_LAN) {
            LAN_WATCHDOG_MS
        } else {
            CLOUD_WATCHDOG_MS
        }
    }

    fun isValidEsp32LocalIp(raw: String?): Boolean {
        val ip = raw?.trim() ?: return false
        if (ip.isEmpty() || ip == "0.0.0.0" || ip == "255.255.255.255") return false
        val parts = ip.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return false
            val num = part.toIntOrNull() ?: return false
            num in 0..255
        }
    }

    fun resolveAutoOutletValve(levelPercent: Float, currentlyOpen: Boolean): Boolean {
        return when {
            levelPercent <= AUTO_OUTLET_CUTOFF_PCT -> false
            levelPercent >= AUTO_OUTLET_REOPEN_PCT -> true
            else -> currentlyOpen
        }
    }

    fun formatCalibrationNumber(value: Float): String {
        val rounded = round(value * 10f) / 10f
        return if (abs(rounded - rounded.toInt()) < 0.001f) {
            rounded.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", rounded)
        }
    }

    fun validateRelayToggle(
        channel: RelayChannel,
        desiredOn: Boolean,
        telemetry: TelemetryData,
        calibration: TankCalibration,
        isOffline: Boolean
    ): CommandGuardResult {
        if (isOffline) {
            return CommandGuardResult.Blocked(
                toastMessage = "Hardware Offline — controls locked until live heartbeat resumes."
            )
        }

        val activeFault = telemetry.effectiveFault(calibration)
        if (telemetry.mode == SystemMode.SAFE_LOCK) {
            return CommandGuardResult.Blocked(
                toastMessage = "Safe Lock active — tap Reset Fault to clear lockout first."
            )
        }

        if (telemetry.mode != SystemMode.MANUAL) {
            return CommandGuardResult.Blocked(
                toastMessage = "Switch to MANUAL to override relays."
            )
        }

        if (channel == RelayChannel.PUMP && desiredOn) {
            if (activeFault.active && activeFault.code == FaultCode.DRY_RUN_FAULT) {
                return CommandGuardResult.Blocked(
                    toastMessage = "DRY_RUN_FAULT locked — tap Reset Fault before restarting Pump.",
                    logMessage = "BLOCKED [PUMP ON]: DRY_RUN_FAULT lockout active"
                )
            }
            if (activeFault.active && (activeFault.code == FaultCode.ULTRASONIC_BLIND_SPOT || activeFault.code == FaultCode.OVERFLOW_RISK)) {
                return CommandGuardResult.Blocked(
                    toastMessage = "Overflow/Blind-Spot Guard: Pump start blocked.",
                    logMessage = "BLOCKED [PUMP ON]: ${activeFault.code.wireName}"
                )
            }
            if (telemetry.levelPercent >= OVERFLOW_PUMP_BLOCK_PCT) {
                return CommandGuardResult.Blocked(
                    toastMessage = "Overflow Guard: Tank is >= 98% full — Pump ON blocked.",
                    logMessage = "BLOCKED [PUMP ON]: level ${"%.1f".format(telemetry.levelPercent)}% >= 98%"
                )
            }
            if (!telemetry.relays.inValve) {
                return CommandGuardResult.Blocked(
                    toastMessage = "Dead-Head Guard: Open Inlet Valve (IN1) before turning Pump ON.",
                    logMessage = "BLOCKED [PUMP ON]: Inlet Valve (GPIO 26) is closed"
                )
            }
        }

        if (channel == RelayChannel.IN_VALVE && !desiredOn && telemetry.relays.pump) {
            return CommandGuardResult.Blocked(
                toastMessage = "Dead-Head Guard: Stop Pump (IN3) before closing Inlet Valve.",
                logMessage = "BLOCKED [IN1 CLOSE]: 12V Pump (GPIO 4) is still running"
            )
        }

        return CommandGuardResult.Allowed
    }

    /**
     * Exponential Moving Average (EMA) filter to eliminate minor ultrasonic water-ripple UI jitter
     * while immediately snapping on initial packet or large real jumps (> 12%).
     */
    fun smoothLevelEma(previous: Float, incoming: Float, hasPrevious: Boolean, alpha: Float = 0.35f): Float {
        val clamped = incoming.coerceIn(0f, 100f)
        if (!hasPrevious || abs(clamped - previous) > 12f) return clamped
        return (previous + alpha * (clamped - previous)).coerceIn(0f, 100f)
    }

    /**
     * Tracks YF-S201 dry-run duration: if Pump (IN3) is ON and flowRateLpm < 0.2 L/min for > 5 seconds,
     * returns tripped = true.
     */
    fun evaluateDryRun(
        pumpOn: Boolean,
        flowRateLpm: Float,
        previousElapsedSec: Int,
        deltaSec: Int = 1
    ): Pair<Int, Boolean> {
        if (!pumpOn || flowRateLpm >= DRY_RUN_FLOW_THRESHOLD_LPM) {
            return 0 to false
        }
        val nextSec = (previousElapsedSec + deltaSec).coerceAtLeast(0)
        return nextSec to (nextSec > DRY_RUN_TRIP_SECONDS)
    }

    /**
     * Hardware-ACK confirmation check: returns true only when live ESP32 telemetry reflects
     * the requested emergency stop, fault reset, mode switch, or relay target.
     */
    fun isCommandConfirmed(
        pendingKey: PendingControlKey,
        payload: ScadaCommandPayload,
        incoming: TelemetryData
    ): Boolean {
        return when (pendingKey) {
            PendingControlKey.EMERGENCY_STOP ->
                !incoming.relays.inValve && !incoming.relays.outValve &&
                    !incoming.relays.pump && !incoming.relays.aux
            PendingControlKey.RESET_FAULT ->
                !incoming.faults.active && incoming.faults.code == FaultCode.NONE &&
                    incoming.fsmState != FsmState.FAULT
            PendingControlKey.MODE_AUTO -> incoming.mode == SystemMode.AUTO
            PendingControlKey.MODE_MANUAL -> incoming.mode == SystemMode.MANUAL
            PendingControlKey.IN_VALVE -> incoming.relays.inValve == payload.relays.inValve
            PendingControlKey.OUT_VALVE -> incoming.relays.outValve == payload.relays.outValve
            PendingControlKey.PUMP -> incoming.relays.pump == payload.relays.pump
            PendingControlKey.AUX -> incoming.relays.aux == payload.relays.aux
            // Calibration must wait for explicit ESP32 EXECUTED / REJECTED command ACK
            PendingControlKey.CALIBRATION -> false
        }
    }

    /**
     * Cache-safe Cloud Firestore Watchdog filter:
     * - Cached snapshots (isFromCache == true) NEVER reset the Offline Watchdog.
     * - Server snapshots advance the watchdog when first received, when uptimeSec/timestamp advances,
     *   or when live ultrasonic/relay/fault values change.
     */
    fun shouldAcceptCloudTelemetryForWatchdog(
        isFromCache: Boolean,
        previousServerTelemetry: TelemetryData?,
        incoming: TelemetryData
    ): Boolean {
        if (isFromCache) return false
        if (previousServerTelemetry == null) return true
        if (incoming.system.uptimeSec != previousServerTelemetry.system.uptimeSec) return true
        if (incoming.system.timestamp > previousServerTelemetry.system.timestamp) return true
        return incoming.levelPercent != previousServerTelemetry.levelPercent ||
            incoming.distanceCm != previousServerTelemetry.distanceCm ||
            incoming.flowRateLpm != previousServerTelemetry.flowRateLpm ||
            incoming.sessionLiters != previousServerTelemetry.sessionLiters ||
            incoming.dailyTotalLiters != previousServerTelemetry.dailyTotalLiters ||
            incoming.mode != previousServerTelemetry.mode ||
            incoming.fsmState != previousServerTelemetry.fsmState ||
            incoming.relays != previousServerTelemetry.relays ||
            incoming.faults != previousServerTelemetry.faults ||
            incoming.system.rssiDbm != previousServerTelemetry.system.rssiDbm
    }
}

@Immutable
data class WatchdogState(
    val isOffline: Boolean = true,
    val staleSeconds: Long = 0L,
    val lastSeenElapsedMs: Long = 0L,
    val simulatedOffline: Boolean = false
)

@Immutable
data class SystemMetrics(
    val latencyMs: Long = 0L,
    val activeLink: ActiveLinkSource = ActiveLinkSource.OFFLINE,
    val failoverActive: Boolean = false
)

@Immutable
data class PairingDiagnostics(
    val deviceId: String = "",
    val deviceRegistered: Boolean = false,
    val isOwner: Boolean = false,
    val esp32UidConfigured: String = "",
    val esp32UidAuthorized: Boolean = false,
    val authorizedCount: Int = 0,
    val lastError: String? = null
)

enum class BenchScenario(
    val title: String,
    val subtitle: String
) {
    LIVE_FILLING(
        "Live Auto-Fill (42% → 95%)",
        "Continuous ultrasonic fill @ 4.8 L/min with Inlet + Pump active"
    ),
    LIVE_DRAINING(
        "Live Draining Cycle",
        "Outlet valve open @ 3.4 L/min drawing down tank smoothly"
    ),
    DRY_RUN_FAULT(
        "Dry-Run Fault (>5s @ <0.2 L/m)",
        "Trips DRY_RUN_FAULT lockout, triggers mobile audio/haptic alarm"
    ),
    ULTRASONIC_BLIND_SPOT(
        "Ultrasonic Blind-Spot (<22 cm)",
        "Water enters AJ-SR04T <22 cm blind zone — overflow danger alarm"
    ),
    ULTRASONIC_TIMEOUT(
        "Ultrasonic Echo Timeout (0 cm)",
        "Simulates disconnected probe / 0 cm echo timeout fault"
    ),
    OVERFLOW_RISK(
        "98% Overflow Guard Lock",
        "Raises level to 98.5% to verify Pump ON hardware safety block"
    ),
    ESP32_OFFLINE(
        "ESP32 Heartbeat Loss (>10s)",
        "Triggers Offline Safe State banner, dims readings & locks relays"
    )
}
