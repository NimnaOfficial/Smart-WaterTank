## Pull Request Summary

Explain **what** changed and **why**. Link related issues (`Fixes #...`).

---

## Type of Change

- [ ] Bug fix (non-breaking)
- [ ] New feature (non-breaking)
- [ ] Safety interlock or Firestore rules hardening
- [ ] Pure-Black Borderless OLED UI/UX improvement
- [ ] Documentation / QA update

---

## Mandatory v13.0 Safety Interlock Verification Checklist

> Every PR touching `Telemetry.kt`, `SmartTankAdvisor.kt`, `AquaIntelViewModel.kt`, `AquaFirebaseClient.kt`, `AquaWebSocketClient.kt`, or `firestore.rules` **must** verify all items below.

- [ ] **Bidirectional Dead-Head Pump Guard Intact:** `PUMP ON` remains blocked when `inValve == false`, and `IN CLOSE` remains blocked when `pump == true`.
- [ ] **Latched `STOP ALL` Priority Preserved:** `STOP ALL` bypasses pending command locks, cancels any active `Safe Top-Up` macro, turns all actuators OFF, and latches into `STATE_MANUAL_OVERRIDE`.
- [ ] **Dry-Run & Probe Fault Lockouts Enforced:** `STATE_DRY_RUN_FAULT` (60s `< 0.1 L/min`) and `PROBE_WIRING_FAULT` (impossible wet-above-dry vector) lock actuators until explicit `RESET` / physical fix.
- [ ] **Monotonic Cache-Safe Offline Watchdog Preserved:** Uses `SystemClock.elapsedRealtime()` (`12s` Cloud / `6s` LAN), strictly ignores `isFromCache == true` snapshots, and disables all controls while offline.
- [ ] **Anti-Replay & Command Reconciliation Intact:** Commands carry unique `requestId` + `targetSessionId`; stale ACKs are ignored.
- [ ] **Mutually Exclusive Hardware LED Priority Preserved:** **Red > Green > Blue** with zero dual-illumination states.
- [ ] **Zero-Trust Security & Secret Hygiene Verified:** No hardcoded keys/passwords/tokens; no anonymous Firebase Auth; `firestore.rules` and `firebase-blueprint.json` remain in sync.

---

## Automated Verification Evidence

- [ ] `./gradlew testDebugUnitTest` passed (all 17 tests in `AquaIntelSafetyTest` + smoke tests)
- [ ] `./gradlew assembleDebug` built cleanly with zero errors
- [ ] `firebase emulators:exec --only firestore "node --test firestore.test.js"` passed (5/5 rules tests — if Firebase files changed)
- [ ] Manual verification completed in the 10-Scenario v13.0 Simulator (list scenarios tested below)

### Screenshots / Notes (if UI changed)

Attach updated borderless OLED screenshots or simulator test notes here.
