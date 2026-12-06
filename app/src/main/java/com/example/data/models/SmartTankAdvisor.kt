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

enum class SmartQuickAction {
    SAFE_TOP_UP,
    RESUME_AUTO,
    RESET_FAULT,
    RECONNECT,
    GOOGLE_SIGN_IN,
    TRY_DEMO,
    SWITCH_LOCAL_LAN
}

@Immutable
data class SmartActionSpec(
    val action: SmartQuickAction,
    val label: String,
    val isPrimary: Boolean = true
)

@Immutable
data class SmartAdvisorState(
    val headline: String = "Checking your water tank...",
    val guidanceText: String = "Connecting to your AquaIntel controller.",
    val etaLabel: String? = null,
    val tone: SmartAdvisorTone = SmartAdvisorTone.ACTIVE,
    val checklistSteps: List<String> = emptyList(),
    val primaryAction: SmartActionSpec? = null,
    val secondaryAction: SmartActionSpec? = null,
    val activeMacroStatus: String? = null
)

/**
 * Pure, deterministic Smart Tank Advisor engine:
 * - Translates live v13.0 ESP32 FSM & sensor telemetry into warm, plain-English guidance
 *   for everyday non-technical users with <1ms latency and 100% offline reliability.
 * - Recommends only hardware-safe 1-tap actions that honor ScadaSafetyEngine & Dead-Head guards.
 */
object SmartTankAdvisor {

    // Nominal household tank reference capacity (liters) for friendly ETA estimates
    private const val REFERENCE_TANK_LITERS = 500f

