# AquaIntel IoT v13.0 — OLED Precision Telemetry UI/UX & Zero-Jank Performance Plan

This plan upgrades your **AquaIntel IoT v13.0** Android SCADA app into a cohesive **OLED Precision Telemetry** design system with modular Compose architecture, flow-responsive spring motion, interactive chart scrubbing, and zero-jank 60/120 FPS rendering—while preserving 100% of your v13.0 hardware safety interlocks, WebSocket client, monotonic watchdog, and all 11 JUnit tests.

## User Review & Critical Decisions

> [!IMPORTANT]
> Your Phase 1 preferences are locked into the design below. Selecting **Proceed** will bundle the local typography assets, refactor the design system and modular SCADA components, apply all Compose performance optimizations, and verify clean compilation.

- **Confirmed Decision — Emergency `STOP ALL` Ergonomics**: Pin the crimson **`STOP ALL`** emergency kill switch in a **sticky bottom safety dock directly above the navigation bar** so it remains instantaneously reachable in the thumb zone regardless of scroll position.
- **Confirmed Decision — Industrial Typography**: Bundle **Space Grotesk** (display & SCADA UI hierarchy) paired with **JetBrains Mono** (live numeric telemetry, timers, and the SSD1306 OLED HUD mirror) locally into Android font resources with tabular numerals (`tnum`) enforced on every live counter.
- **Confirmed Decision — Settings & QA Test Deck Presentation**: Upgrade Settings into a Material 3 **`ModalBottomSheet`** organized into clean segmented groups (Connection + latency pill, 4- vs 5-probe Hardware Profile, and compact 2-column v13.0 QA Test Deck + stepped level selector).

---

## 1. Overview & Core Concept

- **What It Does**: Transforms the SCADA control surface from a single monolithic dashboard into a razor-sharp, true-black OLED instrument cluster with tactile press physics, aligned visual probe geometry, interactive historical chart scrubbing, and strict recomposition isolation.
- **Target Audience / Persona**: Embedded IoT engineers and system operators operating the Dual-Core ESP32 + 3.3V pulsed BC547 water tank controller in bright glare or dark bench environments.
- **Key Value**: Cuts visual scan time below 2 seconds (Hick's Law), guarantees single-thumb emergency shutoff reach (Fitts's Law), eliminates numeric jitter and GPU/GC frame drops during 1 Hz telemetry bursts, and makes every safety state unambiguous through Color + Icon + Text dual-coding.

---

## 2. User Experience & Visual Design

