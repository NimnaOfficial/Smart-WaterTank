# System Architecture — AquaIntel IoT v13.0

This document details the end-to-end software and edge-control architecture of **AquaIntel IoT v13.0**, covering the ESP32 Dual-Core FreeRTOS split, the Android MVVM data flow, triple-transport abstraction, Compose rendering performance, and bounded local persistence.

---

## 1. Architectural Philosophy: Edge-First Sovereignty

Water pumps and 12V solenoid valves cannot depend on cloud round-trip latency or continuous Wi-Fi availability to stay safe. AquaIntel v13.0 enforces a strict **Edge-First SCADA** hierarchy:

1. **ESP32 Core 1 (Hard Real-Time Autonomous Safety):** Exclusively owns the 8-state Finite State Machine (FSM), pulsed BC547 probe scanning, YF-S201 flow counting, relay switching, and every hardware cutoff (`60s` dry-run, `3s` full stability, `PROBE_WIRING_FAULT`, Dead-Head Guard). Core 1 executes identically with **zero Wi-Fi or internet connectivity**.
2. **ESP32 Core 0 (Asynchronous Cloud & LAN Bridge):** Handles Wi-Fi station management, Firebase Auth token refresh, HTTPS Firestore REST telemetry/command polling, and the Local LAN WebSocket server (`:8765`). Core 0 communicates with Core 1 solely through non-blocking FreeRTOS queues and mutex-protected state snapshots.
3. **Android Mobile SCADA Client (Supervisory & Consumer UX):** Mirrors Core 1 truth with deterministic pre-flight validation (`ScadaSafetyEngine`), anti-spam command locking, monotonic cache-safe offline detection, and dual **Simple / Pro** presentation.

---

## 2. Dual-Core ESP32 FreeRTOS Split

```mermaid
flowchart LR
    subgraph CORE1["ESP32 Core 1 — Deterministic Real-Time Safety (Priority High)"]
        direction TB
        C1_SENS["Pulsed BC547 Scanner (GPIO 18)\n+ YF-S201 ISR (GPIO 25 · 450 p/L)"]
        C1_FSM["8-State FSM & Interlocks\nDead-Head · 60s Dry-Run · 3s Full\nProbe Anomaly Hard-Lock"]
        C1_ACT["Relay Driver (GPIO 26,27,4,15)\nOLED HUD (21/22) · LEDs (13,19,23)"]
        C1_SENS --> C1_FSM --> C1_ACT
    end

    subgraph IPC["Thread-Safe FreeRTOS IPC"]
        Q_CMD["Command Queue\n(requestId + targetSessionId)"]
        M_TEL["Telemetry Snapshot Mutex\n(heartbeatSeq + bootSessionId)"]
    end

    subgraph CORE0["ESP32 Core 0 — Network & Cloud Comms (Priority Normal)"]
        direction TB
        C0_WIFI["Wi-Fi Auto-Reconnect\n& SNTP Time Sync"]
        C0_FB["Firebase Firestore REST Bridge\n5s Heartbeat + Event-Driven Push\nCommand Poll & ACK Writer"]
        C0_WS["Local WebSocket Server (:8765)\n1s LAN Telemetry Broadcast\nDirect Command Handler"]
        C0_WIFI --> C0_FB
        C0_WIFI --> C0_WS
    end

    CORE0 -->|"Enqueue Validated Cmd"| Q_CMD --> C1_FSM
    C1_FSM -->|"Publish Immutable State"| M_TEL --> CORE0
```

**Why this dual-core isolation matters:** TLS handshakes during Firebase token renewal or Firestore HTTP calls can momentarily block for 300–1,500 ms. By pinning all networking to **Core 0**, **Core 1** maintains deterministic sub-50 ms sensor scanning and relay response even during severe WAN packet loss.

---

## 3. Android Application Architecture (Clean MVVM)

The Android client is written 100% in **Kotlin `2.2.10`** with **Jetpack Compose Material 3**, targeting **Android SDK `36`** (`minSdk 24`).

### Layer Breakdown

