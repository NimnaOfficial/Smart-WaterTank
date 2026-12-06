package com.example.data.models

import android.util.Log
import androidx.compose.runtime.Immutable

private const val TAG_TELEMETRY = "AquaTelemetry"

enum class TransportMode(
    val wireName: String,
    val shortLabel: String
) {
    FIREBASE_CLOUD("FIREBASE_CLOUD", "Cloud"),
    LOCAL_WEBSOCKET("LOCAL_WEBSOCKET", "Local LAN"),
    SIMULATOR("SIMULATOR", "Simulator");

    companion object {
        fun fromWire(raw: String?): TransportMode {
            if (raw.isNullOrBlank()) return FIREBASE_CLOUD
            return entries.firstOrNull { it.wireName.equals(raw.trim(), ignoreCase = true) }
                ?: FIREBASE_CLOUD
        }
    }
}

enum class FsmState(
    val wireName: String,
    val shortLabel: String,
    val description: String
) {
    STATE_BOOT(
        wireName = "STATE_BOOT",
        shortLabel = "BOOT",
        description = "Core 1 initializing relays & BC547 probe array"
    ),
    STATE_IDLE(
        wireName = "STATE_IDLE",
        shortLabel = "IDLE",
        description = "Nominal reserve standby — monitoring probes"
    ),
    STATE_FILLING(
        wireName = "STATE_FILLING",
        shortLabel = "FILLING",
        description = "Auto-fill active (started ≤40%, target 100%)"
    ),
    STATE_THROTTLING(
        wireName = "STATE_THROTTLING",
        shortLabel = "THROTTLING",
        description = "Regulating supply flow & stabilizing near full"
    ),
    STATE_FULL(
        wireName = "STATE_FULL",
        shortLabel = "FULL",
        description = "100% probe stable (3s) — inlet & pump shut off"
    ),
    STATE_CRITICAL_LOW(
        wireName = "STATE_CRITICAL_LOW",
        shortLabel = "CRITICAL LOW",
        description = "Below 20% threshold — OUT valve locked closed"
    ),
    STATE_DRY_RUN_FAULT(
        wireName = "STATE_DRY_RUN_FAULT",
        shortLabel = "DRY-RUN FAULT",
        description = "Pump ran >60s with flow <0.1 L/min — RESET required"
    ),
    STATE_MANUAL_OVERRIDE(
        wireName = "STATE_MANUAL_OVERRIDE",
        shortLabel = "MANUAL OVERRIDE",
        description = "Direct SCADA actuator control unlocked"
    );

    companion object {
        fun fromWire(raw: String?): FsmState {
            if (raw.isNullOrBlank()) return STATE_IDLE
            val normalized = raw.trim().uppercase()
            val matched = entries.firstOrNull {
                it.wireName == normalized || it.shortLabel == normalized
            }
            if (matched == null) {
                runCatching {
                    Log.w(TAG_TELEMETRY, "Unrecognized fsmState '$raw' from ESP32 — falling back to STATE_IDLE")
                }
                return STATE_IDLE
            }
            return matched
        }
    }
}

object ScadaCommand {
    // Master Controls (Always accessible when ESP32 is online)
    const val AUTO = "AUTO"
    const val OVERRIDE_ON = "OVERRIDE ON"
    const val STOP_ALL = "STOP ALL"
    const val RESET = "RESET"

    // Manual Override Controls (Locked unless confirmed in STATE_MANUAL_OVERRIDE)
    const val IN_OPEN = "IN OPEN"
    const val IN_CLOSE = "IN CLOSE"
    const val OUT_OPEN = "OUT OPEN"
    const val OUT_CLOSE = "OUT CLOSE"
    const val PUMP_ON = "PUMP ON"
    const val PUMP_OFF = "PUMP OFF"
    const val ALARM_ON = "ALARM ON"
    const val ALARM_OFF = "ALARM OFF"

    private val manualOnlySet = setOf(
        IN_OPEN, IN_CLOSE,
        OUT_OPEN, OUT_CLOSE,
        PUMP_ON, PUMP_OFF,
        ALARM_ON, ALARM_OFF
    )

    fun isManualOnly(command: String): Boolean = command in manualOnlySet
}

@Immutable
data class ProbeChannel(
    val id: String,
    val label: String,
    val gpioLabel: String,
    val thresholdPct: Int,
    val isWet: Boolean,
    val isFault: Boolean,
    val isReported: Boolean = true
)