- **Key User Flows**:
  1. **2-Second Glancable Monitoring (Hero Tank + Aligned Probe Rail)**:
     - The stepped tank vessel displays spring-animated water snapping to BC547 checkpoints (`0 / 20 / 40 / 75 / 100%`, plus `10%` when 5-probe mode is enabled), with subtle dual-sine wave motion **only while actively pumping/flowing** (`pump || flowLPM > 0.1f`) and calm still liquid when idle.
     - Horizontal dashed guide lines visually align the tank's checkpoints directly with the adjacent probe status rail (`P4` down to `P1`/`P0`, showing `WET`, `DRY`, pulsing `FAULT`, or muted `N/A` for unreported `P0`).
     - During the 3-second full stability check (`fullStabilitySec in 1..2`), a crisp progress ring overlays the tank indicator.
     - An `AnimatedContent` 8-state FSM badge and mutually exclusive 3-LED + Buzzer mirror sit cleanly at the top of the card.
  2. **Thumb-Zone Emergency Shutoff & Master Mode Switching**:
     - The sticky bottom safety dock holds the unmistakable crimson **`STOP ALL`** button with `tactilePressScale` and `LongPress` haptic confirmation.
     - Directly above the actuator grid sits the compact **`AUTO` / `OVERRIDE ON` / `RESET`** bar with inline progress spinners scoped strictly to the pending command.
  3. **Tactile Manual Actuator Matrix**:
     - A 2×2 grid (`IN VALVE`, `PUMP`, `OUT VALVE`, `ALARM`) uses smooth `animateColorAsState` glow transitions when energized, clear lock-state overlays while in `AUTO`, and inline amber Bidirectional Dead-Head Guard badges on both `PUMP ON` (when `IN` is closed) and `IN CLOSE` (when `PUMP` is running).
  4. **Progressive Disclosure & Interactive Analytics**:
     - Secondary diagnostics (pulse math, stepped threshold bar, and crisp monospace 0.96" SSD1306 OLED HUD mirror) sit cleanly below primary controls in collapsible/compact telemetry cards.
     - On **Logs & Trends**, touch/drag scrubbing across the fixed `0–100%` stepped chart reveals a live tooltip with exact timestamp, stepped `%`, flow `L/m`, and FSM state, paired with `ALL / FAULTS / COMMANDS / FSM` filter chips on a keyed `LazyColumn`.
  5. **Segmented `ModalBottomSheet` Settings & QA Deck**:
     - Slides smoothly from the bottom with 3 clean groups: **Connection** (`ws://ip:port` + live latency pill), **Hardware Profile** (4-Probe vs 5-Probe `P0` toggle), and **v13.0 QA Test Deck** (segmented stepped level selector + compact 2-column scenario chips covering all 8 FSM states).

- **Visual Identity & Theme (OLED Precision Telemetry)**:
  - *Aesthetic Direction*: Utilitarian industrial OLED instrumentation — high-contrast dark surfaces, razor-thin hairlines, zero generic gradients or cluttered borders.
  - *Color Palette & Tonal Elevation*:
    - True OLED Canvas: `#000000`
    - Level 1 Card Surface: `#0E1116` with `1.dp` hairline border (`#FFFFFF` at 8% alpha)
    - Level 2 Control Tile: `#161B22` (active) / `#10141A` (locked/disabled)
    - Strict Industrial Semantics (WCAG AA/AAA): Safe/Full/Green LED `#30D158`, Active Flow/Blue LED `#0A84FF` & Cyan `#32ADE6`, Caution/Throttling/Override/Dead-Head `#FFD60A`, Critical/Dry-Run/Probe Fault/`STOP ALL`/Red LED `#FF453A`.
  - *Typography & Spatial Grid*:
    - **Space Grotesk** (`displaySmall` tank `%`, `titleLarge` flow `L/m`, uppercase tracked `labelMedium` section headers) paired with **JetBrains Mono** (`tnum` tabular numerals on all live numbers and OLED HUD).
    - Strict `8.dp` grid: `16.dp` card padding, `12.dp` section rhythm, `20.dp` hero card radius, `14.dp` control tile radius, `999.dp` pill badges, and `48.dp+` touch targets everywhere with `enableEdgeToEdge()` safe-area insets.

---

## 3. Key Product Decisions & Trade-Offs

- **Single `@Immutable` Combined UI State (`DashboardUiState`)**:
  - *Chosen Approach*: Combine telemetry, watchdog, connection, pending command, and preferences in the ViewModel via `combine(...)` + `distinctUntilChanged()` + `stateIn(WhileSubscribed(5_000))` into a single `@Immutable` state object, paired with remembered method references (`remember(viewModel) { viewModel::dispatchCommand }`).
  - *Why*: Lets Compose Strong Skipping skip untouched sub-trees cleanly and stops background collection automatically via `collectAsStateWithLifecycle()`.
- **Draw-Phase / `graphicsLayer` Animations + Cached `Path` Objects**:
  - *Chosen Approach*: Read spring liquid fill, flow-gated wave phases, pulse alphas, and `tactilePressScale` strictly inside `Canvas` draw scopes or `Modifier.graphicsLayer { ... }`, and pre-allocate reusable `Path()` instances via `remember { Path() }` (`path.reset()` per frame).
  - *Why*: Zero layout recompositions per animation frame and zero per-frame `Path` GC allocations on 60/120 Hz OLED screens.
- **Off-Main-Thread JSON Parsing (`Dispatchers.Default`)**:
  - *Chosen Approach*: Parse incoming WebSocket JSON payloads on `Dispatchers.Default` before emitting updated immutable `TelemetryData`.
  - *Why*: Prevents rapid telemetry bursts or larger payloads from ever blocking the Main UI thread or dropping animation frames.
- **JVM Unit Test Hygiene (`isReturnDefaultValues = true`)**:
  - *Chosen Approach*: Enable `unitTests.isReturnDefaultValues = true` in Gradle test options so pure JVM unit tests run cleanly on any JDK without `android.util.Log` stubbing errors while keeping all 11 safety tests untouched and passing.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### Modular SCADA UI & Zero-Jank Rendering Pipeline
```
┌─────────────────────────────────────────────────────────────────────────────┐
│              AquaWebSocketClient (OkHttp, 15s Ping, 30s Loop)               │
└───────────────────────────────────────┬─────────────────────────────────────┘
                                        │ Raw JSON Strings
                                        ▼
┌─────────────────────────────────────────────────────────────────────────────┐
│                    AquaIntelViewModel (SCADA Engine)                        │
│  • Dispatchers.Default JSON Parsing  • Monotonic elapsedRealtime() Watchdog │
│  • ScadaSafetyEngine (Bidirectional Dead-Head, Latched STOP ALL, 2-Step RST)│
│  • combine() + distinctUntilChanged() -> StateFlow<@Immutable DashboardUiState>
└──────────────────┬─────────────────────────────────────────┬────────────────┘
                   │ collectAsStateWithLifecycle()           │ Local Room Flow
                   ▼                                         ▼
┌──────────────────────────────────────────┐  ┌───────────────────────────────┐
│        Modular Dashboard Screen          │  │    Analytics & Logs Screen    │
│  ┌────────────────────────────────────┐  │  │  • Fixed 0–100% Scrubbing     │
│  │ SafetyBannerStack (AnimatedVis.)   │  │  │    Chart (Cached Path + Touch │
│  ├────────────────────────────────────┤  │  │    Tooltip)                   │
│  │ HeroTankTelemetryCard              │  │  │  • Filter Chips (ALL/FAULTS/  │
│  │  • Spring Tank (Flow-Gated Waves)  │  │  │    COMMANDS/FSM) + Keyed      │
│  │  • 3s Stability Ring + Aligned     │  │  │    LazyColumn                 │
│  │    ProbeStatusRail + 3-LED Mirror  │  │  └───────────────────────────────┘
│  ├────────────────────────────────────┤  │
│  │ MasterScadaBar (AUTO/OVERRIDE/RST) │  │  ┌───────────────────────────────┐
│  ├────────────────────────────────────┤  │  │   Settings ModalBottomSheet   │
│  │ ManualActuatorGrid (2x2 + Glow +   │  │  │  • Connection + Latency Pill  │
│  │  Bidirectional Dead-Head Badges)   │  │  │  • 4-Ch vs 5-Ch Probe Toggle  │
│  ├────────────────────────────────────┤  │  │  • Compact 2-Col QA Test Deck │
│  │ FlowAndOledHudCard (YF-S201 +      │  │  │    + Stepped Level Selector   │
│  │  Stepped Bar + SSD1306 HUD Mirror) │  │  └───────────────────────────────┘
│  └────────────────────────────────────┘  │
│  ═══════════ STICKY THUMB DOCK ════════  │
│  [   STOP ALL · EMERGENCY KILL SWITCH ]  │  (Always reachable above NavBar)
└──────────────────────────────────────────┘
```

### Guardrails Preserved 100%
- All v13.0 safety invariants (`ScadaSafetyEngine`, Bidirectional Dead-Head Guard, latched `STOP ALL` -> `STATE_MANUAL_OVERRIDE`, two-step `PROBE_WIRING_FAULT` recovery, mutually exclusive `ledStatus(useFiveProbes)`, `bootSessionId`, `P0` `"N/A"` handling, monotonic 6-second Watchdog, self-healing WebSocket, Room auto-pruning, and all 11 tests in `AquaIntelSafetyTest`) remain 100% intact with zero regression.
