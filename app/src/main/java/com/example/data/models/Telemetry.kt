package com.example.data.models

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
        description = "Regulating supply flow & stabilizing level"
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
            return entries.firstOrNull {
                it.wireName == normalized || it.shortLabel == normalized
            } ?: STATE_IDLE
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

data class ProbeChannel(
    val id: String,
    val label: String,
    val gpioLabel: String,
    val thresholdPct: Int,
    val isWet: Boolean,
    val isFault: Boolean
)

data class ProbeStates(
    val p0: Boolean? = null, // Optional 5th probe (GPIO 34, 10% Critical Low)
    val p1: Boolean = false, // GPIO 32, 20% Critical / Low
    val p2: Boolean = false, // GPIO 33, 40% Auto-Fill Start
    val p3: Boolean = false, // GPIO 14, 75% Nominal Healthy
    val p4: Boolean = false  // GPIO 5,  100% Tank Full
) {
    /**
     * Returns probe channels ordered from lowest to highest level.
     * Flags any dry probe that sits below a wet higher probe (and the conflicting higher wet probe)
     * as a physical wiring/sensor fault.
     */
    fun orderedChannels(useFiveProbes: Boolean): List<ProbeChannel> {
        val raw = buildList {
            if (useFiveProbes) {
                add(ProbeChannel("P0", "10%", "GPIO 34", 10, p0 ?: p1, false))
            }
            add(ProbeChannel("P1", "20%", "GPIO 32", 20, p1, false))
            add(ProbeChannel("P2", "40%", "GPIO 33", 40, p2, false))
            add(ProbeChannel("P3", "75%", "GPIO 14", 75, p3, false))
            add(ProbeChannel("P4", "100%", "GPIO 5", 100, p4, false))
        }

        // Check impossible wet-above-dry anomalies
        val faultIndices = mutableSetOf<Int>()
        for (i in raw.indices) {
            if (!raw[i].isWet) {
                for (j in (i + 1) until raw.size) {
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
    val probeFault: Boolean = false,
    val dryRunFault: Boolean = false,
    val fullStabilitySec: Int = 0,
    val dryRunSec: Int = 0,
    val oledLines: List<String> = listOf("AQUAINTEL v13.0", "AWAITING ESP32..."),
    val timestamp: Long = 0L
) {
    fun hasEffectiveProbeFault(useFiveProbes: Boolean): Boolean {
        return probeFault || probes.hasImpossibleWiringFault(useFiveProbes)
    }

    val hasEffectiveDryRunFault: Boolean
        get() = dryRunFault || fsmState == FsmState.STATE_DRY_RUN_FAULT

    val isManualOverrideConfirmed: Boolean
        get() = fsmState == FsmState.STATE_MANUAL_OVERRIDE

    val isGreenLedOn: Boolean
        get() = fsmState == FsmState.STATE_FULL || levelPercent >= 100

    val isRedLedOn: Boolean
        get() = hasEffectiveDryRunFault ||
            probeFault ||
            fsmState == FsmState.STATE_CRITICAL_LOW ||
            levelPercent < 20

    val isBlueLedOn: Boolean
        get() = !isGreenLedOn && !isRedLedOn && fsmState != FsmState.STATE_BOOT
}

data class WatchdogState(
    val isOffline: Boolean = false,
    val staleSeconds: Long = 0L,
    val lastSeenMs: Long = 0L,
    val simulatedOffline: Boolean = false
)

data class SystemMetrics(
    val latencyMs: Long = 0L,
    val serverUptime: String = "--",
    val connectedClients: Int = 0,
    val uptimeMs: Long = 0L
)

enum class QaScenario(val label: String, val subtitle: String) {
    NORMAL_FILL("Normal Auto-Fill (40% -> 75%)", "Starts STATE_FILLING with IN+PUMP open at 4.6 L/m"),
    FULL_STABILITY("3s Full Stability Cutoff", "Sets 100% probes & runs 3s timer into STATE_FULL"),
    CRITICAL_LOW("Critical Low & OUT Lock", "Drops probes dry, locks OUT closed, triggers Red LED + Alarm"),
    DRY_RUN_FAULT("60s Dry-Run Fault", "Locks out pump after 60s at 0.0 L/m; test RESET recovery"),
    PROBE_WIRING_FAULT("Impossible Probe Fault", "Sets P2 DRY below P3 WET to trigger PROBE_WIRING_FAULT"),
    WIFI_DROP("Simulate Wi-Fi Drop (>6s)", "Triggers ESP32 OFFLINE Watchdog & locks remote controls")
}