@Immutable
data class ProbeStates(
    val p0: Boolean? = null, // Optional 5th probe (GPIO 34, 10% Critical Low)
    val p1: Boolean = false, // GPIO 32, 20% Critical / Low
    val p2: Boolean = false, // GPIO 33, 40% Auto-Fill Start
    val p3: Boolean = false, // GPIO 14, 75% Nominal Healthy
    val p4: Boolean = false  // GPIO 5,  100% Tank Full
) {
    /**
     * Returns probe channels ordered from lowest to highest level.
     * - When useFiveProbes == true and p0 == null, P0 is emitted with isReported = false ("N/A")
     *   and excluded from impossible wet-above-dry checks so missing hardware never fabricates a reading.
     * - Flags any reported dry probe sitting below a reported wet higher probe (and the upper wet probe)
     *   as a physical wiring/sensor fault.
     */
    fun orderedChannels(useFiveProbes: Boolean): List<ProbeChannel> {
        val raw = buildList {
            if (useFiveProbes) {
                if (p0 != null) {
                    add(ProbeChannel("P0", "10%", "GPIO 34", 10, isWet = p0, isFault = false, isReported = true))
                } else {
                    add(ProbeChannel("P0", "10%", "GPIO 34", 10, isWet = false, isFault = false, isReported = false))
                }
            }
            add(ProbeChannel("P1", "20%", "GPIO 32", 20, isWet = p1, isFault = false, isReported = true))
            add(ProbeChannel("P2", "40%", "GPIO 33", 40, isWet = p2, isFault = false, isReported = true))
            add(ProbeChannel("P3", "75%", "GPIO 14", 75, isWet = p3, isFault = false, isReported = true))
            add(ProbeChannel("P4", "100%", "GPIO 5", 100, isWet = p4, isFault = false, isReported = true))
        }

        // Check impossible wet-above-dry anomalies only across reported channels
        val faultIndices = mutableSetOf<Int>()
        for (i in raw.indices) {
            if (!raw[i].isReported) continue
            if (!raw[i].isWet) {
                for (j in (i + 1) until raw.size) {
                    if (!raw[j].isReported) continue
                    if (raw[j].isWet) {
                        faultIndices.add(i)
                        faultIndices.add(j)
                    }
                }
            }
        }

        return raw.mapIndexed { idx, ch ->
            ch.copy(isFault = idx in faultIndices)
        }
    }

    fun hasImpossibleWiringFault(useFiveProbes: Boolean): Boolean {
        return orderedChannels(useFiveProbes).any { it.isFault }
    }

    fun conflictingSummary(useFiveProbes: Boolean): String {
        val channels = orderedChannels(useFiveProbes)
        val dryLower = channels.filter { it.isFault && !it.isWet }.joinToString(", ") { "${it.id} (${it.label}) DRY" }
        val wetUpper = channels.filter { it.isFault && it.isWet }.joinToString(", ") { "${it.id} (${it.label}) WET" }
        return if (dryLower.isNotEmpty() && wetUpper.isNotEmpty()) {
            "$dryLower below $wetUpper"
        } else {
            "Upper probe wet while lower probe dry"
        }
    }

    fun derivedLevelPercent(useFiveProbes: Boolean): Int {
        return when {
            p4 -> 100
            p3 -> 75
            p2 -> 40
            p1 -> 20
            useFiveProbes && p0 == true -> 10
            else -> 0
        }
    }

    companion object {
        fun steppedLevels(useFiveProbes: Boolean): List<Int> {
            return if (useFiveProbes) listOf(0, 10, 20, 40, 75, 100) else listOf(0, 20, 40, 75, 100)
        }

        fun forLevel(levelPercent: Int, useFiveProbes: Boolean): ProbeStates {
            return ProbeStates(
                p0 = if (useFiveProbes) levelPercent >= 10 else null,
                p1 = levelPercent >= 20,
                p2 = levelPercent >= 40,
                p3 = levelPercent >= 75,
                p4 = levelPercent >= 100
            )
        }
    }
}

/**
 * Mutually exclusive ESP32 hardware LED mirror state.
 * Strict priority: Red (Fault/Critical Low) > Green (Full) > Blue (Nominal).
 */
@Immutable
data class LedStatus(
    val green: Boolean = false,
    val blue: Boolean = false,
    val red: Boolean = false
)

