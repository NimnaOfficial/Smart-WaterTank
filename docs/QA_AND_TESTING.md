# QA, Automated Testing & Verification Matrix — AquaIntel IoT v13.0

This document catalogs every automated test suite in the repository—**19 JVM/Robolectric Android tests** (17 SCADA safety & advisor tests + 2 baseline checks) and **5 Firebase Emulator Security Rules tests**—alongside the **10-Scenario v13.0 Simulator QA checklist** and **Live ESP32 Bench Smoke Test**.

---

## 1. Quick Verification Commands

```bash
# Run all Android JVM & Robolectric unit tests (19 tests total)
./gradlew testDebugUnitTest

# Verify full debug APK compilation
./gradlew assembleDebug

# Run all 5 Firestore Zero-Trust Security Rules tests against local emulator
firebase emulators:exec --only firestore "node --test firestore.test.js"
```

---

## 2. Android Unit Test Matrix (`app/src/test/java/com/example/`)

### A. `AquaIntelSafetyTest.kt` — 17 Automated SCADA, Safety & Advisor Tests

| # | Test Case | Target Unit | Verified Invariant |
| :-: | :--- | :--- | :--- |
| 1 | 4-probe stepped level mapping | `ProbeStates` | Maps `0%`, `20%`, `40%`, `75%`, `100%` accurately with `p0 == null` |
| 2 | 5-probe stepped level mapping | `ProbeStates` | Incorporates optional `P0 (10%)` on `GPIO 34` when enabled |
| 3 | Omitted `P0` in 5-probe mode | `ProbeStates` | Safely tolerates `p0 == null` without false wiring faults |
| 4 | Impossible wet-above-dry detection (4-probe) | `ProbeStates.hasImpossibleWiring` | Flags `P4` wet above dry `P3/P2/P1`, `P3` above `P2/P1`, `P2` above `P1` |
| 5 | Impossible wet-above-dry detection (5-probe) | `ProbeStates.hasImpossibleWiring` | Flags `P0` dry beneath wet `P1` |
| 6 | Red LED overrides Green & Blue | `TelemetryData.ledStatus` | Guarantees **Red > Green > Blue** mutual exclusivity in faults & `CRITICAL_LOW` |
| 7 | Green & Blue LEDs mutually exclusive | `TelemetryData.ledStatus` | `FULL`/`IDLE`/`MANUAL` light Green only; `FILLING`/`THROTTLING` light Blue only; `BOOT` lights none |
| 8 | Dynamic WebSocket URL builder | `AquaWebSocketClient.buildWebSocketUrl` | Sanitizes whitespace, strips redundant schemes, validates IPv4/host + port |
| 9 | Bidirectional Dead-Head Pump Guard | `ScadaSafetyEngine.validateCommand` | Blocks `PUMP ON` if `!inValve` and blocks `IN CLOSE` if `pump` |
| 10 | Latched emergency `STOP ALL` | `ScadaSafetyEngine.applyEmergencyStopAll` | Forces all actuators OFF, latches `STATE_MANUAL_OVERRIDE`, sets emergency OLED lines |
| 11 | `PROBE_WIRING_FAULT` hard-lockout | `ScadaSafetyEngine.evaluateAutoFsm` | Hard-locks `IN=OFF`, `OUT=OFF`, `PUMP=OFF`, `ALARM=ON` |
| 12 | Offline watchdog & Manual-only lockout | `ScadaSafetyEngine.validateCommand` | Rejects all commands offline and blocks manual actuators outside `STATE_MANUAL_OVERRIDE` |
| 13 | Cached Firestore snapshot rejection | `ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog` | Guarantees `isFromCache == true` snapshots **never** clear offline watchdog |
| 14 | Fresh server snapshot monotonicity | `ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog` | Requires advancing `heartbeatSeq`, changed `bootSessionId`, or live field delta |
| 15 | Anti-replay command ACK filtering | `ScadaSafetyEngine.shouldProcessCommandAck` | Ignores stale or mismatched `requestId` ACKs; accepts exact match |
| 16 | SmartTankAdvisor non-technical guidance | `SmartTankAdvisor.evaluate` | Produces clear tone + safe 1-tap `SmartQuickAction` across Offline, Auth, Fault, Critical Low, Manual, Healthy |
| 17 | SmartTankAdvisor ETA & log translation | `SmartTankAdvisor` | Computes nominal 500 L fill ETA (`estimateFillMinutes`) & humanizes SCADA logs (`humanizeLogMessage`) |

### B. Baseline & Robolectric Tests (2 Tests)

| File | Test Case | Purpose |
| :--- | :--- | :--- |
| `ExampleRobolectricTest.kt` | `read string from context` | Robolectric (`4.16.1`, SDK `36`) verification that `R.string.app_name == "AquaIntel"` |
| `ExampleUnitTest.kt` | `addition_isCorrect` | JVM JUnit 4 runner health check |

---

## 3. Firestore Security Rules Emulator Test Matrix (`firestore.test.js` — 5 Tests)

Executed via `firebase emulators:exec --only firestore "node --test firestore.test.js"` against `firestore.rules`:

