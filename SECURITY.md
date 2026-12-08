# Security & Hardware Safety Policy

**AquaIntel IoT v13.0** is a cyber-physical water management platform bridging **Google Cloud Firestore**, **local LAN WebSockets**, and **12V electromechanical actuators** (water pump and solenoid valves). Security in this repository therefore spans **both cloud/network cybersecurity and electrical/hydraulic safety**.

---

## Supported Versions

| Version | Security & Safety Support Status |
| :--- | :--- |
| **13.0.x** | Actively supported (Cloud Multi-UID, Safety Interlocks, Borderless OLED UX) |
| **12.0.x** | End of life — legacy local-only ultrasonic prototype; upgrade to v13.0 |

---

## Reporting a Security or Safety Vulnerability

**Please do NOT disclose suspected security vulnerabilities or safety-bypass exploits in public GitHub issues.**

1. Report privately via **GitHub Security Advisories**:
   👉 [https://github.com/NimnaOfficial/AquaIntel-IoT/security/advisories/new](https://github.com/NimnaOfficial/AquaIntel-IoT/security/advisories/new)
2. Include:
   - Affected component (`firestore.rules`, Android app class, Local WebSocket transport, or ESP32 safety logic).
   - Reproduction steps or proof-of-concept payload.
   - Potential impact (e.g., unauthorized actuation, Dead-Head Guard bypass, credential exposure).
3. You can expect an initial acknowledgement within **72 hours** and coordinated disclosure once a verified fix is released.

---

## 1. Cloud Authentication & Zero-Trust Firestore Security Model

AquaIntel v13.0 enforces defense-in-depth across Firebase Authentication and `firestore.rules`:

- **No Anonymous Authentication:** Cloud access requires verified **Google Sign-In** via Android Jetpack **Credential Manager** (`GetSignInWithGoogleOption`). Unauthenticated reads and writes are denied globally via a default-deny catch-all rule (`match /{document=**} { allow read, write: if false; }`).
- **Multi-UID Device Isolation (`devices/{deviceId}`):**
  - Each controller document stores an **immutable `ownerUid`** (the operator who claimed the device) and a bounded **`authorizedUids` allowlist (1–10 UIDs)** containing the owner UID plus the dedicated ESP32 Email/Password Firebase Auth UID.
  - Only the `ownerUid` may modify `authorizedUids` or `deviceName`, and `ownerUid` can never be reassigned after creation.
- **Strict Payload Schema & Command Whitelisting:**
  - `devices/{deviceId}/live/telemetry` strictly validates all **20 expected fields**, types, stepped bounds (`levelPercent` `0..100`, `fullStabilitySec` `0..3`, `oledLines.size() == 2`), and valid 8-state FSM wire names. `list` and `delete` are forbidden.
  - `devices/{deviceId}/live/command` permits **only the 12 whitelisted SCADA commands** (`IN OPEN`, `IN CLOSE`, `OUT OPEN`, `OUT CLOSE`, `PUMP ON`, `PUMP OFF`, `ALARM ON`, `ALARM OFF`, `OVERRIDE ON`, `AUTO`, `RESET`, `STOP ALL`). Operators write `status == "PENDING"`; the ESP32 may only transition `PENDING -> EXECUTED | REJECTED` while mutating solely `status` and `updatedAt`.
  - `devices/{deviceId}/events/{eventId}` is an **append-only immutable audit log** (`allow update, delete: if false`) restricted to critical incidents (`STATE_DRY_RUN_FAULT`, `PROBE_WIRING_FAULT`, `STATE_CRITICAL_LOW`, `STOP ALL`, `RESET`).
- **Anti-Replay & Reboot Safety:** Every cloud command carries a unique UUID `requestId` and `targetSessionId` (bound to the ESP32's current `bootSessionId`). If the ESP32 reboots after a power failure, stale queued commands from a prior session are rejected rather than re-energizing the pump unexpectedly.
- **Automated Rules Verification:** All access boundaries are regression-tested in [`firestore.test.js`](firestore.test.js) against the Firebase Local Emulator Suite.

---

## 2. Local WebSocket LAN Cleartext Rationale (`ws://`)

`app/src/main/res/xml/network_security_config.xml` sets `cleartextTrafficPermitted="true"` **solely** to permit the optional **Local WebSocket LAN fallback** (`ws://<esp32-lan-ip>:8765`) when operating on isolated university lab or residential Wi-Fi networks where self-signed TLS certificates on an ESP32 are impractical.

**Operational Guidance for LAN Mode:**
- Use **Firebase Cloud (`FIREBASE_CLOUD`)** over TLS (`HTTPS`) whenever internet connectivity is available.
- Restrict Local WebSocket mode to trusted, WPA2/WPA3-protected private LANs—**never port-forward port `8765` to the public internet**.
- Do not grant unnecessary Android permissions; the manifest strictly requests only install-time normal permissions (`INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`).

---

## 3. Secret & Credential Hygiene

- Never hardcode Firebase Web API keys, OAuth client secrets, Wi-Fi SSIDs/passwords, or ESP32 Email/Password credentials in Kotlin source files, ESP32 sketches committed to Git, or Markdown documentation.
- Keep `.env`, `local.properties`, and release keystores (`*.jks`, `*.keystore`) excluded via [`.gitignore`](.gitignore). Use [`.env.example`](.env.example) strictly for sanitized placeholders.

---

## 4. Electrical, Galvanic & Hydraulic Safety Disclosures (12V / 3.3V Hardware)

> [!WARNING]
> **CRITICAL PHYSICAL SAFETY NOTICE:** Improper wiring of 12V inductive loads, relays, or submerged probes can damage hardware, overheat pump coils, cause flooding, or create shock hazards if powered from unsafe mains adapters.

When assembling or testing the AquaIntel ESP32 hardware rig (see [`docs/HARDWARE_AND_WIRING.md`](docs/HARDWARE_AND_WIRING.md)):

1. **Mains Isolation:** Power the 12V 3A rail exclusively from a **certified, double-insulated UL/CE/IEC 12V DC switching power supply**. Never connect mains AC (110V–240V) directly to the 4-channel 5V hobby relay board without proper industrial contactor isolation and enclosure ratings.
2. **Low-Voltage Probe Safety (3.3V Pulsed Only):** Submerged tank probes must **only** carry current-limited **3.3V DC** pulsed via `GPIO 18` into `BC547` transistor bases through series current-limiting resistors. Never route 12V DC or AC into water tank probes.
3. **Inductive Flyback Suppression:** Install **1N4007 flyback diodes** (cathode to `+12V`, anode to switched low side) across every solenoid valve and pump motor terminal to prevent high-voltage back-EMF transients from corrupting ESP32 memory or welding relay contacts.
4. **Relay Galvanic Separation & Star Grounding:** Remove the `JD-VCC / VCC` jumper on the 4-channel opto-isolated relay module so relay coils run strictly off the LM2596 5.0V rail, and converge all grounds at a single **Star Ground** point.
5. **Non-Life-Safety Disclaimer:** AquaIntel IoT v13.0 is an academic and residential/light-commercial automation engineering system. It is **not certified for life-safety, fire-suppression, potable medical water sterilization, or mission-critical industrial pressure vessels**. Always install an independent mechanical float shutoff and physical overflow drain pipe as a passive backup.