@Immutable
data class TelemetryData(
    val levelPercent: Int = 0,
    val probes: ProbeStates = ProbeStates(),
    val flowLPM: Float = 0f,
    val totalLiters: Float = 0f,
    val pulses: Int = 0,
    val fsmState: FsmState = FsmState.STATE_BOOT,
    val inValve: Boolean = false,
    val outValve: Boolean = false,
    val pump: Boolean = false,
    val alarm: Boolean = false,
    // Strictly firmware-reported probe fault flag; always evaluate dynamic effective fault via hasEffectiveProbeFault()
    val probeFault: Boolean = false,
    val dryRunFault: Boolean = false,
    val fullStabilitySec: Int = 0,
    val dryRunSec: Int = 0,
    val oledLines: List<String> = listOf("AQUAINTEL v13.0", "AWAITING ESP32..."),
    val timestamp: Long = 0L,
    val bootSessionId: String = "",
    val deviceIp: String = "",
    val heartbeatSeq: Long = 0L,
    val uptimeMs: Long = 0L
) {
    fun hasEffectiveProbeFault(useFiveProbes: Boolean): Boolean {
        return probeFault || probes.hasImpossibleWiringFault(useFiveProbes)
    }

    val hasEffectiveDryRunFault: Boolean
        get() = dryRunFault || fsmState == FsmState.STATE_DRY_RUN_FAULT

    val isManualOverrideConfirmed: Boolean
        get() = fsmState == FsmState.STATE_MANUAL_OVERRIDE

    fun ledStatus(useFiveProbes: Boolean): LedStatus {
        val red = hasEffectiveDryRunFault ||
            hasEffectiveProbeFault(useFiveProbes) ||
            fsmState == FsmState.STATE_CRITICAL_LOW ||
            levelPercent < 20
        val green = !red && (fsmState == FsmState.STATE_FULL || levelPercent >= 100)
        val blue = !red && !green && fsmState != FsmState.STATE_BOOT
        return LedStatus(green = green, blue = blue, red = red)
    }
}

/**
 * Pure, deterministic SCADA safety interlocks & state transitions shared by ViewModel and JUnit tests.
 */
sealed class CommandGuardResult {
    data object Allowed : CommandGuardResult()
    data class Blocked(
        val toastMessage: String,
        val logMessage: String? = null,
        val logType: String = "WARNING"
    ) : CommandGuardResult()
}

object ScadaSafetyEngine {

    fun validateCommand(
        command: String,
        telemetry: TelemetryData,
        isOffline: Boolean
    ): CommandGuardResult {
        if (isOffline) {
            return CommandGuardResult.Blocked(
                toastMessage = "ESP32 OFFLINE — Edge Safety Active. Remote commands disabled."
            )
        }

        if (ScadaCommand.isManualOnly(command) && !telemetry.isManualOverrideConfirmed) {
            return CommandGuardResult.Blocked(
                toastMessage = "Manual controls locked — switch to OVERRIDE ON first."
            )
        }

        // Bidirectional Dead-Head Pump Guard #1: block PUMP ON when IN_VALVE is closed
        if (command == ScadaCommand.PUMP_ON && !telemetry.inValve) {
            return CommandGuardResult.Blocked(
                toastMessage = "Dead-Head Guard: Open IN VALVE before starting PUMP.",
                logMessage = "BLOCKED [PUMP ON]: IN_VALVE is closed (Dead-Head Guard)",
                logType = "WARNING"
            )
        }

        // Bidirectional Dead-Head Pump Guard #2: block IN CLOSE when PUMP is running
        if (command == ScadaCommand.IN_CLOSE && telemetry.pump) {
            return CommandGuardResult.Blocked(
                toastMessage = "Dead-Head Guard: Stop PUMP before closing IN VALVE.",
                logMessage = "BLOCKED [IN CLOSE]: PUMP is running (Dead-Head Guard)",
                logType = "WARNING"
            )
        }

        return CommandGuardResult.Allowed
    }

    /**
     * Emergency STOP ALL MUST latch into STATE_MANUAL_OVERRIDE so Core 1 never auto-restarts pumping.
     */
    fun applyEmergencyStopAll(current: TelemetryData, nowMs: Long): TelemetryData {
        return current.copy(
            fsmState = FsmState.STATE_MANUAL_OVERRIDE,
            inValve = false,
            outValve = false,
            pump = false,
            alarm = false,
            flowLPM = 0f,
            fullStabilitySec = 0,
            dryRunSec = 0,
            oledLines = listOf("EMERGENCY STOP ALL", "LATCHED MANUAL OFF"),
            timestamp = nowMs
        )
    }

