# Formal Safety Interlocks Specification — AquaIntel IoT v13.0

This document formally specifies the **8-State Finite State Machine (FSM)**, physical hardware protection interlocks, fault recovery procedures, and monotonic offline watchdogs enforced jointly by **ESP32 Core 1** and the Android **`ScadaSafetyEngine`** (`app/src/main/java/com/example/data/models/Telemetry.kt`).

---

## 1. 8-State Finite State Machine (`FsmState`)

```mermaid
stateDiagram-v2
    [*] --> STATE_BOOT: Power-On / Reboot\n(New bootSessionId)
    STATE_BOOT --> STATE_IDLE: Probes Healthy (40%..75%)
    STATE_BOOT --> STATE_FILLING: Level <= 40%
    STATE_BOOT --> STATE_FULL: P4 (100%) Stable 3s
    STATE_BOOT --> STATE_CRITICAL_LOW: Level < 20% (P1 Dry)

    STATE_IDLE --> STATE_FILLING: Level <= 40% (Auto Hysteresis)
    STATE_IDLE --> STATE_CRITICAL_LOW: Level < 20% (P1 Dry)

    STATE_CRITICAL_LOW --> STATE_FILLING: P1 (20%) Wet\n(OUT Valve Unlocked)

    STATE_FILLING --> STATE_THROTTLING: Level >= 75% (P3 Wet)
    STATE_FILLING --> STATE_DRY_RUN_FAULT: Pump ON >= 60s & Flow < 0.1 L/min

    STATE_THROTTLING --> STATE_FULL: P4 (100%) Continuously Wet for 3s
    STATE_THROTTLING --> STATE_DRY_RUN_FAULT: Pump ON >= 60s & Flow < 0.1 L/min

    STATE_FULL --> STATE_IDLE: Water Drawn (< 75%)
    STATE_FULL --> STATE_FILLING: Level <= 40%

    state "Latched Fault Lockout" as FAULT {
        STATE_DRY_RUN_FAULT
    }
    STATE_DRY_RUN_FAULT --> STATE_IDLE: Operator RESET\n(Safe Level)

    STATE_IDLE --> STATE_MANUAL_OVERRIDE: OVERRIDE ON or STOP ALL
    STATE_FILLING --> STATE_MANUAL_OVERRIDE: OVERRIDE ON or STOP ALL
    STATE_THROTTLING --> STATE_MANUAL_OVERRIDE: OVERRIDE ON or STOP ALL
    STATE_FULL --> STATE_MANUAL_OVERRIDE: OVERRIDE ON or STOP ALL
    STATE_CRITICAL_LOW --> STATE_MANUAL_OVERRIDE: OVERRIDE ON or STOP ALL
    STATE_DRY_RUN_FAULT --> STATE_MANUAL_OVERRIDE: STOP ALL

    STATE_MANUAL_OVERRIDE --> STATE_IDLE: AUTO Command\n(Re-evaluates Level)
```

> **Orthogonal Safety Overlay — `PROBE_WIRING_FAULT`:** Can assert from **any** state whenever an impossible wet-above-dry conductive probe vector is detected. Immediately hard-locks `IN=OFF`, `PUMP=OFF`, `OUT=OFF`, `ALARM=ON`, and illuminates the **Red LED**.

---

## 2. Formal Interlock Rules (Verified in `ScadaSafetyEngine`)

### Interlock 1: Bidirectional Dead-Head Pump Guard

Running a positive-displacement or centrifugal 12V water pump against a closed inlet solenoid valve causes rapid pressure starvation, cavitation, and coil overheating ("dead-heading"). AquaIntel enforces protection in **both directions**:

| Attempted Command | Blocking Condition | Enforced Outcome |
| :--- | :--- | :--- |
| **`PUMP ON`** | `inValve == false` | **BLOCKED:** Toast `"DEAD-HEAD GUARD: Open INLET valve before starting PUMP!"` + Warning Audit Log |
| **`IN CLOSE`** | `pump == true` | **BLOCKED:** Toast `"DEAD-HEAD GUARD: Stop PUMP before closing INLET valve!"` + Warning Audit Log |

- Enforced pre-flight in Android (`ScadaSafetyEngine.validateCommand`) **and** authoritatively on ESP32 Core 1.
- Even in Simple Mode, the 1-tap **`Safe Top-Up`** macro (`AquaIntelViewModel.startSafeTopUpMacro`) strictly sequences `OVERRIDE ON -> (confirm) -> IN OPEN -> (confirm) -> PUMP ON` so a non-technical user can never violate the Dead-Head Guard.

### Interlock 2: Latched Emergency `STOP ALL`

- **Priority Override:** `STOP ALL` is the **only** command permitted to bypass an active anti-spam `pendingCommand` lock and immediately cancels any running `Safe Top-Up` macro (`cancelActiveMacro()`).
- **Actuator Action:** Forces `inValve = false`, `outValve = false`, `pump = false`, `alarm = false`.
- **Anti-Auto-Restart Latch:** Transitions strictly into **`STATE_MANUAL_OVERRIDE`** (never `STATE_IDLE` or `AUTO`), preventing automatic hysteresis from silently restarting the pump seconds after an emergency stop.
- **Hardware HUD Confirmation:** Locks SSD1306 display to `["EMERGENCY STOP ALL", "LATCHED MANUAL OFF"]`.
- **Cloud Audit:** Automatically mirrors an immutable `STOP ALL` event to `devices/{deviceId}/events/{eventId}`.

### Interlock 3: 60-Second Dry-Run Pump Lockout (`STATE_DRY_RUN_FAULT`)

