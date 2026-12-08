---
name: Feature Request
about: Propose a new capability, UX enhancement, or hardware/cloud improvement for AquaIntel IoT
title: "[FEAT] "
labels: ["enhancement"]
assignees: []
---

## Problem Statement & Motivation

Describe the user or engineering problem this feature solves (e.g., non-technical usability, cloud observability, hardware diagnostics).

## Proposed Solution

Explain how the feature should behave across **Simple Mode**, **Pro Mode**, and/or **ESP32 Core 0 / Core 1**.

## Affected Layers

- [ ] Android UI / Jetpack Compose (Pure-Black Borderless OLED theme)
- [ ] ViewModel / `SmartTankAdvisor` / `ScadaSafetyEngine`
- [ ] Firebase Cloud Firestore (`firestore.rules` / `firebase-blueprint.json`)
- [ ] Local WebSocket LAN Protocol
- [ ] ESP32 Firmware / Hardware Pinout
- [ ] Documentation / QA Scenarios

## Safety & Security Impact Assessment

- Does this change touch pump/valve actuation, Dead-Head Guard, or Offline Watchdog?
  - [ ] No
  - [ ] Yes — explain how Core 1 edge sovereignty and all v13.0 interlocks remain preserved:

## Alternatives Considered

Describe any alternative approaches you considered and why this option is preferred.