    /**
     * Evaluates automatic Core 1 FSM state from BC547 probes with strict safety locks:
     * 1. Dry-run fault locks all actuators OFF + alarm ON.
     * 2. Probe wiring fault forces all actuators OFF + alarm ON and refuses to start pumping.
     */
    fun evaluateAutoFsm(base: TelemetryData, useFiveProbes: Boolean, nowMs: Long): TelemetryData {
        if (base.hasEffectiveDryRunFault) {
            return base.copy(
                fsmState = FsmState.STATE_DRY_RUN_FAULT,
                inValve = false,
                pump = false,
                outValve = false,
                flowLPM = 0f,
                alarm = true,
                oledLines = listOf("DRY-RUN FAULT >60s", "FLOW:0.0L/m RESET!"),
                timestamp = nowMs
            )
        }

        if (base.hasEffectiveProbeFault(useFiveProbes)) {
            return base.copy(
                fsmState = FsmState.STATE_IDLE,
                inValve = false,
                pump = false,
                outValve = false,
                flowLPM = 0f,
                alarm = true,
                fullStabilitySec = 0,
                oledLines = listOf("PROBE WIRING FAULT", "ALL ACTUATORS LOCKED"),
                timestamp = nowMs
            )
        }

        val level = base.levelPercent
        return when {
            level < 20 -> base.copy(
                fsmState = FsmState.STATE_CRITICAL_LOW,
                inValve = true,
                pump = true,
                outValve = false,
                alarm = true,
                flowLPM = 4.2f,
                fullStabilitySec = 0,
                oledLines = listOf("CRIT LOW: $level% ALM", "OUT:LOCKED CLOSED"),
                timestamp = nowMs
            )

            level <= 40 -> base.copy(
                fsmState = FsmState.STATE_FILLING,
                inValve = true,
                pump = true,
                outValve = true,
                alarm = false,
                flowLPM = 4.6f,
                fullStabilitySec = 0,
                oledLines = formatOledLines(FsmState.STATE_FILLING, level, 4.6f, true, true, true),
                timestamp = nowMs
            )

            level >= 100 -> base.copy(
                fsmState = FsmState.STATE_FULL,
                inValve = false,
                pump = false,
                outValve = true,
                alarm = false,
                flowLPM = 0f,
                fullStabilitySec = 3,
                oledLines = formatOledLines(FsmState.STATE_FULL, 100, 0f, false, false, true),
                timestamp = nowMs
            )

            else -> base.copy(
                fsmState = FsmState.STATE_IDLE,
                inValve = false,
                pump = false,
                outValve = true,
                alarm = false,
                flowLPM = 0f,
                fullStabilitySec = 0,
                oledLines = formatOledLines(FsmState.STATE_IDLE, level, 0f, false, false, true),
                timestamp = nowMs
            )
        }
    }

    fun isCommandReconciled(
        pendingCommand: String,
        data: TelemetryData,
        useFiveProbes: Boolean
    ): Boolean {
        return when (pendingCommand) {
            ScadaCommand.AUTO -> data.fsmState != FsmState.STATE_MANUAL_OVERRIDE
            ScadaCommand.OVERRIDE_ON -> data.fsmState == FsmState.STATE_MANUAL_OVERRIDE
            ScadaCommand.STOP_ALL -> data.fsmState == FsmState.STATE_MANUAL_OVERRIDE &&
                !data.pump && !data.inValve && !data.outValve && !data.alarm
            ScadaCommand.RESET -> !data.hasEffectiveDryRunFault &&
                !data.hasEffectiveProbeFault(useFiveProbes) && !data.alarm
            ScadaCommand.IN_OPEN -> data.inValve
            ScadaCommand.IN_CLOSE -> !data.inValve
            ScadaCommand.OUT_OPEN -> data.outValve
            ScadaCommand.OUT_CLOSE -> !data.outValve
            ScadaCommand.PUMP_ON -> data.pump
            ScadaCommand.PUMP_OFF -> !data.pump
            ScadaCommand.ALARM_ON -> data.alarm
            ScadaCommand.ALARM_OFF -> !data.alarm
            else -> false
        }
    }

    fun formatOledLines(
        fsm: FsmState,
        levelPct: Int,
        flowLpm: Float,
        inValve: Boolean,
        pump: Boolean,
        outValve: Boolean
    ): List<String> {
        val line1 = "${fsm.shortLabel}: $levelPct% ${"%.1f".format(flowLpm)}L/m"
        val line2 = "IN:${if (inValve) "ON" else "OFF"} PMP:${if (pump) "ON" else "OFF"} OUT:${if (outValve) "ON" else "OFF"}"
        return listOf(line1, line2)
    }

