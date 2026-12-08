# AquaIntel IoT v13.0 — Edge-First Dual-Core Automated Water Management & Mobile SCADA System

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin 2.2.10" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
  <img src="https://img.shields.io/badge/ESP32-Dual--Core%20FreeRTOS-E7352C?style=for-the-badge&logo=espressif&logoColor=white" alt="ESP32 Dual-Core FreeRTOS" />
  <img src="https://img.shields.io/badge/Firebase-Cloud%20Firestore-FFCA28?style=for-the-badge&logo=firebase&logoColor=black" alt="Firebase Cloud Firestore" />
  <img src="https://img.shields.io/badge/OkHttp-WebSockets%204.10-000000?style=for-the-badge&logo=square&logoColor=white" alt="OkHttp WebSockets" />
  <img src="https://img.shields.io/badge/Room%20DB-v2.7.0-3DDC84?style=for-the-badge&logo=android&logoColor=black" alt="Room DB 2.7.0" />
  <img src="https://img.shields.io/badge/License-Apache%202.0-blue?style=for-the-badge" alt="Apache 2.0 License" />
  <img src="https://img.shields.io/badge/Release-v13.0%20Production-00E5FF?style=for-the-badge" alt="Status v13.0" />
</p>

> **Academic Engineering Capstone — HND in Software Engineering (HNDSE26.1F), National Institute of Business Management (NIBM)**
> Author: **K. G. L. Sandanimne** ([@NimnaOfficial](https://github.com/NimnaOfficial)) · Repository: [NimnaOfficial/AquaIntel-IoT](https://github.com/NimnaOfficial/AquaIntel-IoT)
> Contributors: **DD Kandeepn**, **JHN Fernando**, **Arshad MLM**

---

## Executive Abstract

Domestic and light-industrial overhead water storage systems routinely suffer from overflow wastage, catastrophic dry-run pump burnout, and unreliable level sensing caused by condensation and surface ripple noise in ultrasonic transducers (such as the AJ-SR04T). **AquaIntel IoT v13.0** resolves these failure modes by transitioning from a fragile local robotics prototype (v12.0) into an **edge-first, dual-core FreeRTOS IoT SCADA platform** paired with a consumer-grade Android mobile control suite.

At the hardware edge, an ESP32 executes an autonomous **8-state Finite State Machine (FSM)** exclusively on **Core 1**, reading a **3.3V pulsed BC547 conductive probe array** (`GPIO 18` pulsed excitation) alongside a calibrated **YF-S201 Hall-effect flow meter** (`450 pulses/L`). Because safety interlocks execute locally on Core 1, tank protection never degrades during Wi-Fi or WAN outages. **Core 0** independently bridges real-time telemetry and reboot-safe SCADA commands over **Firebase Cloud Firestore** (with zero-trust Multi-UID authorization) and a **Local LAN WebSocket** fallback. On mobile, the Android app introduces a **pure-black borderless OLED interface** that opens in jargon-free **Simple Mode**—guided by a deterministic `<1 ms` **SmartTankAdvisor** and Dead-Head-safe 1-tap macros—while offering an instant **Pro Mode** toggle for full industrial SCADA telemetry, probe rails, and OLED HUD mirroring.

---

## Key Highlights & Engineering Innovations

- **Dual-Core Edge-First Reliability:** ESP32 **Core 1** owns deterministic probe pulsing, flow metering, relay actuation, and all safety cutoffs 100% offline; **Core 0** isolates TLS/Firestore REST traffic and local WebSocket sessions so network jitter can never stall pump cutoffs.
- **3.3V Pulsed BC547 Conductive Probe Array:** Replaces ultrasonic blind-spot and water-ripple instability with stepped discrete sensing (`20%`, `40%`, `75%`, `100%` + optional `P0` `10%` on `GPIO 34`). Pulsing excitation via `GPIO 18` cuts probe electrolysis by **~98%**, while wet-above-dry logic instantly raises `PROBE_WIRING_FAULT` and hard-locks all actuators.
- **Industrial SCADA Safety Interlocks:** Enforces an **8-State FSM**, **Bidirectional Dead-Head Pump Guard** (blocks `PUMP ON` if `IN` valve is closed and blocks `IN CLOSE` while `PUMP` is running), latched `STOP ALL -> STATE_MANUAL_OVERRIDE`, **60s Dry-Run Lockout** (`< 0.1 L/min`), **3s Full Stability** cutoff debounce, **Two-Step Probe Fault Recovery**, and a **Monotonic Cache-Safe Offline Watchdog** (`12s` Cloud / `6s` LAN).
- **Adaptive Simple / Pro Mobile UX:** Launches in everyday **Simple Mode** on a pure-black (`#000000`) borderless OLED canvas with dynamic aquatic glow, deterministic `SmartTankAdvisor`, 1-tap Dead-Head-safe **Safe Top-Up** (`OVERRIDE ON -> IN OPEN -> PUMP ON`), 500 L nominal fill ETA, and a 1-tap **Pro Mode** pill for full SCADA controls and mirrored hardware OLED HUD.
- **Triple-Transport Architecture:** Seamlessly switches between **Firebase Cloud Firestore** (Google Sign-In via Jetpack Credential Manager + Multi-UID ESP32 pairing), **Local WebSocket LAN** (`ws://<ip>:8765`, zero login required), and an offline **10-Scenario v13.0 FSM Simulator** for viva demos and regression QA.

---

## End-to-End System Architecture

```mermaid
flowchart TB
    subgraph HW["Hardware Edge Layer (12V Power + 3.3V Logic, Star Grounded)"]
        direction LR
        PROBES["3.3V Pulsed BC547 Probes\nGPIO 18 Pulse · P1-P4 (+ Opt P0)"]
        FLOW["YF-S201 Flow Meter\nGPIO 25 · 450 pulses/L"]
        RELAYS["4-Ch Opto-Isolated Relays\nIN · OUT · PUMP · ALARM\n(1N4007 Flyback · No JD-VCC Jumper)"]
        UI_HW["SSD1306 OLED (I2C 21/22)\nMutually Exclusive LEDs\nRed > Green > Blue"]
    end

    subgraph ESP32["ESP32 Dual-Core FreeRTOS Controller"]
        direction LR
        CORE1["Core 1: Autonomous Safety Engine\n8-State FSM · Dead-Head Guard\n60s Dry-Run · 3s Full Debounce\nProbe Fault Lockout (100% Offline)"]
        CORE0["Core 0: Comms & Telemetry Bridge\nFirestore REST/Auth (5s Heartbeat)\nLocal WebSocket Server (:8765)\nAnti-Replay requestId + bootSessionId"]
        CORE1 <-->|"FreeRTOS Queues\n(Non-Blocking)"| CORE0
    end

    subgraph TRANSPORT["Triple-Transport Connectivity"]
        direction LR
        CLOUD["Firebase Cloud Firestore\nMulti-UID Zero-Trust Rules\ndevices/{deviceId}/live/*\ndevices/{deviceId}/events/*"]
        LAN["Local WebSocket LAN\nws://esp32-ip:8765\nOkHttp 15s Ping + Backoff"]
        SIM["Offline v13.0 FSM Simulator\n10 Built-in QA Scenarios\n(Zero Network / Zero Login)"]
    end

    subgraph ANDROID["Android Mobile SCADA App (Kotlin 2.2.10 · Jetpack Compose M3)"]
        direction TB
        CLIENTS["AquaTransport Clients\nAquaFirebaseClient · AquaWebSocketClient\nCredentialManager Google Sign-In"]
        VM["AquaIntelViewModel (MVVM)\n@Immutable DashboardUiState · Monotonic Watchdog\nScadaSafetyEngine · SmartTankAdvisor (<1ms)"]
        LOCAL["Local Persistence\nRoom DB v2 (1000 Snapshots / 300 Logs Auto-Pruned)\nDataStore Preferences (AppConfig)"]
        COMPOSE["Pure-Black Borderless OLED Compose UI\nSimple Mode (Advisor + Safe Top-Up) | Pro Mode (Full SCADA)\nTrends & Audit Logs · Settings & Multi-UID Pairing"]
        CLIENTS --> VM
        VM <--> LOCAL
        VM --> COMPOSE
    end

    PROBES --> CORE1
    FLOW --> CORE1
    CORE1 --> RELAYS
    CORE1 --> UI_HW

    CORE0 <-->|"HTTPS / TLS"| CLOUD
    CORE0 <-->|"LAN Wi-Fi"| LAN

    CLOUD <--> CLIENTS
    LAN <--> CLIENTS
    SIM --> VM
```

> Deep-dive architecture, coroutine threading, and Compose recomposition notes: see [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

---

## Hardware & Conflict-Free ESP32 GPIO Pinout Summary

| ESP32 GPIO | Direction | Subsystem / Signal | Function & Electrical Role |
| :---: | :---: | :--- | :--- |
| **GPIO 26** | Output | Inlet Solenoid Relay (`IN`) | Controls 12V normally-closed inlet solenoid valve |
| **GPIO 27** | Output | Outlet Solenoid Relay (`OUT`) | Controls 12V outlet distribution valve (locked closed `< 20%`) |
| **GPIO 4** | Output | Water Pump Relay (`PUMP`) | Controls 12V water pump (strictly interlocked with `IN` valve) |
| **GPIO 15** | Output | Alarm / Buzzer Relay (`ALARM`) | Drives audible alert during Critical Low & Fault lockouts |
| **GPIO 21** | I2C SDA | SSD1306 128×64 OLED | Local SCADA HUD line 1 & line 2 status mirror |
| **GPIO 22** | I2C SCL | SSD1306 128×64 OLED | I2C clock for local hardware display |
| **GPIO 13** | Output | Status LED — **Red** | Highest priority: Faults (`DRY_RUN`, `PROBE_WIRING_FAULT`) & `CRITICAL_LOW` |
| **GPIO 19** | Output | Status LED — **Green** | Medium priority: Safe steady states (`FULL`, `IDLE`, `MANUAL_OVERRIDE`) |
| **GPIO 23** | Output | Status LED — **Blue** | Lowest priority: Active water intake (`FILLING`, `THROTTLING`) |
| **GPIO 25** | Input (ISR) | YF-S201 Flow Sensor | Hall-effect interrupt input (`450 pulses/L`, 5V→3.3V divider) |
| **GPIO 18** | Output | Probe Excitation Pulse | Pulses 3.3V common probe rail briefly per scan (~98% less electrolysis) |
| **GPIO 32** | Input | Conductive Probe `P1` (20%) | BC547 NPN transistor stage — Low / Critical threshold |
| **GPIO 33** | Input | Conductive Probe `P2` (40%) | BC547 NPN transistor stage — Mid-Low hysteresis start threshold |
| **GPIO 14** | Input | Conductive Probe `P3` (75%) | BC547 NPN transistor stage — Throttling approach threshold |
| **GPIO 5** | Input | Conductive Probe `P4` (100%) | BC547 NPN transistor stage — Full tank 3s stability trigger |
| **GPIO 34** | Input (Opt) | Conductive Probe `P0` (10%) | Optional 5th ultra-low probe (input-only ADC/GPIO; renders `N/A` if omitted) |

**Power & Protection Architecture:**
- **12V 3A Main Power Rail** feeds inductive loads (pump & solenoid valves) with **1N4007 flyback diodes** across every coil to suppress back-EMF spikes.
- **LM2596 Buck Converter** regulates a clean **5.0V rail** with local electrolytic/ceramic decoupling capacitors (`470 µF` + `100 nF`).
- **Opto-Isolated Relay Separation:** The `JD-VCC / VCC` jumper is **removed** so relay coils draw strictly from the external 5V rail, preventing ESP32 brownouts.
- **Star Grounding:** Logic GND, sensor GND, and 12V power return converge at a single Star Ground node to eliminate ground-loop bounce on `GPIO 25` flow interrupts and `BC547` bases.

> Full circuit notes, BOM, and bench commissioning procedure: see [`docs/HARDWARE_AND_WIRING.md`](docs/HARDWARE_AND_WIRING.md).

---

## 8-State Finite State Machine (FSM) & Hardware LED Priority

Hardware LEDs follow a **strictly mutually exclusive** priority hierarchy (**Red > Green > Blue**) verified by unit tests—no two LEDs illuminate simultaneously.

| State / Fault Wire Name | Trigger / Entry Condition | `IN` Valve | `PUMP` | `OUT` Valve | `ALARM` | Active LED |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: |
| **`STATE_BOOT`** | Power-on / ESP32 reboot initialization (`bootSessionId` rotated) | OFF | OFF | OFF | OFF | None |
| **`STATE_IDLE`** | Healthy band (`40%–75%`), automatic hysteresis waiting | OFF | OFF | ON | OFF | **Green** |
| **`STATE_FILLING`** | Level drops to `<= 40%` (starts auto refill) | ON | ON | ON | OFF | **Blue** |
| **`STATE_THROTTLING`** | Level reaches `>= 75%` (controlled top-off approaching `100%`) | ON | ON | ON | OFF | **Blue** |
| **`STATE_FULL`** | `P4 (100%)` continuously wet for `3s` (`fullStabilitySec == 3`) | OFF | OFF | ON | OFF | **Green** |
| **`STATE_CRITICAL_LOW`** | Level `< 20%` (`P1` dry) — emergency refill + conserve reserve | ON | ON | **LOCKED OFF** | **ON** | **Red** |
| **`STATE_DRY_RUN_FAULT`** | `PUMP` ON for `>= 60s` with `flowLPM < 0.1 L/min` (latched lockout) | OFF | **LOCKED OFF** | ON | **ON** | **Red** |
| **`STATE_MANUAL_OVERRIDE`** | Operator sends `OVERRIDE ON` or emergency **`STOP ALL`** latch | Manual | Manual (Guarded) | Manual | Manual | **Green** |
| **`PROBE_WIRING_FAULT`** *(Overlay)* | Impossible wet-above-dry probe vector (e.g., `P4=WET` while `P1=DRY`) | **HARD OFF** | **HARD OFF** | **HARD OFF** | **ON** | **Red** |

> Formal interlock proofs, Dead-Head Guard rules, and two-step fault recovery: see [`docs/SAFETY_INTERLOCKS.md`](docs/SAFETY_INTERLOCKS.md).

---

## Mobile App Screenshots & Hardware Showcase

Drop real device captures and bench rig photos into [`docs/assets/`](docs/assets/README.md) using the filenames below to populate this showcase without editing Markdown:

| Simple Home (Borderless OLED) | Pro SCADA Dashboard | Smart Advisor & Fault Recovery |
| :---: | :---: | :---: |
| ![Simple Home Dashboard](docs/assets/simple-dashboard.png) | ![Pro SCADA Dashboard](docs/assets/pro-scada-dashboard.png) | ![Smart Advisor Fault Recovery](docs/assets/smart-advisor-fault.png) |
| *Jargon-free consumer home with dynamic aquatic glow, fill ETA, and 1-tap Safe Top-Up* | *Full SCADA control deck, BC547 probe rail, YF-S201 telemetry, and mirrored OLED HUD* | *Guided fault diagnosis, 1-tap safe recovery, and strict offline/interlock protection* |

| Trends & Activity Audit Logs | Physical ESP32 Hardware Rig |
| :---: | :---: |
| ![Trends and Audit Logs](docs/assets/trends-analytics.png) | ![ESP32 Hardware Rig](docs/assets/hardware-rig.jpg) |
| *Room-backed water level/flow charts & humanized/raw audit event timeline* | *Star-grounded 12V actuator bench with pulsed BC547 probes, YF-S201, and SSD1306 OLED* |

---

## Quick Start, Build & Cloud Pairing Guide

### Prerequisites

- **Android Studio** (Meerkat / Ladybug or newer) with Android SDK **API 36** (`minSdk 24`)
- **JDK 11+** (configured in Gradle toolchain)
- **Gradle Wrapper `9.6.0`** (AGP `9.5.3`, Kotlin `2.2.10`, KSP `2.3.6`, Firebase BoM `34.15.0`)
- **Node.js 20+** and **Firebase CLI** *(optional, for running the local Firestore Security Rules emulator test suite)*

### 1. Clone, Build & Verify Tests

```bash
git clone https://github.com/NimnaOfficial/AquaIntel-IoT.git
cd AquaIntel-IoT

# Optional: inspect sanitized configuration reference
cp .env.example .env

# Run all 19 JVM / Robolectric unit tests (17 SCADA safety & advisor + 2 smoke) & build debug APK
./gradlew testDebugUnitTest assembleDebug

# Optional: verify all 5 Firestore zero-trust Security Rules tests locally
firebase emulators:exec --only firestore "node --test firestore.test.js"
```

> Full test catalog and 10-scenario simulator walkthrough: see [`docs/QA_AND_TESTING.md`](docs/QA_AND_TESTING.md).

### 2. Firebase Cloud Multi-UID Pairing (3-Step Setup)

AquaIntel v13.0 enforces **zero-trust Multi-UID Firestore Security Rules** (`firestore.rules`)—anonymous login is prohibited, and every device document explicitly lists only its owner and paired ESP32 firmware UID.

1. **Claim the Device on Android:** Open AquaIntel, select **Cloud** transport in **Settings**, and tap **Sign in with Google** (Jetpack Credential Manager). On first connection, the app claims `devices/{deviceId}` (default `aquaintel_01`) with your immutable `ownerUid`.
2. **Create the ESP32 Device Account:** In the **Firebase Console → Authentication → Users**, enable **Email/Password** and create a dedicated device user (e.g., `esp32-tank01@yourdomain.local`). Copy its generated **User UID**.
3. **Authorize the ESP32 UID:** In AquaIntel **Settings → Firebase Cloud**, paste the ESP32 Auth UID into **ESP32 Auth UID** and save. The app atomically updates `authorizedUids` on `devices/{deviceId}` (bounded to 1–10 UIDs) and allows you to run the built-in **Cloud Loopback Test** immediately to verify end-to-end Firestore round-trip telemetry.

### 3. Local WebSocket LAN & Offline Simulator (Zero Login Required)

- **Local WebSocket LAN:** Open **Settings → Transport → Local LAN**, enter your ESP32's dynamic LAN IP (e.g., `192.168.1.100`) and port (`8765`), and connect over `ws://`—ideal for university lab Wi-Fi networks without WAN access.
- **10-Scenario v13.0 FSM Simulator:** Open **Settings → Transport → Simulator** (or tap **Try Interactive Demo** on the Smart Advisor card when signed out) to launch all 10 deterministic hardware fault, throttling, dry-run, dead-head, and Wi-Fi-drop scenarios directly on-device with zero login or hardware required.

---

## Repository Structure & Deep-Dive Documentation Index

```text
AquaIntel-IoT/
├── README.md                          # Master academic overview & viva entry point
├── LICENSE                            # Apache License 2.0 (Copyright 2026 K. G. L. Sandanimne)
├── CHANGELOG.md                       # Semantic version history (v12.0 -> v13.0)
├── CONTRIBUTING.md                    # Kotlin/Compose style, testing & safety-first PR rules
├── SECURITY.md                        # Cloud Multi-UID security + 12V/3.3V electrical safety
├── .gitignore                         # Audited Android, Firebase, keystore & IDE ignore rules
├── .env.example                       # Sanitized environment placeholder template
├── firebase.json                      # Named Firestore database & local emulator config
├── firebase-blueprint.json            # Formal Firestore entity & collection schema blueprint
├── firestore.rules                    # Zero-trust Multi-UID Firestore Security Rules
├── firestore.test.js                  # 5 automated Firestore Emulator rules tests (node --test)
├── docs/
│   ├── ARCHITECTURE.md                # Dual-core split, MVVM, Compose performance, Room & DataStore
│   ├── PROTOCOL_AND_FIREBASE.md       # JSON/Firestore contracts, Multi-UID pairing, Spark quota math, ESP32 snippets
│   ├── SAFETY_INTERLOCKS.md           # Formal 8-state FSM, Dead-Head Guard, watchdogs & fault recovery
│   ├── HARDWARE_AND_WIRING.md         # ESP32 GPIO table, pulsed BC547 probes, Star Grounding, BOM
│   ├── QA_AND_TESTING.md              # 17 JUnit tests, 5 rules tests, 10 simulator scenarios, bench checklist
│   └── assets/
│       └── README.md                  # Screenshot & hardware rig photography drop-in guide
├── .github/
│   ├── ISSUE_TEMPLATE/
│   │   ├── bug_report.md              # Structured bug report (transport, FSM state, logs)
│   │   └── feature_request.md         # Feature & safety impact proposal template
│   └── PULL_REQUEST_TEMPLATE.md       # PR template with mandatory v13.0 Safety Interlock checklist
└── app/
    ├── build.gradle.kts               # Android module config (SDK 36, Compose M3, Room, Firebase)
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml    # Minimal permissions (INTERNET, ACCESS_NETWORK_STATE, VIBRATE)
        │   ├── res/xml/network_security_config.xml
        │   └── java/com/example/
        │       ├── AquaIntelApp.kt    # Application bootstrap & safe Firebase initialization
        │       ├── MainActivity.kt    # Edge-to-Edge Compose host, CredentialManager & navigation
        │       ├── auth/              # GoogleAuthHelper (Credential Manager + Auth Flow)
        │       ├── data/
        │       │   ├── local/         # AquaDatabase v2, AquaDao, TelemetrySnapshot, ActivityLog
        │       │   ├── models/        # Telemetry, FsmState, ScadaSafetyEngine, SmartTankAdvisor
        │       │   └── preferences/   # AppPreferencesRepository & AppConfig (DataStore)
        │       ├── network/           # AquaTransport, AquaFirebaseClient, AquaWebSocketClient
        │       ├── ui/
        │       │   ├── components/    # WaterTankVisualizer, ProbeStatusRail, ConsumptionChart, etc.
        │       │   ├── screens/       # DashboardScreen, AnalyticsLogsScreen, SettingsModal, dashboard/*
        │       │   └── theme/         # Pure-Black Borderless OLED Color, Theme & Typography
        │       └── viewmodel/         # AquaIntelViewModel (Triple-Transport, Watchdog, Safe Top-Up)
        └── test/java/com/example/
            ├── AquaIntelSafetyTest.kt # 17 JUnit tests (probes, LEDs, interlocks, watchdog, advisor)
            ├── ExampleRobolectricTest.kt
            └── ExampleUnitTest.kt
```

### Engineering Documentation Index

| Document | Focus Area |
| :--- | :--- |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | Dual-core ESP32 FreeRTOS split, Android MVVM, `@Immutable` Compose optimization, Room pruning, borderless Simple/Pro UX |
| [`docs/PROTOCOL_AND_FIREBASE.md`](docs/PROTOCOL_AND_FIREBASE.md) | Unified JSON & Firestore schemas, Multi-UID pairing, Spark free-tier quota math, ESP32 JSON & Firestore REST reference snippets |
| [`docs/SAFETY_INTERLOCKS.md`](docs/SAFETY_INTERLOCKS.md) | Formal 8-state FSM (`stateDiagram-v2`), Bidirectional Dead-Head Guard, Dry-Run/Probe lockouts, monotonic cache-safe watchdog |
| [`docs/HARDWARE_AND_WIRING.md`](docs/HARDWARE_AND_WIRING.md) | Conflict-free GPIO pinout, 3.3V pulsed BC547 circuit + ESP32 C++ snippet, 12V/5V Star Grounding, BOM, bench commissioning |
| [`docs/QA_AND_TESTING.md`](docs/QA_AND_TESTING.md) | Exact 17 JUnit test matrix, 5 Firestore emulator tests, 10-scenario QA simulator matrix, live hardware smoke checklist |
| [`docs/assets/README.md`](docs/assets/README.md) | Drop-in visual asset filenames, capture specs, and lighting tips for screenshots & rig photos |
| [`SECURITY.md`](SECURITY.md) | Cloud Auth/Firestore threat model, LAN `ws://` scoping, vulnerability reporting & 12V/3.3V electrical safety disclosures |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | Branching, Kotlin/Compose standards, test commands & mandatory safety-first PR review rules |
| [`CHANGELOG.md`](CHANGELOG.md) | Complete version history from v12.0 Robotics to v13.0 Cloud IoT & Smart UX |

---

## Academic Attribution & License

- **Author:** K. G. L. Sandanimne ([@NimnaOfficial](https://github.com/NimnaOfficial))
- **Contributors:** DD Kandeepn, JHN Fernando, Arshad MLM
- **Programme & Institution:** Higher National Diploma in Software Engineering (**HNDSE26.1F**), **National Institute of Business Management (NIBM)**
- **License:** Distributed under the **Apache License, Version 2.0**. See [`LICENSE`](LICENSE) for the full text.

```text
Copyright 2026 K. G. L. Sandanimne (NimnaOfficial)

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0
```