| Layer | Key Classes | Responsibility |
| :--- | :--- | :--- |
| **Application & Entry** | `AquaIntelApp`, `MainActivity` | Global uncaught crash logging, safe `FirebaseApp.initializeApp`, Edge-to-Edge (`enableEdgeToEdge()`) Compose host, Jetpack `CredentialManager` Google Sign-In & silent session restore |
| **Authentication** | `GoogleAuthHelper` (`CloudAuthUser`, `authStateFlow`) | Wraps `FirebaseAuth` state in a Kotlin `Flow`; zero anonymous sign-in |
| **Transport Abstraction** | `AquaTransport`, `AquaFirebaseClient`, `AquaWebSocketClient`, `FirestoreErrorHandler` | Unified sealed `TransportEvent` and `ConnectionState` streams across Cloud Firestore (`live/telemetry`, `live/command`, `live/command_ack`, `events/*`) and Local WebSocket (`OkHttp 4.10.0`) |
| **Domain Safety & Intelligence** | `TelemetryData`, `ProbeStates`, `LedStatus`, `FsmState`, `ScadaCommand`, `ScadaSafetyEngine`, `SmartTankAdvisor` | Pure Kotlin, Android-UI-free deterministic safety validation, LED priority (`Red > Green > Blue`), cache-safe cloud watchdog validation, `<1 ms` plain-English user guidance & 500 L fill ETA |
| **Local Persistence** | `AquaDatabase` (Room `2.7.0`, v2), `AquaDao`, `TelemetrySnapshot`, `ActivityLog`, `AppPreferencesRepository` (DataStore `1.1.7`) | Offline-capable trend charts, activity audit history with auto-pruning, and persisted `AppConfig` (dynamic LAN IP/port, `deviceId`, `esp32AuthUid`, `transportMode`, `useFiveProbes`, `isProMode`) |
| **State Management** | `AquaIntelViewModel`, `@Immutable DashboardUiState` | Orchestrates triple-transport routing, 1s monotonic watchdog ticker, anti-spam pending command reconciliation, 3-step `Safe Top-Up` macro, and 10-scenario offline v13.0 FSM simulator |
| **Presentation (Compose M3)** | `DashboardScreen`, `SimpleHomeCards`, `SmartAdvisorCard`, `HeroTankTelemetryCard`, `MasterScadaBar`, `ManualActuatorGrid`, `ProbeStatusRail`, `FlowAndOledHudCard`, `SafetyBannerStack`, `WaterTankVisualizer`, `AnalyticsLogsScreen`, `ConsumptionChart`, `SettingsModal` | Pure-black (`#000000`) borderless OLED UI with dynamic aquatic radial glow, 1-tap Simple/Pro mode switch, and `Modifier.testTag` accessibility coverage |

---

## 4. Triple-Transport Coordination (`AquaIntelViewModel`)

`AquaIntelViewModel` observes `combine(prefsRepo.appConfig, _authUser)` and guarantees that **at most one transport is active at any instant**:

1. **`TransportMode.FIREBASE_CLOUD` (Default):**
   - Disconnects `AquaWebSocketClient` and cancels any simulator coroutine.
   - If `!user.isSignedIn`, sets `ConnectionState.AUTH_REQUIRED` and locks controls (`isOffline = true`).
   - Once signed in via Google Credential Manager, connects `AquaFirebaseClient` to the named Firestore database (`R.string.firestore_database_id`) for `devices/{deviceId}`, ensuring device ownership (`ownerUid`) and syncing `authorizedUids`.
2. **`TransportMode.LOCAL_WEBSOCKET` (Zero-Login LAN Fallback):**
   - Disconnects `AquaFirebaseClient` and stops simulation.
   - Connects `AquaWebSocketClient` to `ws://<serverIp>:<serverPort>` with OkHttp's **15-second WebSocket ping interval** and bounded **exponential reconnect backoff (`2s -> 4s -> 8s -> 16s -> 30s`)**.
3. **`TransportMode.SIMULATOR` (Zero-Login Offline QA Engine):**
   - Disconnects both network transports and launches an in-memory 1-second tick FreeRTOS FSM replica supporting **10 deterministic `QaScenario` presets** and interactive manual overrides.

