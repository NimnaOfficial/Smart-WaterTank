package com.example

import com.example.data.models.CommandGuardResult
import com.example.data.models.FsmState
import com.example.data.models.ProbeStates
import com.example.data.models.ScadaCommand
import com.example.data.models.ScadaSafetyEngine
import com.example.data.models.SmartAdvisorTone
import com.example.data.models.SmartQuickAction
import com.example.data.models.SmartTankAdvisor
import com.example.data.models.TelemetryData
import com.example.data.models.TransportMode
import com.example.data.models.WatchdogState
import com.example.network.AquaWebSocketClient
import com.example.network.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AquaIntelSafetyTest {

    // --- 1. ProbeStates: 4-probe vs 5-probe, p0 == null, and impossible wiring faults ---

    @Test
    fun `4-probe stepped level derivation matches BC547 thresholds`() {
        assertEquals(0, ProbeStates(p1 = false, p2 = false, p3 = false, p4 = false).derivedLevelPercent(false))
        assertEquals(20, ProbeStates(p1 = true, p2 = false, p3 = false, p4 = false).derivedLevelPercent(false))
        assertEquals(40, ProbeStates(p1 = true, p2 = true, p3 = false, p4 = false).derivedLevelPercent(false))
        assertEquals(75, ProbeStates(p1 = true, p2 = true, p3 = true, p4 = false).derivedLevelPercent(false))
        assertEquals(100, ProbeStates(p1 = true, p2 = true, p3 = true, p4 = true).derivedLevelPercent(false))
    }

    @Test
    fun `5-probe stepped level derivation includes 10 percent P0 checkpoint`() {
        val p0Only = ProbeStates(p0 = true, p1 = false, p2 = false, p3 = false, p4 = false)
        assertEquals(10, p0Only.derivedLevelPercent(useFiveProbes = true))
        assertEquals(0, p0Only.derivedLevelPercent(useFiveProbes = false))
    }

    @Test
    fun `omitted P0 in 5-probe mode marks channel unreported without false fault`() {
        val probes = ProbeStates(p0 = null, p1 = true, p2 = true, p3 = false, p4 = false)
        val channels = probes.orderedChannels(useFiveProbes = true)
        val p0Channel = channels.first { it.id == "P0" }

        assertFalse("Unreported P0 must have isReported=false", p0Channel.isReported)
        assertFalse("Unreported P0 must not fabricate a wet state from P1", p0Channel.isWet)
        assertFalse("Unreported P0 must not trigger a false wiring fault", probes.hasImpossibleWiringFault(true))
    }

    @Test
    fun `impossible wet-above-dry probe combination flags exact conflicting probes`() {
        val faultProbes = ProbeStates(p1 = true, p2 = false, p3 = true, p4 = false)
        assertTrue(faultProbes.hasImpossibleWiringFault(useFiveProbes = false))

        val channels = faultProbes.orderedChannels(useFiveProbes = false)
        val p1 = channels.first { it.id == "P1" }
        val p2 = channels.first { it.id == "P2" }
        val p3 = channels.first { it.id == "P3" }
        val p4 = channels.first { it.id == "P4" }

        assertFalse(p1.isFault)
        assertTrue("P2 (DRY under wet P3) must be flagged", p2.isFault)
        assertTrue("P3 (WET above dry P2) must be flagged", p3.isFault)
        assertFalse(p4.isFault)
        assertTrue(faultProbes.conflictingSummary(false).contains("P2"))
        assertTrue(faultProbes.conflictingSummary(false).contains("P3"))
    }

    @Test
    fun `5-probe P0 dry below P1 wet triggers fault only when 5-probe mode is enabled`() {
        val probes = ProbeStates(p0 = false, p1 = true, p2 = false, p3 = false, p4 = false)
        assertFalse(probes.hasImpossibleWiringFault(useFiveProbes = false))
        assertTrue(probes.hasImpossibleWiringFault(useFiveProbes = true))
    }

    // --- 2. TelemetryData: Mutually exclusive LED precedence ---

    @Test
    fun `Red LED strictly overrides Green LED at 100 percent during fault`() {
        val fullWithDryRun = TelemetryData(
            levelPercent = 100,
            probes = ProbeStates.forLevel(100, false),
            fsmState = FsmState.STATE_DRY_RUN_FAULT,
            dryRunFault = true
        )
        val dryRunLeds = fullWithDryRun.ledStatus(useFiveProbes = false)
        assertTrue(dryRunLeds.red)
        assertFalse("Green LED must NEVER light while Red LED is active", dryRunLeds.green)
        assertFalse(dryRunLeds.blue)

        val fullWithProbeFault = TelemetryData(
            levelPercent = 100,
            probes = ProbeStates(p1 = true, p2 = false, p3 = true, p4 = true),
            fsmState = FsmState.STATE_FULL,
            probeFault = false
        )
        val probeFaultLeds = fullWithProbeFault.ledStatus(useFiveProbes = false)
        assertTrue(probeFaultLeds.red)
        assertFalse("Green LED must NEVER light during impossible probe fault", probeFaultLeds.green)
        assertFalse(probeFaultLeds.blue)
    }

    @Test
    fun `Green and Blue LEDs are mutually exclusive in nominal and full states`() {
        val full = TelemetryData(
            levelPercent = 100,
            probes = ProbeStates.forLevel(100, false),
            fsmState = FsmState.STATE_FULL
        )
        val fullLeds = full.ledStatus(false)
        assertTrue(fullLeds.green)
        assertFalse(fullLeds.blue)
        assertFalse(fullLeds.red)

        val nominal = TelemetryData(
            levelPercent = 75,
            probes = ProbeStates.forLevel(75, false),
            fsmState = FsmState.STATE_THROTTLING
        )
        val nominalLeds = nominal.ledStatus(false)
        assertFalse(nominalLeds.green)
        assertTrue(nominalLeds.blue)
        assertFalse(nominalLeds.red)
    }

    // --- 3. AquaWebSocketClient.buildWebSocketUrl ---

    @Test
    fun `buildWebSocketUrl handles bare IP, ip-port, ws-ip, and ws-ip-port cleanly`() {
        assertEquals("ws://192.168.1.50:8765", AquaWebSocketClient.buildWebSocketUrl("192.168.1.50", 8765))
        assertEquals("ws://192.168.1.50:9000", AquaWebSocketClient.buildWebSocketUrl("192.168.1.50:9000", 8765))
        assertEquals("ws://192.168.1.50:8765", AquaWebSocketClient.buildWebSocketUrl("ws://192.168.1.50", 8765))
        assertEquals("ws://192.168.1.50:9000", AquaWebSocketClient.buildWebSocketUrl("ws://192.168.1.50:9000", 8765))
        assertEquals("wss://tank.local:8443/ws", AquaWebSocketClient.buildWebSocketUrl("wss://tank.local/ws", 8443))
    }

    // --- 4. Safety Interlocks: Bidirectional Dead-Head Guard, STOP ALL latch, PROBE_WIRING_FAULT lock ---

    @Test
    fun `bidirectional Dead-Head Guard blocks PUMP ON when IN closed and IN CLOSE when PUMP running`() {
        val manualInClosed = TelemetryData(
            fsmState = FsmState.STATE_MANUAL_OVERRIDE,
            inValve = false,
            pump = false
        )
        val pumpBlocked = ScadaSafetyEngine.validateCommand(ScadaCommand.PUMP_ON, manualInClosed, isOffline = false)
        assertTrue(pumpBlocked is CommandGuardResult.Blocked)
        assertTrue((pumpBlocked as CommandGuardResult.Blocked).toastMessage.contains("Open IN VALVE"))

        val manualPumpRunning = TelemetryData(
            fsmState = FsmState.STATE_MANUAL_OVERRIDE,
            inValve = true,
            pump = true
        )
        val inCloseBlocked = ScadaSafetyEngine.validateCommand(ScadaCommand.IN_CLOSE, manualPumpRunning, isOffline = false)
        assertTrue(inCloseBlocked is CommandGuardResult.Blocked)
        assertTrue((inCloseBlocked as CommandGuardResult.Blocked).toastMessage.contains("Stop PUMP before closing IN VALVE"))

        // Allowed once prerequisites are met
        val manualInOpenPumpOff = TelemetryData(
            fsmState = FsmState.STATE_MANUAL_OVERRIDE,
            inValve = true,
            pump = false
        )
        assertEquals(
            CommandGuardResult.Allowed,
            ScadaSafetyEngine.validateCommand(ScadaCommand.PUMP_ON, manualInOpenPumpOff, isOffline = false)
        )
        assertEquals(
            CommandGuardResult.Allowed,
            ScadaSafetyEngine.validateCommand(ScadaCommand.IN_CLOSE, manualInOpenPumpOff, isOffline = false)
        )
    }

    @Test
    fun `STOP ALL latches into STATE_MANUAL_OVERRIDE with all actuators OFF`() {
        val filling = TelemetryData(
            levelPercent = 20,
            probes = ProbeStates.forLevel(20, false),
            fsmState = FsmState.STATE_FILLING,
            inValve = true,
            outValve = true,
            pump = true,
            alarm = true,
            flowLPM = 4.6f
        )

        val stopped = ScadaSafetyEngine.applyEmergencyStopAll(filling, nowMs = 123456L)
        assertEquals(FsmState.STATE_MANUAL_OVERRIDE, stopped.fsmState)
        assertFalse(stopped.inValve)
        assertFalse(stopped.outValve)
        assertFalse(stopped.pump)
        assertFalse(stopped.alarm)
        assertEquals(0f, stopped.flowLPM, 0.001f)
        assertEquals(listOf("EMERGENCY STOP ALL", "LATCHED MANUAL OFF"), stopped.oledLines)

        assertTrue(ScadaSafetyEngine.isCommandReconciled(ScadaCommand.STOP_ALL, stopped, useFiveProbes = false))
        assertFalse(
            "STOP ALL must NOT reconcile if ESP32 dropped into auto STATE_IDLE",
            ScadaSafetyEngine.isCommandReconciled(
                ScadaCommand.STOP_ALL,
                stopped.copy(fsmState = FsmState.STATE_IDLE),
                useFiveProbes = false
            )
        )
    }

    @Test
    fun `PROBE_WIRING_FAULT hard-locks all actuators OFF and refuses AUTO pumping`() {
        val faultTelemetry = TelemetryData(
            levelPercent = 20,
            probes = ProbeStates(p1 = true, p2 = false, p3 = true, p4 = false),
            fsmState = FsmState.STATE_IDLE,
            inValve = true,
            outValve = true,
            pump = true,
            flowLPM = 4.5f,
            probeFault = true
        )

        val evaluated = ScadaSafetyEngine.evaluateAutoFsm(faultTelemetry, useFiveProbes = false, nowMs = 999L)
        assertFalse("IN valve must be forced OFF on probe fault", evaluated.inValve)
        assertFalse("Pump must be forced OFF on probe fault", evaluated.pump)
        assertFalse("OUT valve must be forced OFF on probe fault", evaluated.outValve)
        assertEquals(0f, evaluated.flowLPM, 0.001f)
        assertTrue("Alarm must sound on probe fault", evaluated.alarm)
        assertFalse(
            "RESET must not reconcile while probe fault persists",
            ScadaSafetyEngine.isCommandReconciled(ScadaCommand.RESET, evaluated, useFiveProbes = false)
        )
    }

    @Test
    fun `offline watchdog and mode lockout block unsafe commands`() {
        val autoTelemetry = TelemetryData(fsmState = FsmState.STATE_FILLING, inValve = true, pump = false)
        assertTrue(
            ScadaSafetyEngine.validateCommand(ScadaCommand.PUMP_ON, autoTelemetry, isOffline = false) is CommandGuardResult.Blocked
        )
        assertTrue(
            ScadaSafetyEngine.validateCommand(ScadaCommand.STOP_ALL, autoTelemetry, isOffline = true) is CommandGuardResult.Blocked
        )
    }

    // --- 5. Firebase Cloud Safety: Cache-Safe Watchdog & requestId ACK Filtering ---

    @Test
    fun `cached Firestore snapshots never reset or clear Offline Watchdog`() {
        val sample = TelemetryData(
            levelPercent = 40,
            probes = ProbeStates.forLevel(40, false),
            fsmState = FsmState.STATE_FILLING,
            heartbeatSeq = 10L,
            bootSessionId = "esp32-boot-1"
        )
        assertFalse(
            "Cached Firestore telemetry MUST NEVER advance the Offline Watchdog",
            ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
                isFromCache = true,
                previousServerTelemetry = null,
                incoming = sample
            )
        )
        assertFalse(
            "Cached Firestore telemetry with higher heartbeatSeq MUST still be rejected by Watchdog",
            ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
                isFromCache = true,
                previousServerTelemetry = sample,
                incoming = sample.copy(heartbeatSeq = 11L)
            )
        )
    }

    @Test
    fun `server Firestore snapshots require fresh heartbeatSeq, reboot session, or changed telemetry`() {
        val first = TelemetryData(
            levelPercent = 40,
            probes = ProbeStates.forLevel(40, false),
            fsmState = FsmState.STATE_FILLING,
            heartbeatSeq = 10L,
            bootSessionId = "esp32-boot-1"
        )
        assertTrue(
            "First server-confirmed snapshot should clear Offline Watchdog",
            ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
                isFromCache = false,
                previousServerTelemetry = null,
                incoming = first
            )
        )
        assertFalse(
            "Duplicate unchanged server snapshot with same heartbeatSeq must NOT reset watchdog",
            ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
                isFromCache = false,
                previousServerTelemetry = first,
                incoming = first.copy()
            )
        )
        assertTrue(
            "Incremented heartbeatSeq from ESP32 5s heartbeat must advance watchdog",
            ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
                isFromCache = false,
                previousServerTelemetry = first,
                incoming = first.copy(heartbeatSeq = 11L)
            )
        )
        assertTrue(
            "Changed bootSessionId (ESP32 reboot) must advance watchdog even if heartbeatSeq reset to 1",
            ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
                isFromCache = false,
                previousServerTelemetry = first,
                incoming = first.copy(heartbeatSeq = 1L, bootSessionId = "esp32-boot-2")
            )
        )
    }

    @Test
    fun `command ACK reconciliation ignores stale or mismatched requestId and accepts exact match`() {
        assertFalse(
            "Mismatched requestId ACK must be ignored",
            ScadaSafetyEngine.shouldProcessCommandAck(
                pendingRequestId = "cmd-2002",
                pendingCommand = ScadaCommand.PUMP_ON,
                ackRequestId = "cmd-1999",
                ackCommand = ScadaCommand.PUMP_ON
            )
        )
        assertTrue(
            "Exact requestId ACK must be processed",
            ScadaSafetyEngine.shouldProcessCommandAck(
                pendingRequestId = "cmd-2002",
                pendingCommand = ScadaCommand.PUMP_ON,
                ackRequestId = "cmd-2002",
                ackCommand = ScadaCommand.PUMP_ON
            )
        )
        assertFalse(
            "ACK arriving with no pending command must be ignored",
            ScadaSafetyEngine.shouldProcessCommandAck(
                pendingRequestId = null,
                pendingCommand = null,
                ackRequestId = "cmd-2002",
                ackCommand = ScadaCommand.PUMP_ON
            )
        )
    }

    // --- 6. Smart Tank Advisor: Non-Technical Guidance, Safe Actions & Log Humanizer ---

    @Test
    fun `SmartTankAdvisor guides non-technical users cleanly across auth, faults, and idle top-up`() {
        val online = WatchdogState(isOffline = false)
        val idleTank = TelemetryData(
            levelPercent = 75,
            probes = ProbeStates.forLevel(75, false),
            fsmState = FsmState.STATE_IDLE,
            outValve = true
        )

        val authAdvice = SmartTankAdvisor.evaluate(
            telemetry = idleTank,
            watchdog = WatchdogState(isOffline = true),
            connectionState = ConnectionState.AUTH_REQUIRED,
            transportMode = TransportMode.FIREBASE_CLOUD,
            cloudAuthRequired = true,
            useFiveProbes = false
        )
        assertEquals(SmartQuickAction.GOOGLE_SIGN_IN, authAdvice.primaryAction?.action)
        assertEquals(SmartQuickAction.TRY_DEMO, authAdvice.secondaryAction?.action)

        val idleAdvice = SmartTankAdvisor.evaluate(
            telemetry = idleTank,
            watchdog = online,
            connectionState = ConnectionState.CONNECTED,
            transportMode = TransportMode.FIREBASE_CLOUD,
            cloudAuthRequired = false,
            useFiveProbes = false
        )
        assertEquals(SmartAdvisorTone.HEALTHY, idleAdvice.tone)
        assertEquals(SmartQuickAction.SAFE_TOP_UP, idleAdvice.primaryAction?.action)

        val dryRunAdvice = SmartTankAdvisor.evaluate(
            telemetry = idleTank.copy(fsmState = FsmState.STATE_DRY_RUN_FAULT, dryRunFault = true),
            watchdog = online,
            connectionState = ConnectionState.CONNECTED,
            transportMode = TransportMode.FIREBASE_CLOUD,
            cloudAuthRequired = false,
            useFiveProbes = false
        )
        assertEquals(SmartAdvisorTone.CRITICAL, dryRunAdvice.tone)
        assertEquals(SmartQuickAction.RESET_FAULT, dryRunAdvice.primaryAction?.action)
        assertTrue("Dry-run guidance must include plain-English checklist steps", dryRunAdvice.checklistSteps.size >= 2)
    }

    @Test
    fun `SmartTankAdvisor estimates fill time and translates technical logs to plain English`() {
        val eta = SmartTankAdvisor.estimateFillMinutes(levelPercent = 40, flowLpm = 5.0f)
        assertTrue("ETA should report friendly minutes/hours", eta != null && eta.startsWith("Est."))
        assertEquals(null, SmartTankAdvisor.estimateFillMinutes(levelPercent = 100, flowLpm = 5.0f))
        assertEquals(null, SmartTankAdvisor.estimateFillMinutes(levelPercent = 40, flowLpm = 0.0f))

        assertTrue(
            SmartTankAdvisor.humanizeLogMessage("FSM -> STATE_FULL (100%)").contains("100% Full")
        )
        assertTrue(
            SmartTankAdvisor.humanizeLogMessage("BLOCKED [PUMP ON]: IN_VALVE is closed (Dead-Head Guard)").contains("Pump protection")
        )
    }
}
