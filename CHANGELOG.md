# Changelog

All notable changes to **AquaIntel IoT** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [13.0.0] — 2026 — Edge-First Cloud IoT SCADA & Smart Borderless OLED UX

A ground-up architectural evolution transitioning AquaIntel from a local ultrasonic robotics rig into an industrial-grade, edge-first IoT water management platform with Firebase Cloud Firestore, zero-trust Multi-UID security, anti-corrosion pulsed conductive sensing, and a consumer-friendly Simple/Pro Android interface.

*Project Team: K. G. L. Sandanimne, DD Kandeepn, JHN Fernando, Arshad MLM (HNDSE26.1F, NIBM).*

### Added

- **Triple-Transport Architecture (`AquaTransport`):**
  - **Firebase Cloud Firestore (`FIREBASE_CLOUD`, default):** Real-time remote monitoring and SCADA actuation across mobile/WAN networks using Google Sign-In via Jetpack Credential Manager (`GetSignInWithGoogleOption`) and Multi-UID device pairing (`devices/{deviceId}` with bounded `authorizedUids`).
  - **Local WebSocket LAN (`LOCAL_WEBSOCKET`):** Zero-login fallback over `ws://<esp32-ip>:<port>` with OkHttp 15-second ping/pong heartbeat and exponential backoff (`2s -> 4s -> 8s -> 16s -> 30s`).
  - **Offline v13.0 FSM Simulator (`SIMULATOR`):** Zero-login interactive simulator featuring **10 deterministic QA scenarios** (`NORMAL_FILL`, `THROTTLING_APPROACH`, `FULL_STABILITY`, `CRITICAL_LOW`, `DRY_RUN_COUNTDOWN`, `DRY_RUN_FAULT`, `PROBE_WIRING_FAULT`, `MANUAL_DEAD_HEAD_TEST`, `BOOT_INIT`, `WIFI_DROP`).
- **3.3V Pulsed BC547 Conductive Probe Modeling:**
  - Replaced AJ-SR04T ultrasonic assumptions with stepped discrete conductive sensing (`P1` 20%, `P2` 40%, `P3` 75%, `P4` 100%, plus optional 5th `P0` 10% probe on `GPIO 34` rendering `"N/A"` when unpopulated).
  - Added wet-above-dry anomaly cross-checking (`PROBE_WIRING_FAULT`) that hard-locks all actuators until physical repair + `RESET`.
- **Industrial SCADA Safety Interlocks (`ScadaSafetyEngine`):**
  - Full **8-State FSM** (`STATE_BOOT` through `STATE_MANUAL_OVERRIDE`).
  - **Bidirectional Dead-Head Pump Guard:** Blocks `PUMP ON` when `IN` valve is closed and blocks `IN CLOSE` while `PUMP` is running.
  - **Latched Emergency `STOP ALL`:** Immediately cancels active macros, forces all actuators OFF, and latches into `STATE_MANUAL_OVERRIDE` with `EMERGENCY STOP ALL / LATCHED MANUAL OFF` OLED HUD readout.
  - **Monotonic Cache-Safe Offline Watchdog:** Uses `SystemClock.elapsedRealtime()` (`12s` Cloud / `6s` LAN), strictly rejecting cached Firestore snapshots (`isFromCache == true`) and requiring fresh `heartbeatSeq` or changed `bootSessionId`.
  - **Anti-Replay & Anti-Spam Command Reconciliation:** Correlates every command by unique `requestId` + `targetSessionId`, locking buttons until ESP32 ACK or timeout (`4.0s` Cloud / `2.5s` LAN).
  - **Mutually Exclusive Hardware LED Priority:** Enforced **Red > Green > Blue** LED state derivation.
- **Consumer-Friendly Simple / Pro UX & Pure-Black Borderless OLED Aesthetic:**
  - Launches in jargon-free **Simple Mode** by default with a 1-tap **Pro** toggle in the top bar for full SCADA controls and mirrored OLED HUD.
  - Deterministic `<1 ms` **`SmartTankAdvisor`** providing plain-English tank status, 500 L nominal fill ETA, humanized event logs, and safe 1-tap guided actions.
  - **Dead-Head-Safe `Safe Top-Up` Macro:** Automatically sequences `OVERRIDE ON -> IN OPEN -> PUMP ON` awaiting hardware confirmation at each step, aborting instantaneously on `STOP ALL`, fault, or offline transition.
  - **Pure-Black (`#000000`) Borderless OLED Surface:** Eliminated classical card boxes and heavy strokes across Dashboard, Analytics, and Settings in favor of open whitespace and dynamic aquatic glow.
- **Persistence, Security & Automated Verification:**
  - Upgraded local **Room Database (`v2`, Room `2.7.0`)** with throttled 2-second snapshot recording and automatic row pruning (`MAX_SNAPSHOT_ROWS = 1000`, `MAX_LOG_ROWS = 300`, pruned every 50 inserts).
  - Added **Cloud Loopback Test** in Settings for verifying Firestore write/read round-trips without physical hardware.
  - Authored zero-trust **`firestore.rules`** with strict 20-field telemetry validation, 12 whitelisted commands, immutable `events/{eventId}` audit trail, and **5 automated Firestore Emulator rules tests** (`firestore.test.js`).
  - Expanded JVM unit test coverage to **17 safety & advisor tests** in `AquaIntelSafetyTest.kt` plus Robolectric and smoke tests.
  - Created academic-grade modular engineering documentation suite (`docs/`), Apache 2.0 `LICENSE`, `SECURITY.md`, `CONTRIBUTING.md`, and GitHub governance templates.

### Changed

- Upgraded Android toolchain to **Gradle `9.6.0`**, **AGP `9.5.3`**, **Kotlin `2.2.10`**, **KSP `2.3.6`**, **Compile/Target SDK `36`**, and **Firebase BoM `34.15.0`**.
- Consolidated ViewModel state into a single `@Immutable DashboardUiState` with `distinctUntilChanged()` and `SharingStarted.WhileSubscribed(5_000L)` for smooth 60–120 FPS Compose rendering.
- Migrated preferences to **Jetpack DataStore (`1.1.7`)** (`AppConfig`) storing dynamic LAN IP/port, `deviceId`, `esp32AuthUid`, `transportMode`, `useFiveProbes`, and `isProMode`.

### Removed

- Eliminated legacy ultrasonic distance-to-percentage smoothing formulas that produced false level drops from tank surface ripples and condensation.
- Removed all boxed card borders (`BorderStroke`, `.border()`, and `OutlinedTextField` boxes) in favor of borderless pure-black OLED composition.

---

## [12.0.0] — 2025 — Local Ultrasonic Robotics Prototype (Legacy Baseline)

Initial proof-of-concept robotics controller built for local Wi-Fi bench demonstrations.

### Added

- Local-only ESP32 WebSocket control with basic manual relay toggling (`IN`, `OUT`, `PUMP`, `ALARM`).
- Single-sensor AJ-SR04T waterproof ultrasonic level estimation and initial YF-S201 pulse counting.
- Basic Android Compose dashboard with static local IP entry and dark card-based telemetry layout.

### Known Limitations Resolved in v13.0.0

- Ultrasonic transducer exhibited a 20 cm near-field blind zone and false spikes from inlet splashing/condensation.
- No remote internet access (LAN-only) and no zero-trust authentication.
- Lacked formal Bidirectional Dead-Head Pump Guard, monotonic offline watchdog, and non-technical user guidance.