---

## 5. Compose Performance & State Immutability Strategy

To maintain fluid 60–120 FPS animation (such as the liquid wave canvas in `WaterTankVisualizer`) without dropped frames on mid-range Android devices:

- **Single Consolidated `@Immutable DashboardUiState`:** Ten internal `StateFlow`s are merged in `AquaIntelViewModel` via `combine(...)`, guarded by `.distinctUntilChanged()`, and exposed via `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), DashboardUiState())`.
- **Lifecycle-Aware Collection:** Composables collect state via `collectAsStateWithLifecycle()`, automatically pausing upstream collection 5 seconds after backgrounding.
- **Background Threading:** Incoming JSON parsing (`handleIncomingMessage`) executes on `Dispatchers.Default`; all Room inserts, pruning queries, and Firestore critical event mirroring execute on `Dispatchers.IO`.
- **Zero-Border Pure-Black OLED Rendering:** Every screen uses `#000000` (`PureBlack`) with open spatial rhythm and subtle radial aquatic glow rather than nested `Card` elevation shadows or stroke borders—reducing overdraw and OLED pixel power consumption.

---

## 6. Bounded Local Persistence & Auto-Pruning

| Store | Engine | Schema / Keys | Retention & Pruning Policy |
| :--- | :--- | :--- | :--- |
| **Telemetry Trends** | Room v2 (`telemetry_snapshots`) | `levelPercent`, `flowRateLpm`, `totalLiters`, `pulses`, `fsmState`, actuator booleans, `probeFault`, `dryRunFault`, `timestamp` | Inserted at most once every **2,000 ms** (`persistSnapshotThrottled`); pruned every **50 inserts** to retain the latest **1,000 rows** (`MAX_SNAPSHOT_ROWS`). UI queries latest 40 snapshots for smooth chart rendering. |
| **Audit Event Logs** | Room v2 (`activity_logs`) | `timestamp`, `message`, `type` (`FSM`, `COMMAND`, `FAULT`, `WARNING`, `INFO`) | Pruned every **50 inserts** to retain the latest **300 rows** (`MAX_LOG_ROWS`). UI queries latest 100 entries and humanizes technical messages in Simple Mode (`SmartTankAdvisor.humanizeLogMessage`). |
| **App Configuration** | Jetpack DataStore (`aqua_settings`) | `transportMode`, `deviceId`, `esp32AuthUid`, `serverIp`, `serverPort`, `simulationMode`, `useFiveProbes`, `isProMode` | Lightweight async protobuf/preferences store—survives app restarts and dynamic university Wi-Fi IP changes without code edits. |

---

## 7. Adaptive Simple / Pro UX Architecture

AquaIntel v13.0 launches in **Simple Mode** (`isProMode = false`) so non-technical household operators never face raw SCADA jargon or Dead-Head interlock mistakes:

- **`SmartTankAdvisor` (`<1 ms` Pure Kotlin):** Evaluates telemetry, watchdog staleness, auth state, and active macros to produce a single `SmartAdvisorState` (`HEALTHY`, `ACTIVE`, `ATTENTION`, `CRITICAL`) with plain-English headline, explanation, nominal **500 L fill ETA** (`estimateFillMinutes`), and one safe primary action (`SmartQuickAction`).
- **Guided 3-Step `Safe Top-Up` Macro (`startSafeTopUpMacro`):** When a Simple Mode user taps *Top Up Tank*, the ViewModel executes `OVERRIDE ON -> IN OPEN -> PUMP ON` sequentially, waiting for ESP32 confirmation at every step (`4.5s` Cloud / `3.0s` LAN step timeout) and aborting instantaneously if `STOP ALL`, a safety fault, or an offline transition occurs.
- **1-Tap Pro Mode Toggle:** Flipping the borderless `[Simple | Pro]` segmented pill in `AquaTopBar` reveals the full industrial SCADA workspace: `MasterScadaBar`, `ProbeStatusRail` (with per-pin GPIO badges), `FlowAndOledHudCard` (exact 2-line SSD1306 mirror + YF-S201 pulses), and `ManualActuatorGrid`.
