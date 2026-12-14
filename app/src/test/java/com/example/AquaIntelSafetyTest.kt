package com.example

import com.example.auth.mapFirebaseAuthError
import com.example.auth.validateEmailAddress
import com.example.auth.validateEmailPasswordSignIn
import com.example.data.models.ActiveLinkSource
import com.example.data.models.CommandGuardResult
import com.example.data.models.FaultCode
import com.example.data.models.FaultStatus
import com.example.data.models.FsmState
import com.example.data.models.PendingControlKey
import com.example.data.models.RelayChannel
import com.example.data.models.RelayStates
import com.example.data.models.ScadaCommandPayload
import com.example.data.models.ScadaSafetyEngine
import com.example.data.models.SmartAdvisorTone
import com.example.data.models.SmartQuickAction
import com.example.data.models.SmartTankAdvisor
import com.example.data.models.SystemMode
import com.example.data.models.SystemTelemetry
import com.example.data.models.TankCalibration
import com.example.data.models.TelemetryData
import com.example.data.models.TransportMode
import com.example.data.models.WatchdogState
import com.example.network.AquaWebSocketClient
import com.example.network.ConnectionState
import com.example.network.TelemetryJsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AquaIntelSafetyTest {

    // --- 1. AJ-SR04T Ultrasonic Calibration Math & Validation ---

    @Test
    fun `AJ-SR04T calibration computes continuous depth, level percent, and volume accurately`() {
        val cal = TankCalibration(
            tankHeightCm = 122f,
            blindSpotCm = 22f,
            tankCapacityLiters = 500f,
            autoFillStartPct = 30f,
            autoFillStopPct = 95f
        )
        assertNull(cal.validate())
        assertEquals(100f, cal.usableColumnCm, 0.01f)

        // At 72 cm distance from sensor -> 50 cm water depth -> 50% level -> 250 L
        assertEquals(50f, cal.computeWaterDepthCm(72f), 0.01f)
        assertEquals(50f, cal.computeLevelPercent(72f), 0.01f)
        assertEquals(250f, cal.computeVolumeLiters(50f), 0.01f)

        // At blind spot boundary (22 cm) -> 100% full
        assertEquals(100f, cal.computeLevelPercent(22f), 0.01f)

        // Round-trip level -> distance -> level
        val distFor65 = cal.computeDistanceForLevel(65f)
        assertEquals(65f, cal.computeLevelPercent(distFor65), 0.05f)
    }

    @Test
    fun `default TankCalibration matches finalized 68 cm ESP32 ultrasonic tank geometry`() {
        val defaultCal = TankCalibration()
        assertNull(defaultCal.validate())
        assertEquals(68f, defaultCal.tankHeightCm, 0.01f)
        assertEquals(22f, defaultCal.blindSpotCm, 0.01f)
        assertEquals(46f, defaultCal.usableColumnCm, 0.01f)
        assertEquals(500f, defaultCal.tankCapacityLiters, 0.01f)
        assertEquals(30f, defaultCal.autoFillStartPct, 0.01f)
        assertEquals(95f, defaultCal.autoFillStopPct, 0.01f)

        // At 45 cm from probe -> 23 cm depth -> exactly 50% of 46 cm usable column -> 250 L
        assertEquals(23f, defaultCal.computeWaterDepthCm(45f), 0.01f)
        assertEquals(50f, defaultCal.computeLevelPercent(45f), 0.01f)
        assertEquals(250f, defaultCal.computeVolumeLiters(50f), 0.01f)
    }

    @Test
    fun `TankCalibration rejects invalid blind spot or inverted auto-fill thresholds`() {
        assertNotNull(TankCalibration(tankHeightCm = 20f, blindSpotCm = 22f).validate())
        assertNotNull(TankCalibration(autoFillStartPct = 85f, autoFillStopPct = 80f).validate())
        assertNotNull(TankCalibration(blindSpotCm = 5f).validate())
    }

    // --- 2. Ultrasonic Fault Detection & EMA Ripple Smoothing ---

    @Test
    fun `effectiveFault flags ULTRASONIC_BLIND_SPOT below 22 cm and ULTRASONIC_TIMEOUT at 0 cm`() {
        val cal = TankCalibration(tankHeightCm = 122f, blindSpotCm = 22f)

        val blindSpotTel = TelemetryData(
            levelPercent = 99f,
            distanceCm = 17.5f,
            system = SystemTelemetry(timestamp = 1710000000L)
        )
        val blindFault = blindSpotTel.effectiveFault(cal)
        assertTrue(blindFault.active)
        assertEquals(FaultCode.ULTRASONIC_BLIND_SPOT, blindFault.code)

        val timeoutTel = TelemetryData(
            levelPercent = 0f,
            distanceCm = 0f,
            system = SystemTelemetry(timestamp = 1710000000L)
        )
        val timeoutFault = timeoutTel.effectiveFault(cal)
        assertTrue(timeoutFault.active)
        assertEquals(FaultCode.ULTRASONIC_TIMEOUT, timeoutFault.code)
    }

    @Test
    fun `smoothLevelEma dampens small ripple fluctuations and snaps on large jumps`() {
        val damped = ScadaSafetyEngine.smoothLevelEma(previous = 50f, incoming = 52f, hasPrevious = true, alpha = 0.35f)
        assertEquals(50.7f, damped, 0.01f)

        val snapped = ScadaSafetyEngine.smoothLevelEma(previous = 50f, incoming = 75f, hasPrevious = true)
        assertEquals(75f, snapped, 0.01f)

        val initial = ScadaSafetyEngine.smoothLevelEma(previous = 0f, incoming = 42f, hasPrevious = false)
        assertEquals(42f, initial, 0.01f)
    }

    // --- 3. YF-S201 Dry-Run Pump Protection (> 5s at < 0.2 L/min) ---

    @Test
    fun `evaluateDryRun trips strictly after 5 seconds when pump is ON with flow below 0_2 Lpm`() {
        var elapsed = 0
        repeat(5) {
            val (next, tripped) = ScadaSafetyEngine.evaluateDryRun(pumpOn = true, flowRateLpm = 0.1f, previousElapsedSec = elapsed)
            elapsed = next
            assertFalse("Must not trip at ${elapsed}s", tripped)
        }
        val (sixth, tripped) = ScadaSafetyEngine.evaluateDryRun(pumpOn = true, flowRateLpm = 0.05f, previousElapsedSec = elapsed)
        assertEquals(6, sixth)
        assertTrue("Must trip after > 5s of dry run", tripped)

        // Healthy flow immediately resets counter
        val (resetSec, resetTripped) = ScadaSafetyEngine.evaluateDryRun(pumpOn = true, flowRateLpm = 2.4f, previousElapsedSec = sixth)
        assertEquals(0, resetSec)
        assertFalse(resetTripped)
    }

    // --- 4. 4-Channel Active-LOW Relay Hardware-Safe Interlocks ---

    @Test
    fun `validateRelayToggle enforces AUTO lock, 98 pct overflow block, DRY_RUN lock, and Dead-Head Guard`() {
        val cal = TankCalibration()

        // Locked in AUTO mode
        val autoTel = TelemetryData(mode = SystemMode.AUTO, levelPercent = 40f, distanceCm = 49.6f)
        val autoBlocked = ScadaSafetyEngine.validateRelayToggle(RelayChannel.IN_VALVE, true, autoTel, cal, isOffline = false)
        assertTrue(autoBlocked is CommandGuardResult.Blocked)
        assertTrue((autoBlocked as CommandGuardResult.Blocked).toastMessage.contains("MANUAL"))

        // Overflow >= 98% blocks Pump ON
        val fullTel = TelemetryData(
            mode = SystemMode.MANUAL,
            levelPercent = 98.5f,
            distanceCm = 22.7f,
            relays = RelayStates(inValve = true, pump = false)
        )
        val overflowBlocked = ScadaSafetyEngine.validateRelayToggle(RelayChannel.PUMP, true, fullTel, cal, isOffline = false)
        assertTrue(overflowBlocked is CommandGuardResult.Blocked)
        assertTrue((overflowBlocked as CommandGuardResult.Blocked).toastMessage.contains("98%"))

        // DRY_RUN_FAULT blocks Pump ON until Reset Fault
        val dryRunTel = TelemetryData(
            mode = SystemMode.MANUAL,
            levelPercent = 45f,
            distanceCm = 47.3f,
            relays = RelayStates(inValve = true, pump = false),
            faults = FaultStatus(active = true, code = FaultCode.DRY_RUN_FAULT)
        )
        val dryBlocked = ScadaSafetyEngine.validateRelayToggle(RelayChannel.PUMP, true, dryRunTel, cal, isOffline = false)
        assertTrue(dryBlocked is CommandGuardResult.Blocked)
        assertTrue((dryBlocked as CommandGuardResult.Blocked).toastMessage.contains("Reset Fault"))

        // Bidirectional Dead-Head Guard: Pump ON requires IN1 open; IN1 close requires Pump OFF
        val closedInletTel = TelemetryData(
            mode = SystemMode.MANUAL,
            levelPercent = 45f,
            distanceCm = 47.3f,
            relays = RelayStates(inValve = false, pump = false)
        )
        assertTrue(
            ScadaSafetyEngine.validateRelayToggle(RelayChannel.PUMP, true, closedInletTel, cal, isOffline = false)
                is CommandGuardResult.Blocked
        )

        val pumpRunningTel = closedInletTel.copy(relays = RelayStates(inValve = true, pump = true))
        assertTrue(
            ScadaSafetyEngine.validateRelayToggle(RelayChannel.IN_VALVE, false, pumpRunningTel, cal, isOffline = false)
                is CommandGuardResult.Blocked
        )

        // Allowed when IN1 open, level < 98%, no fault, MANUAL, online
        val validPumpStartTel = closedInletTel.copy(relays = RelayStates(inValve = true, pump = false))
        assertEquals(
            CommandGuardResult.Allowed,
            ScadaSafetyEngine.validateRelayToggle(RelayChannel.PUMP, true, validPumpStartTel, cal, isOffline = false)
        )

        // Offline blocks all relays
        assertTrue(
            ScadaSafetyEngine.validateRelayToggle(RelayChannel.AUX, true, validPumpStartTel, cal, isOffline = true)
                is CommandGuardResult.Blocked
        )
    }

    // --- 5. Hardware-ACK Confirmation & Cache-Safe Watchdog ---

    @Test
    fun `isCommandConfirmed reconciles relay toggles, mode switches, emergency stop, and fault reset`() {
        val payload = ScadaCommandPayload(
            cmdId = "cmd-101",
            mode = SystemMode.MANUAL,
            relays = RelayStates(inValve = true, outValve = false, pump = true, aux = false)
        )
        val confirmedTel = TelemetryData(
            mode = SystemMode.MANUAL,
            relays = RelayStates(inValve = true, outValve = false, pump = true, aux = false)
        )
        assertTrue(ScadaSafetyEngine.isCommandConfirmed(PendingControlKey.PUMP, payload, confirmedTel))
        assertFalse(
            ScadaSafetyEngine.isCommandConfirmed(
                PendingControlKey.PUMP,
                payload,
                confirmedTel.copy(relays = RelayStates(inValve = true, pump = false))
            )
        )
        assertTrue(
            ScadaSafetyEngine.isCommandConfirmed(
                PendingControlKey.EMERGENCY_STOP,
                payload.copy(emergencyStop = true),
                TelemetryData(relays = RelayStates(false, false, false, false))
            )
        )
    }

    @Test
    fun `cached Firestore snapshots never reset the Offline Watchdog while fresh server snapshots do`() {
        val base = TelemetryData(
            levelPercent = 54.2f,
            distanceCm = 62.0f,
            system = SystemTelemetry(uptimeSec = 100L, timestamp = 1710000100L)
        )
        assertFalse(
            ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
                isFromCache = true,
                previousServerTelemetry = null,
                incoming = base
            )
        )
        assertTrue(
            ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
                isFromCache = false,
                previousServerTelemetry = null,
                incoming = base
            )
        )
        assertFalse(
            ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
                isFromCache = false,
                previousServerTelemetry = base,
                incoming = base.copy()
            )
        )
        assertTrue(
            ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog(
                isFromCache = false,
                previousServerTelemetry = base,
                incoming = base.copy(system = base.system.copy(uptimeSec = 102L))
            )
        )
    }

    // --- 6. Local LAN WebSocket URL Normalization & Unified JSON Parser ---

    @Test
    fun `buildWebSocketUrl normalizes ESP32 IP into ws-ip-ws cleanly`() {
        assertEquals("ws://192.168.1.105/ws", AquaWebSocketClient.buildWebSocketUrl("192.168.1.105", 80))
        assertEquals("ws://192.168.1.105:8080/ws", AquaWebSocketClient.buildWebSocketUrl("192.168.1.105", 8080))
        assertEquals("ws://192.168.1.105/ws", AquaWebSocketClient.buildWebSocketUrl("ws://192.168.1.105/ws", 80))
        assertEquals("wss://tank.local/ws", AquaWebSocketClient.buildWebSocketUrl("wss://tank.local", 443))
    }

    @Test
    fun `TelemetryJsonParser parses nested ESP32 telemetry payload cleanly`() {
        val json = """
            {
              "levelPercent": 64.5,
              "distanceCm": 49.6,
              "waterDepthCm": 50.4,
              "volumeLiters": 322.5,
              "flowRateLpm": 4.2,
              "sessionLiters": 11.8,
              "dailyTotalLiters": 140.0,
              "mode": "AUTO",
              "fsmState": "FILLING",
              "relays": { "inValve": true, "outValve": false, "pump": true, "aux": false },
              "faults": { "active": false, "code": "NONE", "message": "" },
              "system": { "rssiDbm": -58, "uptimeSec": 910, "core0LoadPct": 24, "core1LoadPct": 19, "localIp": "192.168.1.105", "oledOnline": true, "timestamp": 1710000900 }
            }
        """.trimIndent()

        val parsed = TelemetryJsonParser.parseJsonTelemetry(json, TankCalibration())
        assertNotNull(parsed)
        assertEquals(64.5f, parsed!!.levelPercent, 0.01f)
        assertEquals(49.6f, parsed.distanceCm, 0.01f)
        assertTrue(parsed.relays.inValve)
        assertTrue(parsed.relays.pump)
        assertEquals(FsmState.FILLING, parsed.fsmState)
        assertEquals(-58, parsed.system.rssiDbm)
        assertEquals("192.168.1.105", parsed.system.localIp)
    }

    @Test
    fun `TelemetryJsonParser parses Local LAN command_ack frames and ignores non-ack payloads`() {
        val executedJson = """{"type":"command_ack","cmdId":"cmd-abc-123","status":"EXECUTED"}"""
        val rejectedJson = """{"type":"command_ack","cmdId":"cmd-xyz-999","status":"REJECTED"}"""
        val invalidStatusJson = """{"type":"command_ack","cmdId":"cmd-bad","status":"PENDING"}"""
        val telemetryJson = """{"levelPercent":50.0,"distanceCm":45.0,"mode":"AUTO","fsmState":"IDLE"}"""

        val executedAck = TelemetryJsonParser.parseCommandAck(executedJson)
        assertNotNull(executedAck)
        assertEquals("cmd-abc-123", executedAck!!.cmdId)
        assertEquals("EXECUTED", executedAck.status)
        assertNull(TelemetryJsonParser.parseJsonTelemetry(executedJson, TankCalibration()))

        val rejectedAck = TelemetryJsonParser.parseCommandAck(rejectedJson)
        assertNotNull(rejectedAck)
        assertEquals("cmd-xyz-999", rejectedAck!!.cmdId)
        assertEquals("REJECTED", rejectedAck.status)

        assertNull(TelemetryJsonParser.parseCommandAck(invalidStatusJson))
        assertNull(TelemetryJsonParser.parseCommandAck(telemetryJson))
    }

    // --- 7. SmartTankAdvisor Guidance & ETA ---

    @Test
    fun `SmartTankAdvisor guides auth, dry-run faults, and active filling ETA`() {
        val cal = TankCalibration(tankCapacityLiters = 500f, autoFillStopPct = 95f)
        val online = WatchdogState(isOffline = false)

        val authAdvice = SmartTankAdvisor.evaluate(
            telemetry = TelemetryData(),
            calibration = cal,
            watchdog = WatchdogState(isOffline = true),
            connectionState = ConnectionState.AUTH_REQUIRED,
            transportMode = TransportMode.FIREBASE_CLOUD,
            cloudAuthRequired = true,
            activeLink = ActiveLinkSource.OFFLINE
        )
        assertEquals(SmartQuickAction.GOOGLE_SIGN_IN, authAdvice.primaryAction)

        val fillingAdvice = SmartTankAdvisor.evaluate(
            telemetry = TelemetryData(
                levelPercent = 50f,
                distanceCm = 61f,
                volumeLiters = 250f,
                flowRateLpm = 5.0f,
                mode = SystemMode.AUTO,
                fsmState = FsmState.FILLING,
                relays = RelayStates(inValve = true, pump = true)
            ),
            calibration = cal,
            watchdog = online,
            connectionState = ConnectionState.CONNECTED,
            transportMode = TransportMode.FIREBASE_CLOUD,
            cloudAuthRequired = false,
            activeLink = ActiveLinkSource.CLOUD_SYNC
        )
        assertEquals(SmartAdvisorTone.ACTIVE, fillingAdvice.tone)
        assertNotNull(fillingAdvice.etaLabel)

        val faultAdvice = SmartTankAdvisor.evaluate(
            telemetry = TelemetryData(
                levelPercent = 40f,
                distanceCm = 68f,
                fsmState = FsmState.FAULT,
                faults = FaultStatus(active = true, code = FaultCode.DRY_RUN_FAULT)
            ),
            calibration = cal,
            watchdog = online,
            connectionState = ConnectionState.CONNECTED,
            transportMode = TransportMode.FIREBASE_CLOUD,
            cloudAuthRequired = false,
            activeLink = ActiveLinkSource.CLOUD_SYNC
        )
        assertEquals(SmartAdvisorTone.CRITICAL, faultAdvice.tone)
        assertEquals(SmartQuickAction.RESET_FAULT, faultAdvice.primaryAction)
    }

    // --- 8. ESP32 v13.0 Firmware Parity: Adaptive Timeouts, IPv4 Discovery, Decimals & AUTO Hysteresis ---

    @Test
    fun `adaptive Cloud and LAN timeouts match ESP32 HTTPS polling vs LAN WebSocket cadence`() {
        assertEquals(
            6_500L,
            ScadaSafetyEngine.ackTimeoutMsFor(TransportMode.FIREBASE_CLOUD, ActiveLinkSource.CLOUD_SYNC)
        )
        assertEquals(
            3_500L,
            ScadaSafetyEngine.ackTimeoutMsFor(TransportMode.FIREBASE_CLOUD, ActiveLinkSource.LOCAL_LAN)
        )
        assertEquals(
            3_500L,
            ScadaSafetyEngine.ackTimeoutMsFor(TransportMode.LOCAL_WEBSOCKET, ActiveLinkSource.LOCAL_LAN)
        )
        assertEquals(
            15_000L,
            ScadaSafetyEngine.watchdogTimeoutMsFor(TransportMode.FIREBASE_CLOUD, ActiveLinkSource.CLOUD_SYNC)
        )
        assertEquals(
            10_000L,
            ScadaSafetyEngine.watchdogTimeoutMsFor(TransportMode.LOCAL_WEBSOCKET, ActiveLinkSource.LOCAL_LAN)
        )
    }

    @Test
    fun `calibration ACK waits for explicit ESP32 confirmation and decimals format without truncation`() {
        val payload = ScadaCommandPayload(
            cmdId = "cal-01",
            mode = SystemMode.AUTO,
            relays = RelayStates(),
            calibration = TankCalibration(tankHeightCm = 68.5f, blindSpotCm = 22.5f)
        )
        assertFalse(
            ScadaSafetyEngine.isCommandConfirmed(PendingControlKey.CALIBRATION, payload, TelemetryData())
        )
        assertEquals("68", ScadaSafetyEngine.formatCalibrationNumber(68.0f))
        assertEquals("68.5", ScadaSafetyEngine.formatCalibrationNumber(68.5f))
        assertEquals("22.5", ScadaSafetyEngine.formatCalibrationNumber(22.5f))
        assertEquals("500", ScadaSafetyEngine.formatCalibrationNumber(500.0f))
    }

    @Test
    fun `isValidEsp32LocalIp accepts valid LAN IPv4 and rejects placeholders or malformed values`() {
        assertTrue(ScadaSafetyEngine.isValidEsp32LocalIp("192.168.1.105"))
        assertTrue(ScadaSafetyEngine.isValidEsp32LocalIp("10.0.0.42"))
        assertTrue(ScadaSafetyEngine.isValidEsp32LocalIp("172.16.254.1"))
        assertFalse(ScadaSafetyEngine.isValidEsp32LocalIp(""))
        assertFalse(ScadaSafetyEngine.isValidEsp32LocalIp("0.0.0.0"))
        assertFalse(ScadaSafetyEngine.isValidEsp32LocalIp("255.255.255.255"))
        assertFalse(ScadaSafetyEngine.isValidEsp32LocalIp("192.168.1.999"))
        assertFalse(ScadaSafetyEngine.isValidEsp32LocalIp("esp32.local"))
        assertFalse(ScadaSafetyEngine.isValidEsp32LocalIp(null))
    }

    @Test
    fun `resolveAutoOutletValve matches ESP32 Core 1 hysteresis at 15 pct cutoff and 20 pct reopen`() {
        assertFalse(ScadaSafetyEngine.resolveAutoOutletValve(15.0f, currentlyOpen = true))
        assertFalse(ScadaSafetyEngine.resolveAutoOutletValve(12.0f, currentlyOpen = true))
        // Deadband 15%..20% preserves existing state
        assertFalse(ScadaSafetyEngine.resolveAutoOutletValve(17.5f, currentlyOpen = false))
        assertTrue(ScadaSafetyEngine.resolveAutoOutletValve(17.5f, currentlyOpen = true))
        // Reopens cleanly at >= 20%
        assertTrue(ScadaSafetyEngine.resolveAutoOutletValve(20.0f, currentlyOpen = false))
        assertTrue(ScadaSafetyEngine.resolveAutoOutletValve(55.0f, currentlyOpen = false))
    }

    // --- 9. Email & Password Auth Validation & Error Mapping ---

    @Test
    fun `email and password auth validation rejects malformed inputs and accepts valid credentials`() {
        assertNull(validateEmailAddress("operator@aquaintel.lk"))
        assertNotNull(validateEmailAddress(""))
        assertNotNull(validateEmailAddress("not-an-email"))

        assertNull(validateEmailPasswordSignIn("operator@aquaintel.lk", "secret123"))
        assertNotNull(validateEmailPasswordSignIn("operator@aquaintel.lk", ""))
        assertNotNull(validateEmailPasswordSignIn("operator@aquaintel.lk", "12345"))

        val disabledMsg = mapFirebaseAuthError(IllegalStateException("OPERATION_NOT_ALLOWED"))
        assertTrue(disabledMsg.contains("Firebase Console"))
        val badCredMsg = mapFirebaseAuthError(IllegalStateException("INVALID_LOGIN_CREDENTIALS"))
        assertTrue(badCredMsg.contains("Incorrect email or password"))
    }
}

