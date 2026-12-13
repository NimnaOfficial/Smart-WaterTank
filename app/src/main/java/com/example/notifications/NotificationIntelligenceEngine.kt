package com.example.notifications

import com.example.data.models.ActiveLinkSource
import com.example.data.models.FaultCode
import com.example.data.models.FsmState
import com.example.data.models.SmartTankAdvisor
import com.example.data.models.TankCalibration
import com.example.data.models.TelemetryData
import com.example.data.models.WatchdogState
import com.example.data.preferences.NotificationPreferences
import kotlin.math.abs
import kotlin.math.roundToInt

data class IntelligenceEvaluation(
    val events: List<NotificationEvent>,
    val liveActivity: LiveActivityDecision
)

/**
 * Pure, unit-testable anti-spam notification intelligence engine sitting between
 * 1 Hz ESP32 telemetry streams and Android notification delivery:
 * - State-edge transition detection (never spams steady states)
 * - ±3% level-threshold deadband hysteresis
 * - Per-type cooldowns (5 min warning cooldown, 30s Cloud/LAN flip-flop debounce)
 * - Quiet Hours schedule (with midnight wraparound & Critical Safety override)
 * - Live Fill/Drain determinate progress bar throttling
 */
class NotificationIntelligenceEngine(
    private val warningCooldownMs: Long = DEFAULT_WARNING_COOLDOWN_MS,
    private val linkDebounceMs: Long = DEFAULT_LINK_DEBOUNCE_MS,
    private val liveProgressMinIntervalMs: Long = DEFAULT_LIVE_PROGRESS_MIN_INTERVAL_MS
) {
    private var hasSeededTelemetry = false
    private var lastFaultCode: FaultCode = FaultCode.NONE
    private var lastFsmState: FsmState = FsmState.IDLE
    private var lastOfflineState: Boolean = false
    private var lastLinkSource: ActiveLinkSource = ActiveLinkSource.OFFLINE
    private var lastLinkNotifiedMs: Long = 0L

    // Hysteresis arm flags (±3% deadband)
    private var lowWaterArmed: Boolean = true
    private var criticalLowArmed: Boolean = true
    private var dailySummaryReportedBucket: Int = 0
    private var usageSpikeReportedToday: Boolean = false

    // Leak & noise detection trackers
    private var unexpectedFlowStreak: Int = 0
    private var lastIdleDistanceCm: Float? = null
    private var noisyReadingStreak: Int = 0

    // Live activity throttling
    private var lastLiveActive: Boolean = false
    private var lastLiveFilling: Boolean = false
    private var lastLivePercent: Int = -1
    private var lastLiveUpdateMs: Long = 0L

    // Per-dedupKey last emitted timestamp
    private val cooldownLedger = mutableMapOf<String, Long>()

    fun reset() {
        hasSeededTelemetry = false
        lastFaultCode = FaultCode.NONE
        lastFsmState = FsmState.IDLE
        lastOfflineState = false
        lastLinkSource = ActiveLinkSource.OFFLINE
        lastLinkNotifiedMs = 0L
        lowWaterArmed = true
        criticalLowArmed = true
        dailySummaryReportedBucket = 0
        usageSpikeReportedToday = false
        unexpectedFlowStreak = 0
        lastIdleDistanceCm = null
        noisyReadingStreak = 0
        lastLiveActive = false
        lastLiveFilling = false
        lastLivePercent = -1
        lastLiveUpdateMs = 0L
        cooldownLedger.clear()
    }

    fun evaluateTelemetry(
        telemetry: TelemetryData,
        calibration: TankCalibration,
        watchdog: WatchdogState,
        activeLink: ActiveLinkSource,
        prefs: NotificationPreferences,
        nowMs: Long,
        minuteOfDay: Int
    ): IntelligenceEvaluation {
        val candidates = mutableListOf<NotificationEvent>()
        val snapshotPill = formatTelemetryPill(telemetry)
        val activeFault = telemetry.effectiveFault(calibration)
        val currentFaultCode = if (activeFault.active) activeFault.code else FaultCode.NONE

        if (!hasSeededTelemetry) {
            hasSeededTelemetry = true
            lastFaultCode = FaultCode.NONE
            lastFsmState = telemetry.fsmState
            lastOfflineState = watchdog.isOffline
            lastLinkSource = activeLink
            lowWaterArmed = telemetry.levelPercent > calibration.autoFillStartPct
            criticalLowArmed = telemetry.levelPercent > CRITICAL_LOW_THRESHOLD_PCT
            // Immediately alert if first live packet already carries an active fault
            if (currentFaultCode != FaultCode.NONE) {
                lastFaultCode = currentFaultCode
                candidates += buildFaultEvent(currentFaultCode, activeFault.displayMessage(), snapshotPill, nowMs)
            }
            val liveDecision = evaluateLiveActivity(telemetry, calibration, watchdog.isOffline, prefs, nowMs)
            return IntelligenceEvaluation(
                events = filterByPrefsCooldownAndQuietHours(candidates, prefs, nowMs, minuteOfDay),
                liveActivity = liveDecision
            )
        }

        // 1. Critical Safety Fault Edge Transition (NONE -> Fault, or Fault A -> Fault B)
        if (currentFaultCode != FaultCode.NONE && currentFaultCode != lastFaultCode) {
            candidates += buildFaultEvent(currentFaultCode, activeFault.displayMessage(), snapshotPill, nowMs)
        }
        lastFaultCode = currentFaultCode

        // 2. ESP32 Watchdog Offline Edge (online -> offline)
        if (watchdog.isOffline && !lastOfflineState) {
            val ago = if (watchdog.staleSeconds > 0L) "Last seen ${watchdog.staleSeconds}s ago." else "Heartbeat timed out (>10s)."
            candidates += NotificationEvent(
                dedupKey = "CRITICAL_ESP32_OFFLINE",
                title = "ESP32 Hardware Offline",
                body = "$ago Relay switches are locked in safe mode until connection resumes.",
                category = NotificationCategory.CRITICAL,
                severity = NotificationSeverity.CRITICAL,
                telemetrySnapshot = snapshotPill,
                faultCode = "ESP32_OFFLINE",
                targetTab = NotificationTargetTab.SETTINGS,
                inlineAction = NotificationInlineAction.VIEW,
                timestampMs = nowMs,
                isActiveCritical = true
            )
        }
        lastOfflineState = watchdog.isOffline

        // 3. FSM Water Cycle Milestones (Start Filling / Reached Full / Drain Finished)
        if (!watchdog.isOffline) {
            if (telemetry.fsmState == FsmState.FILLING && lastFsmState != FsmState.FILLING) {
                candidates += NotificationEvent(
                    dedupKey = "MILESTONE_FILL_STARTED",
                    title = "Auto-Fill Cycle Started",
                    body = "Filling tank from ${telemetry.levelPercent.roundToInt()}% toward ${calibration.autoFillStopPct.roundToInt()}% target.",
                    category = NotificationCategory.WATER_CYCLES,
                    severity = NotificationSeverity.DEFAULT,
                    telemetrySnapshot = snapshotPill,
                    targetTab = NotificationTargetTab.DASHBOARD,
                    inlineAction = NotificationInlineAction.STOP_PUMP,
                    timestampMs = nowMs,
                    isActiveCritical = false
                )
            } else if (
                (telemetry.fsmState == FsmState.FULL && lastFsmState != FsmState.FULL) ||
                (lastFsmState == FsmState.FILLING && telemetry.levelPercent >= calibration.autoFillStopPct && telemetry.fsmState != FsmState.FAULT)
            ) {
                candidates += NotificationEvent(
                    dedupKey = "MILESTONE_TANK_FULL",
                    title = "Tank Reached Full",
                    body = "${telemetry.levelPercent.roundToInt()}% • ${telemetry.volumeLiters.roundToInt()} L ready. Pump and inlet valve shut off safely.",
                    category = NotificationCategory.WATER_CYCLES,
                    severity = NotificationSeverity.DEFAULT,
                    telemetrySnapshot = snapshotPill,
                    targetTab = NotificationTargetTab.DASHBOARD,
                    inlineAction = NotificationInlineAction.VIEW,
                    timestampMs = nowMs,
                    isActiveCritical = false
                )
            }
            lastFsmState = telemetry.fsmState

            // 4. Water Level Thresholds with ±3% Deadband Hysteresis
            val lowTrigger = calibration.autoFillStartPct
            val lowRearm = (lowTrigger + HYSTERESIS_DEADBAND_PCT).coerceAtMost(98f)
            if (!lowWaterArmed && telemetry.levelPercent >= lowRearm) {
                lowWaterArmed = true
            } else if (lowWaterArmed && telemetry.levelPercent <= lowTrigger && telemetry.levelPercent > CRITICAL_LOW_THRESHOLD_PCT) {
                lowWaterArmed = false
                candidates += NotificationEvent(
                    dedupKey = "MILESTONE_LOW_WATER",
                    title = "Low Water Warning",
                    body = "Tank dropped to ${telemetry.levelPercent.roundToInt()}% (${telemetry.volumeLiters.roundToInt()} L). Auto-fill threshold (${lowTrigger.roundToInt()}%) reached.",
                    category = NotificationCategory.WATER_CYCLES,
                    severity = NotificationSeverity.HIGH,
                    telemetrySnapshot = snapshotPill,
                    targetTab = NotificationTargetTab.DASHBOARD,
                    inlineAction = NotificationInlineAction.VIEW,
                    timestampMs = nowMs,
                    isActiveCritical = false
                )
            }

            val critRearm = CRITICAL_LOW_THRESHOLD_PCT + HYSTERESIS_DEADBAND_PCT
            if (!criticalLowArmed && telemetry.levelPercent >= critRearm) {
                criticalLowArmed = true
            } else if (criticalLowArmed && telemetry.levelPercent <= CRITICAL_LOW_THRESHOLD_PCT && telemetry.distanceCm > 0f) {
                criticalLowArmed = false
                candidates += NotificationEvent(
                    dedupKey = "MILESTONE_CRITICAL_LOW",
                    title = "Critical Low Reserve (${telemetry.levelPercent.roundToInt()}%)",
                    body = "Only ${telemetry.volumeLiters.roundToInt()} L remaining. Verify supply or start a manual fill.",
                    category = NotificationCategory.WATER_CYCLES,
                    severity = NotificationSeverity.HIGH,
                    telemetrySnapshot = snapshotPill,
                    targetTab = NotificationTargetTab.DASHBOARD,
                    inlineAction = NotificationInlineAction.VIEW,
                    timestampMs = nowMs,
                    isActiveCritical = false
                )
            }

            // 5. Daily Water Summary Milestone (every 250 L milestone)
            val dailyBucket = (telemetry.dailyTotalLiters / 250f).toInt()
            if (dailyBucket >= 1 && dailyBucket > dailySummaryReportedBucket) {
                dailySummaryReportedBucket = dailyBucket
                candidates += NotificationEvent(
                    dedupKey = "MILESTONE_DAILY_SUMMARY_$dailyBucket",
                    title = "Daily Water Summary",
                    body = "Total water transferred today reached ${telemetry.dailyTotalLiters.roundToInt()} L across active cycles.",
                    category = NotificationCategory.WATER_CYCLES,
                    severity = NotificationSeverity.INFO,
                    telemetrySnapshot = snapshotPill,
                    targetTab = NotificationTargetTab.ANALYTICS,
                    inlineAction = NotificationInlineAction.VIEW,
                    timestampMs = nowMs,
                    isActiveCritical = false
                )
            }

            // 6. Smart Advisor: Abnormal Continuous Flow / Possible Leak
            val allActuatorsOff = !telemetry.relays.pump && !telemetry.relays.inValve && !telemetry.relays.outValve
            if (allActuatorsOff && telemetry.flowRateLpm >= LEAK_FLOW_THRESHOLD_LPM) {
                unexpectedFlowStreak++
                if (unexpectedFlowStreak >= LEAK_STREAK_TICKS) {
                    unexpectedFlowStreak = 0
                    candidates += NotificationEvent(
                        dedupKey = "ADVISOR_POSSIBLE_LEAK",
                        title = "Possible Leak Detected",
                        body = "YF-S201 detected ${"%.1f".format(telemetry.flowRateLpm)} L/min continuous flow while all valves and pump are OFF.",
                        category = NotificationCategory.SMART_ADVISOR,
                        severity = NotificationSeverity.HIGH,
                        telemetrySnapshot = snapshotPill,
                        targetTab = NotificationTargetTab.ANALYTICS,
                        inlineAction = NotificationInlineAction.STOP_PUMP,
                        timestampMs = nowMs,
                        isActiveCritical = false
                    )
                }
            } else {
                unexpectedFlowStreak = 0
            }

            // 7. Smart Advisor: High Daily Usage Spike (> 1.5x tank capacity)
            val spikeThreshold = (calibration.tankCapacityLiters * 1.5f).coerceAtLeast(300f)
            if (!usageSpikeReportedToday && telemetry.dailyTotalLiters >= spikeThreshold) {
                usageSpikeReportedToday = true
                candidates += NotificationEvent(
                    dedupKey = "ADVISOR_USAGE_SPIKE",
                    title = "Unusual Daily Usage Spike",
                    body = "Daily throughput (${telemetry.dailyTotalLiters.roundToInt()} L) exceeded 150% of tank capacity (${calibration.tankCapacityLiters.roundToInt()} L).",
                    category = NotificationCategory.SMART_ADVISOR,
                    severity = NotificationSeverity.DEFAULT,
                    telemetrySnapshot = snapshotPill,
                    targetTab = NotificationTargetTab.ANALYTICS,
                    inlineAction = NotificationInlineAction.VIEW,
                    timestampMs = nowMs,
                    isActiveCritical = false
                )
            }

            // 8. Smart Advisor: Ultrasonic Reading Noise Warning (rapid jitter while idle)
            if (allActuatorsOff && telemetry.distanceCm > 0f) {
                val prevDist = lastIdleDistanceCm
                if (prevDist != null && abs(telemetry.distanceCm - prevDist) >= ULTRASONIC_NOISE_DELTA_CM) {
                    noisyReadingStreak++
                    if (noisyReadingStreak >= 2) {
                        noisyReadingStreak = 0
                        candidates += NotificationEvent(
                            dedupKey = "ADVISOR_ULTRASONIC_NOISE",
                            title = "Ultrasonic Signal Noise",
                            body = "AJ-SR04T readings jumped ${"%.1f".format(abs(telemetry.distanceCm - prevDist))} cm while idle. Check probe mounting or condensation.",
                            category = NotificationCategory.SMART_ADVISOR,
                            severity = NotificationSeverity.INFO,
                            telemetrySnapshot = snapshotPill,
                            targetTab = NotificationTargetTab.DASHBOARD,
                            inlineAction = NotificationInlineAction.VIEW,
                            timestampMs = nowMs,
                            isActiveCritical = false
                        )
                    }
                } else {
                    noisyReadingStreak = 0
                }
                lastIdleDistanceCm = telemetry.distanceCm
            } else {
                lastIdleDistanceCm = null
                noisyReadingStreak = 0
            }
        }

        // 9. Cloud <-> Local LAN Automatic Failover / Restore with 30s Debounce
        if (activeLink != lastLinkSource && activeLink != ActiveLinkSource.OFFLINE && lastLinkSource != ActiveLinkSource.OFFLINE) {
            val withinDebounce = (nowMs - lastLinkNotifiedMs) < linkDebounceMs
            if (!withinDebounce) {
                if (lastLinkSource == ActiveLinkSource.CLOUD_SYNC && activeLink == ActiveLinkSource.LOCAL_LAN) {
                    lastLinkNotifiedMs = nowMs
                    candidates += NotificationEvent(
                        dedupKey = "SYNC_FAILOVER_LAN",
                        title = "Switched to Local LAN Failover",
                        body = "Cloud heartbeat stalled. Connected seamlessly to ESP32 over local Wi-Fi.",
                        category = NotificationCategory.SYSTEM_SYNC,
                        severity = NotificationSeverity.INFO,
                        telemetrySnapshot = snapshotPill,
                        targetTab = NotificationTargetTab.SETTINGS,
                        inlineAction = NotificationInlineAction.VIEW,
                        timestampMs = nowMs,
                        isActiveCritical = false
                    )
                } else if (lastLinkSource == ActiveLinkSource.LOCAL_LAN && activeLink == ActiveLinkSource.CLOUD_SYNC) {
                    lastLinkNotifiedMs = nowMs
                    candidates += NotificationEvent(
                        dedupKey = "SYNC_CLOUD_RESTORED",
                        title = "Cloud Sync Restored",
                        body = "Firebase Cloud telemetry resumed; Local LAN failover socket closed cleanly.",
                        category = NotificationCategory.SYSTEM_SYNC,
                        severity = NotificationSeverity.INFO,
                        telemetrySnapshot = snapshotPill,
                        targetTab = NotificationTargetTab.SETTINGS,
                        inlineAction = NotificationInlineAction.VIEW,
                        timestampMs = nowMs,
                        isActiveCritical = false
                    )
                }
            }
        }
        if (activeLink != ActiveLinkSource.OFFLINE) {
            lastLinkSource = activeLink
        }

        val filtered = filterByPrefsCooldownAndQuietHours(candidates, prefs, nowMs, minuteOfDay)
        val liveDecision = evaluateLiveActivity(telemetry, calibration, watchdog.isOffline, prefs, nowMs)
        return IntelligenceEvaluation(events = filtered, liveActivity = liveDecision)
    }

    /**
     * Evaluates discrete out-of-band events (e.g., Calibration Confirmed, Command ACK Timeout 3500 ms).
     */
    fun evaluateExplicitEvent(
        event: NotificationEvent,
        prefs: NotificationPreferences,
        nowMs: Long,
        minuteOfDay: Int,
        bypassCooldown: Boolean = false
    ): NotificationEvent? {
        if (!isCategoryEnabled(event.category, prefs)) return null
        if (!bypassCooldown && isInCooldown(event.dedupKey, event.category, nowMs)) return null
        if (shouldSuppressForQuietHours(event.category, prefs, minuteOfDay)) return null
        cooldownLedger[event.dedupKey] = nowMs
        return event
    }

    private fun evaluateLiveActivity(
        telemetry: TelemetryData,
        calibration: TankCalibration,
        isOffline: Boolean,
        prefs: NotificationPreferences,
        nowMs: Long
    ): LiveActivityDecision {
        val isFilling = telemetry.fsmState == FsmState.FILLING || telemetry.relays.pump
        val isDraining = !isFilling && (telemetry.fsmState == FsmState.DRAINING || telemetry.relays.outValve)
        val shouldShow = prefs.liveActivityEnabled && !isOffline && !telemetry.effectiveFault(calibration).active && (isFilling || isDraining)

        if (!shouldShow) {
            return if (lastLiveActive) {
                lastLiveActive = false
                lastLivePercent = -1
                LiveActivityDecision.Dismiss
            } else {
                LiveActivityDecision.Unchanged
            }
        }

        val pct = telemetry.smoothedLevelPercent.roundToInt().coerceIn(0, 100)
        val stateChanged = !lastLiveActive || lastLiveFilling != isFilling
        val percentChanged = pct != lastLivePercent
        val intervalElapsed = (nowMs - lastLiveUpdateMs) >= liveProgressMinIntervalMs

        if (!stateChanged && !percentChanged && !intervalElapsed) {
            return LiveActivityDecision.Unchanged
        }

        val etaMin = SmartTankAdvisor.estimateMinutesRemaining(
            levelPercent = telemetry.levelPercent,
            flowRateLpm = telemetry.flowRateLpm,
            calibration = calibration,
            isFilling = isFilling,
            isDraining = isDraining
        )
        val etaLabel = etaMin?.let {
            if (isFilling) "~$it min to full" else "~$it min left"
        }

        lastLiveActive = true
        lastLiveFilling = isFilling
        lastLivePercent = pct
        lastLiveUpdateMs = nowMs

        return LiveActivityDecision.ShowOrUpdate(
            LiveActivityState(
                isFilling = isFilling,
                levelPercent = pct,
                volumeLiters = telemetry.volumeLiters.roundToInt(),
                flowRateLpm = telemetry.flowRateLpm,
                etaLabel = etaLabel
            )
        )
    }

    private fun filterByPrefsCooldownAndQuietHours(
        candidates: List<NotificationEvent>,
        prefs: NotificationPreferences,
        nowMs: Long,
        minuteOfDay: Int
    ): List<NotificationEvent> {
        if (candidates.isEmpty()) return emptyList()
        val result = mutableListOf<NotificationEvent>()
        for (event in candidates) {
            if (!isCategoryEnabled(event.category, prefs)) continue
            if (isInCooldown(event.dedupKey, event.category, nowMs)) continue
            if (shouldSuppressForQuietHours(event.category, prefs, minuteOfDay)) continue
            cooldownLedger[event.dedupKey] = nowMs
            result += event
        }
        return result
    }

    private fun isCategoryEnabled(category: NotificationCategory, prefs: NotificationPreferences): Boolean {
        return when (category) {
            NotificationCategory.CRITICAL -> prefs.criticalEnabled
            NotificationCategory.WATER_CYCLES -> prefs.milestonesEnabled
            NotificationCategory.SYSTEM_SYNC -> prefs.systemSyncEnabled
            NotificationCategory.SMART_ADVISOR -> prefs.smartAdvisorEnabled
        }
    }

    private fun isInCooldown(dedupKey: String, category: NotificationCategory, nowMs: Long): Boolean {
        // Distinct critical fault edges should notify immediately; repeated identical key still guarded by short 10s dedup
        val requiredGap = when (category) {
            NotificationCategory.CRITICAL -> CRITICAL_DEDUP_MS
            NotificationCategory.SYSTEM_SYNC -> linkDebounceMs
            NotificationCategory.WATER_CYCLES, NotificationCategory.SMART_ADVISOR -> warningCooldownMs
        }
        val last = cooldownLedger[dedupKey] ?: return false
        return (nowMs - last) < requiredGap
    }

    private fun shouldSuppressForQuietHours(
        category: NotificationCategory,
        prefs: NotificationPreferences,
        minuteOfDay: Int
    ): Boolean {
        if (!prefs.quietHoursEnabled) return false
        if (!isWithinQuietHours(minuteOfDay, prefs.quietStartMinutes, prefs.quietEndMinutes)) return false
        if (category == NotificationCategory.CRITICAL && prefs.criticalOverridesQuietHours) return false
        return true
    }

    private fun buildFaultEvent(
        code: FaultCode,
        message: String,
        snapshotPill: String,
        nowMs: Long
    ): NotificationEvent {
        return NotificationEvent(
            dedupKey = "CRITICAL_${code.wireName}",
            title = code.title,
            body = message.ifBlank { code.defaultMessage },
            category = NotificationCategory.CRITICAL,
            severity = NotificationSeverity.CRITICAL,
            telemetrySnapshot = snapshotPill,
            faultCode = code.wireName,
            targetTab = NotificationTargetTab.CONTROLS,
            inlineAction = NotificationInlineAction.STOP_PUMP,
            timestampMs = nowMs,
            isActiveCritical = true
        )
    }

    companion object {
        const val HYSTERESIS_DEADBAND_PCT = 3.0f
        const val CRITICAL_LOW_THRESHOLD_PCT = 15.0f
        const val LEAK_FLOW_THRESHOLD_LPM = 0.4f
        const val LEAK_STREAK_TICKS = 3
        const val ULTRASONIC_NOISE_DELTA_CM = 8.0f
        const val DEFAULT_WARNING_COOLDOWN_MS = 5 * 60 * 1000L // 5 min
        const val DEFAULT_LINK_DEBOUNCE_MS = 30 * 1000L        // 30s
        const val CRITICAL_DEDUP_MS = 10 * 1000L               // 10s
        const val DEFAULT_LIVE_PROGRESS_MIN_INTERVAL_MS = 3_000L

        fun formatTelemetryPill(t: TelemetryData): String {
            return "${t.levelPercent.roundToInt()}% • ${"%.1f".format(t.flowRateLpm)} L/min"
        }

        /**
         * Evaluates whether [minuteOfDay] (0..1439) falls inside [startMin, endMin),
         * handling overnight wraparound (e.g., 22:30 -> 06:30) accurately.
         */
        fun isWithinQuietHours(minuteOfDay: Int, startMin: Int, endMin: Int): Boolean {
            val now = ((minuteOfDay % 1440) + 1440) % 1440
            val start = ((startMin % 1440) + 1440) % 1440
            val end = ((endMin % 1440) + 1440) % 1440
            if (start == end) return false
            return if (start < end) {
                now in start until end
            } else {
                now >= start || now < end
            }
        }
    }
}
