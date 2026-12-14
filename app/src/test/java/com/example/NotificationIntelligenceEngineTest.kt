package com.example

import com.example.data.models.ActiveLinkSource
import com.example.data.models.FaultCode
import com.example.data.models.FaultStatus
import com.example.data.models.FsmState
import com.example.data.models.RelayStates
import com.example.data.models.TankCalibration
import com.example.data.models.TelemetryData
import com.example.data.models.WatchdogState
import com.example.data.preferences.NotificationPreferences
import com.example.notifications.LiveActivityDecision
import com.example.notifications.NotificationCategory
import com.example.notifications.NotificationIntelligenceEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationIntelligenceEngineTest {

    private val defaultCal = TankCalibration(
        tankHeightCm = 68f,
        blindSpotCm = 22f,
        tankCapacityLiters = 500f,
        autoFillStartPct = 30f,
        autoFillStopPct = 95f
    )

    private val defaultPrefs = NotificationPreferences(
        criticalEnabled = true,
        liveActivityEnabled = true,
        milestonesEnabled = true,
        systemSyncEnabled = true,
        smartAdvisorEnabled = true,
        quietHoursEnabled = false
    )

    private val onlineWatchdog = WatchdogState(isOffline = false, staleSeconds = 0L)

    private fun sampleTelemetry(
        levelPct: Float = 60f,
        distanceCm: Float = 40.4f,
        flowRateLpm: Float = 0f,
        fsmState: FsmState = FsmState.IDLE,
        relays: RelayStates = RelayStates(),
        fault: FaultStatus = FaultStatus()
    ): TelemetryData = TelemetryData(
        levelPercent = levelPct,
        smoothedLevelPercent = levelPct,
        distanceCm = distanceCm,
        waterDepthCm = (defaultCal.tankHeightCm - distanceCm).coerceAtLeast(0f),
        volumeLiters = (levelPct / 100f) * defaultCal.tankCapacityLiters,
        flowRateLpm = flowRateLpm,
        fsmState = fsmState,
        relays = relays,
        faults = fault
    )

    @Test
    fun faultTransition_firesOnceAndDoesNotSpamOnSteadyTicks() {
        val engine = NotificationIntelligenceEngine()
        // Seed healthy state
        val seed = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 1_000L,
            minuteOfDay = 720
        )
        assertTrue(seed.events.isEmpty())

        val dryRunTelemetry = sampleTelemetry(
            fault = FaultStatus(active = true, code = FaultCode.DRY_RUN_FAULT, message = "Pump dry run")
        )
        // Edge transition NONE -> DRY_RUN_FAULT fires exactly once
        val firstTrip = engine.evaluateTelemetry(
            telemetry = dryRunTelemetry,
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 2_000L,
            minuteOfDay = 720
        )
        assertEquals(1, firstTrip.events.size)
        assertEquals(NotificationCategory.CRITICAL, firstTrip.events.first().category)
        assertEquals(FaultCode.DRY_RUN_FAULT.wireName, firstTrip.events.first().faultCode)

        // Steady 1 Hz ticks while fault remains active must emit ZERO duplicate notifications
        for (tick in 1..15) {
            val steady = engine.evaluateTelemetry(
                telemetry = dryRunTelemetry,
                calibration = defaultCal,
                watchdog = onlineWatchdog,
                activeLink = ActiveLinkSource.CLOUD_SYNC,
                prefs = defaultPrefs,
                nowMs = 2_000L + tick * 1_000L,
                minuteOfDay = 720
            )
            assertTrue("Expected zero spam on tick $tick", steady.events.isEmpty())
        }
    }

    @Test
    fun lowWaterThreshold_enforcesThreePercentDeadbandHysteresis() {
        val engine = NotificationIntelligenceEngine(warningCooldownMs = 0L)
        // Seed at 50% (above 30% low threshold)
        engine.evaluateTelemetry(
            telemetry = sampleTelemetry(levelPct = 50f),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 1_000L,
            minuteOfDay = 720
        )

        // Drop to 29% -> fires Low Water Warning once
        val firstDrop = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(levelPct = 29f),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 2_000L,
            minuteOfDay = 720
        )
        assertTrue(firstDrop.events.any { it.dedupKey == "MILESTONE_LOW_WATER" })

        // Ripple up to 31.5% (still below 30% + 3% = 33% re-arm deadband) and drop back to 29.5%
        val rippleUp = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(levelPct = 31.5f),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 3_000L,
            minuteOfDay = 720
        )
        assertTrue(rippleUp.events.isEmpty())

        val rippleDown = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(levelPct = 29.5f),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 4_000L,
            minuteOfDay = 720
        )
        assertFalse(
            "Ripple inside ±3% deadband must NOT re-trigger low water",
            rippleDown.events.any { it.dedupKey == "MILESTONE_LOW_WATER" }
        )

        // Recover to 34% (>= 33% re-arm) and drop again -> should trigger cleanly
        engine.evaluateTelemetry(
            telemetry = sampleTelemetry(levelPct = 34f),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 5_000L,
            minuteOfDay = 720
        )
        val secondDrop = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(levelPct = 28f),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 6_000L,
            minuteOfDay = 720
        )
        assertTrue(secondDrop.events.any { it.dedupKey == "MILESTONE_LOW_WATER" })
    }

    @Test
    fun cloudLanFailover_debouncesRapidFlipFlopsWithin30Seconds() {
        val engine = NotificationIntelligenceEngine()
        val baseTime = 100_000L

        // Seed on Cloud Sync
        engine.evaluateTelemetry(
            telemetry = sampleTelemetry(),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = baseTime,
            minuteOfDay = 720
        )

        // Failover to Local LAN -> notifies
        val failover = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.LOCAL_LAN,
            prefs = defaultPrefs,
            nowMs = baseTime + 5_000L,
            minuteOfDay = 720
        )
        assertTrue(failover.events.any { it.dedupKey == "SYNC_FAILOVER_LAN" })

        // Flip back to Cloud 10s later (inside 30s debounce) -> suppressed
        val rapidReturn = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = baseTime + 15_000L,
            minuteOfDay = 720
        )
        assertTrue("Expected flip-flop inside 30s debounce to be suppressed", rapidReturn.events.isEmpty())

        // After 31s from last notification, switching to LAN notifies again
        val laterFailover = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.LOCAL_LAN,
            prefs = defaultPrefs,
            nowMs = baseTime + 36_000L,
            minuteOfDay = 720
        )
        assertTrue(laterFailover.events.any { it.dedupKey == "SYNC_FAILOVER_LAN" })
    }

    @Test
    fun quietHours_wrapsAcrossMidnightAndHonorsCriticalOverride() {
        val start = 22 * 60 + 30 // 22:30
        val end = 6 * 60 + 30    // 06:30

        assertTrue(NotificationIntelligenceEngine.isWithinQuietHours(23 * 60, start, end))
        assertTrue(NotificationIntelligenceEngine.isWithinQuietHours(2 * 60, start, end))
        assertFalse(NotificationIntelligenceEngine.isWithinQuietHours(14 * 60, start, end))
        assertFalse(NotificationIntelligenceEngine.isWithinQuietHours(6 * 60 + 30, start, end))

        val quietWithOverride = defaultPrefs.copy(
            quietHoursEnabled = true,
            quietStartMinutes = start,
            quietEndMinutes = end,
            criticalOverridesQuietHours = true
        )
        val engine = NotificationIntelligenceEngine()
        engine.evaluateTelemetry(
            telemetry = sampleTelemetry(fsmState = FsmState.IDLE),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = quietWithOverride,
            nowMs = 1_000L,
            minuteOfDay = 2 * 60
        )

        // Normal milestone (Auto-Fill started) at 02:00 must be suppressed
        val fillStartAtNight = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(fsmState = FsmState.FILLING, relays = RelayStates(inValve = true, pump = true)),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = quietWithOverride,
            nowMs = 2_000L,
            minuteOfDay = 2 * 60
        )
        assertTrue("Non-critical milestone should be suppressed during Quiet Hours", fillStartAtNight.events.isEmpty())

        // Critical fault at 02:00 MUST bypass Quiet Hours when override is ON
        val criticalAtNight = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(
                fault = FaultStatus(active = true, code = FaultCode.OVERFLOW_RISK, message = "Overflow danger")
            ),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = quietWithOverride,
            nowMs = 3_000L,
            minuteOfDay = 2 * 60
        )
        assertEquals(1, criticalAtNight.events.size)
        assertEquals(NotificationCategory.CRITICAL, criticalAtNight.events.first().category)
    }

    @Test
    fun liveActivity_throttlesSteadyTicksAndDismissesOnCompletion() {
        val engine = NotificationIntelligenceEngine()
        val filling60 = sampleTelemetry(
            levelPct = 60f,
            flowRateLpm = 4.8f,
            fsmState = FsmState.FILLING,
            relays = RelayStates(inValve = true, pump = true)
        )

        val startDecision = engine.evaluateTelemetry(
            telemetry = filling60,
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 1_000L,
            minuteOfDay = 720
        ).liveActivity
        assertTrue(startDecision is LiveActivityDecision.ShowOrUpdate)
        assertEquals(60, (startDecision as LiveActivityDecision.ShowOrUpdate).state.levelPercent)

        // Same percent 1s later (< 3s interval) -> Unchanged
        val unchangedDecision = engine.evaluateTelemetry(
            telemetry = filling60,
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 2_000L,
            minuteOfDay = 720
        ).liveActivity
        assertTrue(unchangedDecision is LiveActivityDecision.Unchanged)

        // Percent changes to 62% -> ShowOrUpdate
        val updatedDecision = engine.evaluateTelemetry(
            telemetry = filling60.copy(levelPercent = 62f, smoothedLevelPercent = 62f),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 2_500L,
            minuteOfDay = 720
        ).liveActivity
        assertTrue(updatedDecision is LiveActivityDecision.ShowOrUpdate)
        assertEquals(62, (updatedDecision as LiveActivityDecision.ShowOrUpdate).state.levelPercent)

        // Tank reaches FULL -> Dismiss ongoing progress notification & emit completion milestone
        val doneEval = engine.evaluateTelemetry(
            telemetry = sampleTelemetry(levelPct = 95f, fsmState = FsmState.FULL, relays = RelayStates()),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 3_500L,
            minuteOfDay = 720
        )
        assertTrue(doneEval.liveActivity is LiveActivityDecision.Dismiss)
        assertTrue(doneEval.events.any { it.dedupKey == "MILESTONE_TANK_FULL" })
    }

    @Test
    fun smartAdvisor_detectsUnexpectedContinuousFlowWithAllValvesOff() {
        val engine = NotificationIntelligenceEngine()
        engine.evaluateTelemetry(
            telemetry = sampleTelemetry(flowRateLpm = 0f),
            calibration = defaultCal,
            watchdog = onlineWatchdog,
            activeLink = ActiveLinkSource.CLOUD_SYNC,
            prefs = defaultPrefs,
            nowMs = 1_000L,
            minuteOfDay = 720
        )

        val leakSample = sampleTelemetry(flowRateLpm = 1.2f, relays = RelayStates())
        assertTrue(
            engine.evaluateTelemetry(leakSample, defaultCal, onlineWatchdog, ActiveLinkSource.CLOUD_SYNC, defaultPrefs, 2_000L, 720).events.isEmpty()
        )
        assertTrue(
            engine.evaluateTelemetry(leakSample, defaultCal, onlineWatchdog, ActiveLinkSource.CLOUD_SYNC, defaultPrefs, 3_000L, 720).events.isEmpty()
        )
        val thirdTick = engine.evaluateTelemetry(leakSample, defaultCal, onlineWatchdog, ActiveLinkSource.CLOUD_SYNC, defaultPrefs, 4_000L, 720)
        assertTrue(thirdTick.events.any { it.dedupKey == "ADVISOR_POSSIBLE_LEAK" })
    }
}