    fun evaluate(
        telemetry: TelemetryData,
        watchdog: WatchdogState,
        connectionState: ConnectionState,
        transportMode: TransportMode,
        cloudAuthRequired: Boolean,
        useFiveProbes: Boolean,
        activeMacroStatus: String? = null
    ): SmartAdvisorState {
        // 0. Guided macro currently executing
        if (!activeMacroStatus.isNullOrBlank()) {
            return SmartAdvisorState(
                headline = "Starting Safe Fill...",
                guidanceText = "Automatically opening the water inlet before starting the pump to protect your motor.",
                etaLabel = activeMacroStatus,
                tone = SmartAdvisorTone.ACTIVE,
                activeMacroStatus = activeMacroStatus
            )
        }

        // 1. Cloud Auth Required (only when Firebase Cloud mode & signed out)
        if (cloudAuthRequired) {
            return SmartAdvisorState(
                headline = "Connect Your Google Account",
                guidanceText = "Sign in to monitor and control your water tank from anywhere, or try Demo Mode right away.",
                tone = SmartAdvisorTone.ATTENTION,
                primaryAction = SmartActionSpec(SmartQuickAction.GOOGLE_SIGN_IN, "Sign in with Google", true),
                secondaryAction = SmartActionSpec(SmartQuickAction.TRY_DEMO, "Try Demo Mode", false)
            )
        }

        // 2. Offline / Waiting for ESP32 Heartbeat
        if (watchdog.isOffline) {
            val isWaitingCloud = transportMode == TransportMode.FIREBASE_CLOUD &&
                connectionState == ConnectionState.WAITING_HEARTBEAT
            val headline = if (isWaitingCloud) {
                "Waiting for Your Tank Controller"
            } else {
                "Tank Controller Offline"
            }
            val guidance = when {
                watchdog.simulatedOffline ->
                    "Wi-Fi link is paused in Demo Mode. Your tank's built-in safety controller keeps running automatically."
                isWaitingCloud ->
                    "Cloud is ready and waiting for your tank's 5-second heartbeat. Check that your controller has Wi-Fi, or try Demo Mode."
                else ->
                    "Lost live connection to your controller. Don't worry — the tank continues protecting itself automatically."
            }
            return SmartAdvisorState(
                headline = headline,
                guidanceText = guidance,
                etaLabel = if (watchdog.staleSeconds > 0L) "Last heard ${watchdog.staleSeconds}s ago" else null,
                tone = SmartAdvisorTone.CRITICAL,
                primaryAction = SmartActionSpec(
                    SmartQuickAction.RECONNECT,
                    if (watchdog.simulatedOffline) "Restore Connection" else "Reconnect Now",
                    true
                ),
                secondaryAction = if (transportMode != TransportMode.SIMULATOR) {
                    SmartActionSpec(SmartQuickAction.TRY_DEMO, "Try Demo Mode", false)
                } else null
            )
        }

        // 3. Dry-Run Fault Lockout
        if (telemetry.hasEffectiveDryRunFault) {
            return SmartAdvisorState(
                headline = "Pump Paused for Safety",
                guidanceText = "No water flowed for 60 seconds, so the pump shut off automatically to prevent overheating.",
                etaLabel = "Motor protected",
                tone = SmartAdvisorTone.CRITICAL,
                checklistSteps = listOf(
                    "Check that your main supply tap or source tank has water.",
                    "Ensure the intake pipe isn't blocked or air-locked.",
                    "Tap Reset & Resume below once water is available."
                ),
                primaryAction = SmartActionSpec(SmartQuickAction.RESET_FAULT, "Reset & Resume", true)
            )
        }

        // 4. Probe Wiring / Sensor Fault (with 2-step hardware recovery guidance)
        if (telemetry.hasEffectiveProbeFault(useFiveProbes)) {
            val probesRepaired = !telemetry.probes.hasImpossibleWiringFault(useFiveProbes)
            return if (probesRepaired) {
                SmartAdvisorState(
                    headline = "Water Sensors Back to Normal",
                    guidanceText = "Your tank level sensors look healthy again. Tap below to clear the safety pause and resume automatic care.",
                    etaLabel = "Ready to clear",
                    tone = SmartAdvisorTone.ATTENTION,
                    primaryAction = SmartActionSpec(SmartQuickAction.RESET_FAULT, "Clear Alert & Resume", true)
                )
            } else {
                SmartAdvisorState(
                    headline = "Water Sensor Check Needed",
                    guidanceText = "An upper sensor reads wet while a lower sensor reads dry, so filling is safely paused to prevent overflow.",
                    etaLabel = "Safety pause active",
                    tone = SmartAdvisorTone.CRITICAL,
                    checklistSteps = listOf(
                        "Inspect the tank level sensor wires for a loose connection.",
                        "Clean any mineral buildup on the water level probes.",
                        "Once readings match, tap Reset & Resume."
                    ),
                    primaryAction = SmartActionSpec(SmartQuickAction.RESET_FAULT, "Try Reset", true)
                )
            }
        }

        // 5. Normal / Active FSM States
        return when (telemetry.fsmState) {
            FsmState.STATE_BOOT -> SmartAdvisorState(
                headline = "Controller Starting Up",
                guidanceText = "Your water tank controller is running its startup safety check. Live care begins in a moment.",
                etaLabel = "Initializing...",
                tone = SmartAdvisorTone.ACTIVE
            )

            FsmState.STATE_CRITICAL_LOW -> {
                val eta = estimateFillMinutes(telemetry.levelPercent, telemetry.flowLPM)
                SmartAdvisorState(
                    headline = "Water Very Low · Refilling Now",
                    guidanceText = "Your tank dropped below 20%. House outlet is briefly paused while the pump refills a safe reserve.",
                    etaLabel = eta ?: "Refilling reserve",
                    tone = SmartAdvisorTone.CRITICAL
                )
            }

            FsmState.STATE_FILLING -> {
                val eta = estimateFillMinutes(telemetry.levelPercent, telemetry.flowLPM)
                val dryCountdown = if (telemetry.pump && telemetry.dryRunSec in 1..59) {
                    "Checking water flow (${60 - telemetry.dryRunSec}s safety timer)"
                } else null
                SmartAdvisorState(
                    headline = if (dryCountdown != null) "Waiting for Water Flow" else "Filling Your Tank",
                    guidanceText = if (dryCountdown != null) {
                        "Pump is on, waiting for steady water flow. It will pause automatically if the supply is empty."
                    } else {
                        "Water is flowing smoothly at ${"%.1f".format(telemetry.flowLPM)} L/min. Auto-stop will trigger at 100%."
                    },
                    etaLabel = dryCountdown ?: eta ?: "Auto-fill active",
                    tone = if (dryCountdown != null) SmartAdvisorTone.ATTENTION else SmartAdvisorTone.ACTIVE
                )
            }

            FsmState.STATE_THROTTLING -> {
                val stab = telemetry.fullStabilitySec
                val eta = if (stab in 1..2) {
                    "Confirming full (${stab}/3s)"
                } else {
                    estimateFillMinutes(telemetry.levelPercent, telemetry.flowLPM) ?: "Nearly full"
                }
                SmartAdvisorState(
                    headline = if (stab in 1..2) "Almost Full · Confirming Level" else "Topping Up Gently",
                    guidanceText = if (stab in 1..2) {
                        "Water reached 100%. Holding steady for 3 seconds before shutting off cleanly."
                    } else {
                        "Slowing fill pace as the tank approaches 100% for a gentle, splash-free stop."
                    },
                    etaLabel = eta,
                    tone = SmartAdvisorTone.ATTENTION
                )
            }

            FsmState.STATE_FULL -> SmartAdvisorState(
                headline = "Tank is Full · All Good",
                guidanceText = "You have 100% water available. Pump is resting and automatic care will refill whenever level dips to 40%.",
                etaLabel = "Auto-care watching",
                tone = SmartAdvisorTone.HEALTHY
            )

            FsmState.STATE_MANUAL_OVERRIDE -> {
                val isPaused = !telemetry.pump && !telemetry.inValve && !telemetry.outValve
                when {
                    isPaused -> SmartAdvisorState(
                        headline = "System Paused Safely",
                        guidanceText = "Pump and valves are shut off. Tap below whenever you're ready to return to automatic care or start a safe top-up.",
                        etaLabel = "Manual pause",
                        tone = SmartAdvisorTone.ATTENTION,
                        primaryAction = SmartActionSpec(SmartQuickAction.RESUME_AUTO, "Resume Auto Care", true),
                        secondaryAction = if (telemetry.levelPercent < 100) {
                            SmartActionSpec(SmartQuickAction.SAFE_TOP_UP, "Safe Top-Up", false)
                        } else null
                    )

                    telemetry.pump -> {
                        val eta = estimateFillMinutes(telemetry.levelPercent, telemetry.flowLPM)
                        SmartAdvisorState(
                            headline = "Manual Top-Up Running",
                            guidanceText = "Pump is running manually at ${"%.1f".format(telemetry.flowLPM)} L/min. Switch back to Auto Care when finished.",
                            etaLabel = eta ?: "Manual fill active",
                            tone = SmartAdvisorTone.ACTIVE,
                            primaryAction = SmartActionSpec(SmartQuickAction.RESUME_AUTO, "Return to Auto Care", true)
                        )
                    }

                    else -> SmartAdvisorState(
                        headline = "Manual Control Active",
                        guidanceText = "Automatic filling is paused while manual mode is on. Return to Auto Care for hands-free management.",
                        etaLabel = "Manual mode",
                        tone = SmartAdvisorTone.ATTENTION,
                        primaryAction = SmartActionSpec(SmartQuickAction.RESUME_AUTO, "Resume Auto Care", true),
                        secondaryAction = if (telemetry.levelPercent < 100) {
                            SmartActionSpec(SmartQuickAction.SAFE_TOP_UP, "Safe Top-Up", false)
                        } else null
                    )
                }
            }

            FsmState.STATE_DRY_RUN_FAULT -> SmartAdvisorState(
                headline = "Pump Paused for Safety",
                guidanceText = "No water flowed for 60 seconds, so the pump shut off automatically to prevent overheating.",
                etaLabel = "Motor protected",
                tone = SmartAdvisorTone.CRITICAL,
                primaryAction = SmartActionSpec(SmartQuickAction.RESET_FAULT, "Reset & Resume", true)
            )

            FsmState.STATE_IDLE -> SmartAdvisorState(
                headline = "Water Level Healthy",
                guidanceText = "Tank is at ${telemetry.levelPercent}% with house supply open. Automatic refill will start if it drops to 40%.",
                etaLabel = "Auto-care ready",
                tone = SmartAdvisorTone.HEALTHY,
                primaryAction = if (telemetry.levelPercent < 100) {
                    SmartActionSpec(SmartQuickAction.SAFE_TOP_UP, "Safe Top-Up Now", true)
                } else null
            )
        }
    }

