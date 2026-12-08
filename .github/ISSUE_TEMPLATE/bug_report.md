---
name: Bug Report
about: Report a reproducible defect in the AquaIntel IoT v13.0 Android app, Firestore rules, or ESP32 integration
title: "[BUG] "
labels: ["bug"]
assignees: []
---

## Bug Summary

A clear and concise description of what went wrong.

## Environment & Transport Context

- **App Version:** `v13.0.0`
- **Transport Mode:** (select one)
  - [ ] Firebase Cloud Firestore (`FIREBASE_CLOUD`)
  - [ ] Local WebSocket LAN (`LOCAL_WEBSOCKET`)
  - [ ] Offline v13.0 FSM Simulator (`SIMULATOR`)
- **UI Mode:**
  - [ ] Simple Mode (default)
  - [ ] Pro SCADA Mode
- **Probe Array Mode:**
  - [ ] 4-Probe (`P1–P4`: 20% / 40% / 75% / 100%)
  - [ ] 5-Probe (`P0–P4`: 10% / 20% / 40% / 75% / 100%)
- **Active FSM State When Bug Occurred:** (e.g., `STATE_FILLING`, `STATE_DRY_RUN_FAULT`, `STATE_MANUAL_OVERRIDE`)
- **Android Device & OS Version:** (e.g., Pixel 8, Android 15)

## Steps to Reproduce

1. Switch transport to `...`
2. Trigger action / scenario `...`
3. Observe `...`

## Expected Behavior

Describe what should have happened (referencing `docs/SAFETY_INTERLOCKS.md` if safety-related).

## Actual Behavior

Describe what actually occurred.

## Sanitized Logs / Screenshots

> **SECURITY REMINDER:** Redact Firebase UIDs, API keys, Wi-Fi passwords, and public IP addresses before pasting logs.

```text
Paste Activity Log entries, Logcat stack trace, or ESP32 serial output here
```

## Safety Impact Check

- [ ] This bug does **not** weaken any physical actuator safety interlock.
- [ ] This bug affects a safety interlock or security boundary (if exploitable, report privately via [GitHub Security Advisories](https://github.com/NimnaOfficial/AquaIntel-IoT/security/advisories/new) instead).