    /**
     * Cache-safe Cloud Firestore Watchdog filter:
     * - Cached snapshots (isFromCache == true) MUST NEVER reset the Offline Watchdog or clear offline state.
     * - Server-confirmed snapshots advance the watchdog when it is the first server telemetry in this session,
     *   when heartbeatSeq strictly increments, when bootSessionId changes (ESP32 reboot), or when live payload
     *   fields genuinely changed.
     */
    fun shouldAcceptCloudTelemetryForWatchdog(
        isFromCache: Boolean,
        previousServerTelemetry: TelemetryData?,
        incoming: TelemetryData
    ): Boolean {
        if (isFromCache) return false
        if (previousServerTelemetry == null) return true
        if (incoming.heartbeatSeq > previousServerTelemetry.heartbeatSeq) return true
        if (incoming.bootSessionId.isNotEmpty() && incoming.bootSessionId != previousServerTelemetry.bootSessionId) {
            return true
        }
        return incoming.levelPercent != previousServerTelemetry.levelPercent ||
            incoming.probes != previousServerTelemetry.probes ||
            incoming.flowLPM != previousServerTelemetry.flowLPM ||
            incoming.totalLiters != previousServerTelemetry.totalLiters ||
            incoming.pulses != previousServerTelemetry.pulses ||
            incoming.fsmState != previousServerTelemetry.fsmState ||
            incoming.inValve != previousServerTelemetry.inValve ||
            incoming.outValve != previousServerTelemetry.outValve ||
            incoming.pump != previousServerTelemetry.pump ||
            incoming.alarm != previousServerTelemetry.alarm ||
            incoming.probeFault != previousServerTelemetry.probeFault ||
            incoming.dryRunFault != previousServerTelemetry.dryRunFault ||
            incoming.fullStabilitySec != previousServerTelemetry.fullStabilitySec ||
            incoming.dryRunSec != previousServerTelemetry.dryRunSec ||
            incoming.oledLines != previousServerTelemetry.oledLines ||
            incoming.deviceIp != previousServerTelemetry.deviceIp
    }

    /**
     * Validates incoming command ACKs against the currently pending command requestId so stale
     * or mismatched Firestore/WebSocket ACKs never prematurely unlock buttons or show wrong toasts.
     */
    fun shouldProcessCommandAck(
        pendingRequestId: String?,
        pendingCommand: String?,
        ackRequestId: String,
        ackCommand: String
    ): Boolean {
        if (pendingCommand.isNullOrBlank()) return false
        if (pendingRequestId != null && ackRequestId.isNotEmpty()) {
            return ackRequestId == pendingRequestId
        }
        return ackCommand.equals(pendingCommand, ignoreCase = true)
    }
}

@Immutable
data class WatchdogState(
    val isOffline: Boolean = false,
    val staleSeconds: Long = 0L,
    val lastSeenElapsedMs: Long = 0L,
    val simulatedOffline: Boolean = false
)

@Immutable
data class SystemMetrics(
    val latencyMs: Long = 0L,
    val serverUptime: String = "--",
    val connectedClients: Int = 0,
    val uptimeMs: Long = 0L
)

enum class QaScenario(val label: String, val subtitle: String) {
    NORMAL_FILL(
        "Normal Auto-Fill (40% -> 75%)",
        "Starts STATE_FILLING with IN+PUMP open at 4.6 L/m"
    ),
    THROTTLING_APPROACH(
        "Throttling Approach (75% -> 100%)",
        "Enters STATE_THROTTLING @ 75% (2.2 L/m) into 100% 3s check"
    ),
    FULL_STABILITY(
        "3s Full Stability Cutoff",
        "Sets 100% probes & runs 3s stability countdown into STATE_FULL"
    ),
    CRITICAL_LOW(
        "Critical Low & OUT Lock",
        "Drops probes dry (<20%), locks OUT closed, pumps @ 4.2 L/m"
    ),
    DRY_RUN_COUNTDOWN(
        "Dry-Run Countdown (55s -> 60s)",
        "Runs pump at 0.0 L/m from 55s to watch 60s auto-trip live"
    ),
    DRY_RUN_FAULT(
        "60s Dry-Run Fault (Instant)",
        "Locks out pump after 60s at 0.0 L/m; test RESET recovery"
    ),
    PROBE_WIRING_FAULT(
        "Impossible Probe Fault (Two-Step Reset)",
        "Sets P2 DRY below P3 WET; RESET rejects until probes are fixed"
    ),
    MANUAL_DEAD_HEAD_TEST(
        "Manual Dead-Head Lock Check",
        "Enters MANUAL OVERRIDE with IN+PUMP closed to test both guards"
    ),
    BOOT_INIT(
        "ESP32 Boot & Session Reboot (2s)",
        "Holds STATE_BOOT for 2s with new bootSessionId -> STATE_IDLE"
    ),
    WIFI_DROP(
        "Simulate Wi-Fi Drop (>6s)",
        "Triggers ESP32 OFFLINE Watchdog & locks all remote controls"
    )
}