    /**
     * Estimates friendly remaining fill time based on remaining percentage and live YF-S201 flow rate.
     */
    fun estimateFillMinutes(levelPercent: Int, flowLpm: Float): String? {
        if (levelPercent >= 100 || flowLpm < 0.3f) return null
        val remainingLiters = ((100 - levelPercent).coerceIn(1, 100) / 100f) * REFERENCE_TANK_LITERS
        val mins = ceil(remainingLiters / flowLpm).toInt().coerceIn(1, 240)
        return if (mins < 60) {
            "Est. ~$mins min to full"
        } else {
            val hrs = mins / 60
            val rem = mins % 60
            if (rem == 0) "Est. ~${hrs}h to full" else "Est. ~${hrs}h ${rem}m to full"
        }
    }

    /**
     * Translates raw SCADA activity logs into friendly plain-English sentences for Simple Mode.
     */
    fun humanizeLogMessage(rawMessage: String): String {
        val msg = rawMessage.trim()
        return when {
            msg.contains("STATE_FULL", ignoreCase = true) ->
                "Tank reached 100% Full — pump shut off automatically."
            msg.contains("STATE_FILLING", ignoreCase = true) ->
                "Automatic tank refill started."
            msg.contains("STATE_THROTTLING", ignoreCase = true) ->
                "Tank nearly full — slowing fill speed for a smooth stop."
            msg.contains("STATE_CRITICAL_LOW", ignoreCase = true) || msg.contains("CRITICAL LOW", ignoreCase = true) ->
                "Water dropped below 20% — refilling now and pausing house outlet."
            msg.contains("DRY-RUN FAULT", ignoreCase = true) || msg.contains("STATE_DRY_RUN_FAULT", ignoreCase = true) ->
                "Safety shutoff: pump paused because no water flow was detected."
            msg.contains("PROBE_WIRING_FAULT", ignoreCase = true) ->
                "Water level sensor mismatch detected — filling paused safely."
            msg.contains("STATE_MANUAL_OVERRIDE", ignoreCase = true) ->
                "Switched to Manual Control mode."
            msg.contains("STATE_IDLE", ignoreCase = true) ->
                "Tank resting in automatic standby."
            msg.contains("STATE_BOOT", ignoreCase = true) ->
                "Tank controller restarted and running safety check."
            msg.contains("STOP ALL", ignoreCase = true) ->
                "Emergency Stop pressed — pump and valves shut off."
            msg.contains("TX Command: AUTO", ignoreCase = true) ->
                "Switched back to Automatic Care."
            msg.contains("TX Command: RESET", ignoreCase = true) ->
                "Cleared safety alert and requested resume."
            msg.contains("Dead-Head Guard", ignoreCase = true) ->
                "Pump protection prevented an unsafe valve/motor combination."
            msg.contains("Cloud Loopback", ignoreCase = true) ->
                "Cloud connection test succeeded."
            msg.contains("Simulated ESP32 Wi-Fi drop", ignoreCase = true) ->
                "Demo Mode simulated a temporary Wi-Fi disconnect."
            msg.contains("Simulated ESP32 Wi-Fi link restored", ignoreCase = true) ->
                "Demo Mode connection restored."
            msg.startsWith("TX Command:", ignoreCase = true) ->
                "Sent action: ${msg.removePrefix("TX Command:").trim()}"
            else -> msg
        }
    }
}
