package com.example

import com.example.data.models.CommandGuardResult
import com.example.data.models.FsmState
import com.example.data.models.ProbeStates
import com.example.data.models.ScadaCommand
import com.example.data.models.ScadaSafetyEngine
import com.example.data.models.TelemetryData
import com.example.network.AquaWebSocketClient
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
}