- **Trigger:** While `pump == true`, if the YF-S201 flow sensor reports `flowLPM < 0.1 L/min` for **`60` consecutive seconds** (`dryRunSec >= 60`).
- **Actuator Action:** Immediately shuts off `pump = false` and `inValve = false`, asserts `alarm = true`, latches `STATE_DRY_RUN_FAULT`, and illuminates the **Red LED**.
- **Recovery:** Requires operator inspection of the source water supply followed by an explicit **`RESET`** command.

### Interlock 4: 3-Second Full Tank Stability Cutoff (`STATE_FULL`)

- **Trigger:** To prevent surface wave splashes from prematurely aborting a refill, `P4 (100%)` must remain continuously wet for **`3` consecutive seconds** (`fullStabilitySec: 1 -> 2 -> 3`).
- **Actuator Action:** Cleanly transitions `STATE_THROTTLING -> STATE_FULL`, shutting off `pump` and `inValve` while keeping `outValve = true` for household draw.

### Interlock 5: Impossible Wet-Above-Dry `PROBE_WIRING_FAULT` & Two-Step Recovery

Because gravity fills a tank strictly bottom-to-top, any higher probe reading **WET** while a lower probe reads **DRY** indicates a shorted cable, fouled electrode, or detached lower probe:

- **4-Probe Impossible Conditions (`useFiveProbes == false`):**
  - `p4 && (!p3 || !p2 || !p1)`
  - `p3 && (!p2 || !p1)`
  - `p2 && !p1`
- **5-Probe Additional Condition (`useFiveProbes == true` and `p0 != null`):**
  - `!p0 && (p1 || p2 || p3 || p4)`
- **Hard-Lockout Behavior:** `inValve = false`, `outValve = false`, `pump = false`, `alarm = true`, **Red LED** ON.
- **Two-Step Recovery (Non-Bypassable):**
  1. **Step 1 (Physical Repair):** Operator physically clears the probe short/open fault so the raw probe vector returns to a physically valid stepped state.
  2. **Step 2 (Software Acknowledgement):** Operator dispatches **`RESET`**. Sending `RESET` while the probe vector is still physically impossible is rejected so the fault cannot be masked remotely.

### Interlock 6: Manual-Only Actuator Lockout

Commands `IN OPEN`, `IN CLOSE`, `OUT OPEN`, `OUT CLOSE`, `PUMP ON`, `PUMP OFF`, `ALARM ON`, and `ALARM OFF` are **hard-blocked** unless `telemetry.isManualOverrideConfirmed == true` (`fsmState == STATE_MANUAL_OVERRIDE`) and `!watchdog.isOffline`.

---

## 3. Monotonic Cache-Safe Offline Watchdog & Anti-Spam Reconciliation

Mobile networks drop, screens lock, and phone clocks jump across timezones or NTP updates. AquaIntel eliminates stale-UI actuation hazards through three coordinated defenses:

1. **Monotonic Elapsed Clock (`SystemClock.elapsedRealtime()`):**
   - A 1-second ticker evaluates staleness against monotonic uptime—completely immune to device clock adjustments.
   - **Cloud Firestore Timeout:** `12,000 ms` (`OFFLINE_STALE_FIRESTORE_MS`) — accommodates ESP32 5s heartbeat + WAN jitter.
   - **Local WebSocket Timeout:** `6,000 ms` (`OFFLINE_STALE_WS_MS`) — fast LAN disconnect detection.
   - **Fail-Safe Lockout:** The moment `watchdog.isOffline == true`, all control buttons gray out, `ScadaSafetyEngine.validateCommand` blocks all commands, and a high-visibility offline banner renders.
2. **Cache-Safe Cloud Watchdog (`ScadaSafetyEngine.shouldAcceptCloudTelemetryForWatchdog`):**
   - Firestore's local offline cache emits cached snapshots immediately on cold start or network drop (`metadata.isFromCache == true`).
   - AquaIntel **strictly rejects** `isFromCache == true` snapshots from resetting the watchdog timer.
   - Even for server snapshots (`isFromCache == false`), the first server snapshot after connect or any subsequent snapshot must prove freshness via a **strictly increasing `heartbeatSeq`**, a **changed `bootSessionId`**, or a mutated live telemetry field (`levelPercent`, `fsmState`, actuator states, `flowLPM`, `uptimeMs`, etc.).
3. **Anti-Spam Button Lock & `requestId` ACK Reconciliation:**
   - Tapping any control button immediately disables subsequent taps (`_pendingCommandName != null`, spinner shown) until either:
     - A matching `command_ack` arrives with exact `ackRequestId == pendingRequestId` (`shouldProcessCommandAck`),
     - Telemetry confirms the target state after a `100 ms` minimum settle window (`MIN_RECONCILE_TELEMETRY_MS`), or
     - The reconciliation timeout expires (`4,000 ms` Cloud / `2,500 ms` LAN), rolling the UI cleanly back to the last confirmed ESP32 truth with a failure toast.

---

## 4. Mutually Exclusive Hardware LED Priority (`LedStatus`)

`TelemetryData.ledStatus(useFiveProbes)` guarantees that **never more than one LED** illuminates at once:

1. **Priority 1 — Red (`GPIO 13`):** Active if `hasEffectiveProbeFault || hasEffectiveDryRunFault || fsmState == STATE_CRITICAL_LOW`. Suppresses Green and Blue.
2. **Priority 2 — Green (`GPIO 19`):** Active if Red is OFF and `fsmState` is `STATE_FULL`, `STATE_IDLE`, or `STATE_MANUAL_OVERRIDE`. Suppresses Blue.
3. **Priority 3 — Blue (`GPIO 23`):** Active if Red and Green are OFF and `fsmState` is `STATE_FILLING` or `STATE_THROTTLING`.
4. **All OFF:** During `STATE_BOOT` initialization.
