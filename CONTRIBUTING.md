# Contributing to AquaIntel IoT v13.0

Thank you for your interest in improving **AquaIntel IoT**! Because this repository controls physical **12V solenoid valves, water pumps, and safety interlocks**, every code and documentation contribution must prioritize **deterministic safety, zero-trust security, and non-breaking build integrity**.

---

## 1. Branching & Workflow

1. Fork [NimnaOfficial/AquaIntel-IoT](https://github.com/NimnaOfficial/AquaIntel-IoT) and clone your fork locally.
2. Create a descriptive feature or fix branch off `main`:
   - `feat/<short-description>` (e.g., `feat/configurable-tank-capacity`)
   - `fix/<short-description>` (e.g., `fix/watchdog-reconnect-banner`)
   - `docs/<short-description>` (e.g., `docs/bench-wiring-diagram`)
   - `safety/<short-description>` (e.g., `safety/dead-head-edge-case`)
3. Keep pull requests focused on one logical change and complete the mandatory checklist in `.github/PULL_REQUEST_TEMPLATE.md`.

---

## 2. Engineering & Code Style Standards

### Kotlin & Jetpack Compose

- **Target Toolchain:** Kotlin `2.2.10`, Jetpack Compose Material 3, Android Compile/Target SDK `36`, `minSdk 24`, Java `11`.
- **State Immutability:** Annotate UI state models (such as `DashboardUiState`, `TelemetryData`, `SmartAdvisorState`) with `@Immutable` so Compose can skip redundant recompositions.
- **Unidirectional Data Flow:** Keep business logic, safety checks, and command reconciliation inside `ScadaSafetyEngine`, `SmartTankAdvisor`, and `AquaIntelViewModel`—never embed relay interlock logic inside UI composables.
- **Pure-Black Borderless OLED Design Language:** Use `MaterialTheme.colorScheme` tokens from `ui/theme/Color.kt` and `Theme.kt`. Do not hardcode ad-hoc hex colors in composables or reintroduce heavy card borders/outlines that break the borderless pure-black aesthetic.
- **Accessibility & Testability:** Maintain `>= 48.dp` touch targets, meaningful `contentDescription` labels for interactive icons/images, and `Modifier.testTag("snake_case_name")` on primary interactive elements.
- **Zero-Allocation Hot Paths:** Avoid blocking I/O on the main thread; dispatch JSON parsing and Room writes to `Dispatchers.Default` / `Dispatchers.IO`.

### Firebase & Secret Hygiene

- **Never commit real credentials:** Do not commit `.env`, `local.properties`, private keystores (`*.jks`, `*.keystore`), service-account JSON keys, or real Wi-Fi/ESP32 passwords.
- **Zero-Trust Rules:** Any change to Firestore document fields in `AquaFirebaseClient.kt` **must** be mirrored in `firestore.rules`, `firebase-blueprint.json`, and verified with `firestore.test.js`.
- **No Anonymous Auth:** Anonymous Firebase sign-in is strictly prohibited; Cloud mode must always authenticate via Jetpack Credential Manager Google Sign-In.

---

## 3. Mandatory Safety-First Rules (Hard Requirements)

Pull requests will **not** be merged if they weaken or bypass any v13.0 safety invariant:

1. **Bidirectional Dead-Head Guard:** `PUMP ON` must remain blocked while `IN` valve is closed, and `IN CLOSE` must remain blocked while `PUMP` is active.
2. **Latched Emergency Stop:** `STOP ALL` must always bypass pending anti-spam locks, cancel any active guided macro (`Safe Top-Up`), turn all actuators OFF, and latch into `STATE_MANUAL_OVERRIDE`.
3. **Probe Wiring Fault Lockout:** Impossible wet-above-dry probe readings must hard-lock all actuators and remain non-bypassable until physical wiring is corrected and `RESET` is confirmed.
4. **Monotonic Cache-Safe Watchdog:** Offline staleness must use `SystemClock.elapsedRealtime()` (never wall-clock `System.currentTimeMillis()`) and must **never** clear offline status from a cached Firestore snapshot (`isFromCache == true`).
5. **Mutually Exclusive LEDs:** Hardware LED derivation must strictly preserve **Red > Green > Blue**.
6. **Hardware Core 1 Sovereignty:** Mobile clients are supervisory SCADA interfaces only—never assume the mobile app replaces ESP32 Core 1 hardware cutoffs.

---

## 4. Required Local Verification Before Opening a PR

Run all applicable test suites and confirm zero failures:

```bash
# 1. Android JVM & Robolectric unit tests (17 safety/advisor tests + smoke tests)
./gradlew testDebugUnitTest

# 2. Full debug APK build verification
./gradlew assembleDebug

# 3. Firestore Security Rules verification (required if touching firestore.rules or AquaFirebaseClient)
firebase emulators:exec --only firestore "node --test firestore.test.js"
```

When changing UI flows or safety states, also walk through the affected scenarios in the built-in **10-Scenario v13.0 Simulator** (see [`docs/QA_AND_TESTING.md`](docs/QA_AND_TESTING.md)) and document your results in the PR description.

---

## 5. Reporting Issues

- For bugs, use the [Bug Report template](.github/ISSUE_TEMPLATE/bug_report.md) and include transport mode, active FSM state, and sanitized logs.
- For new ideas, use the [Feature Request template](.github/ISSUE_TEMPLATE/feature_request.md).
- For security vulnerabilities or unsafe hardware behavior, follow [`SECURITY.md`](SECURITY.md) instead of opening a public issue.

---

## 6. Project Contributors

AquaIntel IoT v13.0 was developed as part of the **HNDSE26.1F (NIBM)** engineering project by:

- **K. G. L. Sandanimne** (Lead Author)
- **DD Kandeepn** (Contributor)
- **JHN Fernando** (Contributor)
- **Arshad MLM** (Contributor)