| # | Test Case | Verified Security Boundary |
| :-: | :--- | :--- |
| 1 | Unauthenticated users denied | Default-deny blocks all reads/writes on `devices/{deviceId}` and subcollections |
| 2 | Owner claims device & authorizes ESP32 | Owner can create device registry and update bounded `authorizedUids` while `ownerUid` stays immutable |
| 3 | Third-party authenticated user blocked | Unrelated signed-in Google user cannot read telemetry, inject commands, or tamper with ownership |
| 4 | ESP32 telemetry & command transition rules | Authorized ESP32 UID can write valid 20-field telemetry, transition `PENDING -> EXECUTED` on `live/command`, and write `live/command_ack`—while invalid fields or unauthorized command strings are rejected |
| 5 | Immutable critical safety events | Authorized UIDs can append valid `events/{eventId}` records (`STATE_DRY_RUN_FAULT`, `PROBE_WIRING_FAULT`, `STOP ALL`, etc.), but `update` and `delete` are strictly denied |

---

## 4. Built-In 10-Scenario v13.0 FSM Simulator QA Matrix (`QaScenario`)

Accessible without login or hardware via **Settings → Transport → Simulator → QA Scenarios**:

| # | Scenario Enum | Initial Level & FSM | Expected UI, Smart Advisor & Interlock Verification |
| :-: | :--- | :--- | :--- |
| 1 | `NORMAL_FILL` | `40%` · `STATE_FILLING` | Blue LED active; `IN/PUMP/OUT` ON; flow `~4.6 L/min`; Smart Advisor displays fill ETA |
| 2 | `THROTTLING_APPROACH` | `75%` · `STATE_THROTTLING` | Blue LED active; `P1–P3` wet; flow throttled `~2.2 L/min`; advances cleanly toward `100%` |
| 3 | `FULL_STABILITY` | `100%` · `STATE_THROTTLING -> STATE_FULL` | Counts `fullStabilitySec` `1/3s -> 2/3s -> 3/3s`, then shuts `IN` & `PUMP` OFF and lights **Green LED** |
| 4 | `CRITICAL_LOW` | `0%` · `STATE_CRITICAL_LOW` | **Red LED** + `ALARM` ON; `OUT` valve **locked closed** while `IN` & `PUMP` refill urgently |
| 5 | `DRY_RUN_COUNTDOWN` | `20%` · `STATE_FILLING` (`dryRunSec: 55s`) | Shows live low-flow countdown (`0.0 L/min`) escalating to `STATE_DRY_RUN_FAULT` at `60s` |
| 6 | `DRY_RUN_FAULT` | `20%` · `STATE_DRY_RUN_FAULT` | **Red LED** + crimson glow; `PUMP` locked OFF; Smart Advisor offers 1-tap `RESET` recovery |
| 7 | `PROBE_WIRING_FAULT` | `P4=WET, P1–P3=DRY` | All actuators hard-locked OFF (`IN/OUT/PUMP=OFF`, `ALARM=ON`); **Red LED**; highlights conflicting probe |
| 8 | `MANUAL_DEAD_HEAD_TEST` | `40%` · `STATE_MANUAL_OVERRIDE` | Manual grid unlocked; tapping `PUMP ON` while `IN` closed triggers Dead-Head Guard block; `IN OPEN -> PUMP ON` succeeds; then `IN CLOSE` is blocked while `PUMP` runs |
| 9 | `BOOT_INIT` | `0%` · `STATE_BOOT` | All LEDs OFF; OLED shows boot message; settles automatically into live FSM state |
| 10 | `WIFI_DROP` | Watchdog Offline | After `6s`, offline banner activates, all controls disable/gray out, and `ScadaSafetyEngine` rejects dispatches |

---

## 5. Cloud Loopback & Live ESP32 Bench Smoke Checklist

### Cloud Loopback Test (No Hardware Required)

1. Sign in with Google on Android in **Cloud** mode.
2. Open **Settings → Firebase Cloud → Run Cloud Loopback Test**.
3. Confirm toast `"Cloud Loopback OK (#N) -> devices/{deviceId}/live/telemetry"`, verify the offline banner clears immediately on server snapshot arrival, and verify `heartbeatSeq` increments.

### Live ESP32 Hardware Smoke Test

- [ ] **Multi-UID Pairing:** ESP32 authenticates with its Email/Password account and updates `devices/{deviceId}/live/telemetry` every 5s.
- [ ] **OLED Mirror Match:** Compare physical SSD1306 two-line readout against Pro Mode's `FlowAndOledHudCard`—both lines match verbatim.
- [ ] **Simple Mode `Safe Top-Up`:** Tap *Top Up Tank* in Simple Mode; verify `OVERRIDE ON -> IN OPEN -> PUMP ON` executes cleanly without triggering Dead-Head Guard.
- [ ] **Emergency `STOP ALL`:** Tap `STOP ALL` during active filling; verify physical relays click OFF instantaneously and latch into `STATE_MANUAL_OVERRIDE`.
- [ ] **Offline Fail-Safe:** Disconnect ESP32 power or Wi-Fi; verify Android switches to Offline Lockout within `12s` (Cloud) / `6s` (LAN) while Core 1 continues autonomous tank protection locally.
