# Protocol & Firebase Cloud Firestore Specification — AquaIntel IoT v13.0

This document defines the unified telemetry, command, calibration, and push-notification contract shared across **Firebase Cloud Firestore** (`FIREBASE_CLOUD`), **Local LAN WebSocket** (`LOCAL_WEBSOCKET` / auto-failover), **ESP32 Dual-Core Firmware** (`firmware/AquaIntel_IoT_v13/AquaIntel_IoT_v13.ino`), and **Firebase Cloud Functions v2** (`functions/index.js`).

---

## 1. Firestore Document Topology (`firestore.rules` & `firebase-blueprint.json`)

All cloud traffic targets the app's dedicated named Firestore database (`R.string.firestore_database_id` in `firebase_applet_config.xml`) protected by a **default-deny catch-all rule** and strict zero-trust Multi-UID allowlisting.

| Firestore Path | Writer(s) | Reader(s) | Semantics & Rules |
| :--- | :--- | :--- | :--- |
| `devices/{deviceId}` | Owner (`ownerUid`) | `ownerUid` or `uid in authorizedUids` | Device registry & bounded Multi-UID allowlist (`1..10` UIDs). `ownerUid` is immutable after creation. |
| `devices/{deviceId}/live/telemetry` | Authorized UIDs (ESP32 Core 0 or Owner Loopback) | Authorized UIDs | Single overwrite document with **13 strict top-level keys** (including nested `relays`, `faults`, `system`). `list` and `delete` denied. |
| `devices/{deviceId}/live/command` | Owner writes `PENDING`; ESP32 transitions `PENDING -> EXECUTED \| REJECTED` | Authorized UIDs | Single command slot with UUID `cmdId`, full relay/mode target, `emergencyStop`, `resetFault`, and embedded `calibration`. ESP32 Action 2 may mutate **only** `status` and `updatedAt`. |
| `devices/{deviceId}/live/calibration` | Authorized UIDs | Authorized UIDs | Authoritative Tank & Ultrasonic calibration (`tankHeightCm`, `blindSpotCm`, `tankCapacityLiters`, `autoFillStartPct`, `autoFillStopPct`). |
| `devices/{deviceId}/events/{eventId}` | Authorized UIDs (`issuedBy == request.auth.uid`) | Authorized UIDs (`array-contains` query) | **Immutable append-only audit log** (`update` and `delete` forbidden) for critical safety incidents. |
| `users/{uid}/fcmTokens/{tokenId}` | Owner (`request.auth.uid == uid`) | Owner only | Per-installation Android FCM push token registration for background/killed-app critical alerts. |

---

## 2. Unified Nested Telemetry Contract (13 Top-Level Keys)

Both ESP32 Core 0 Firestore REST `:commit` writes and Local LAN WebSocket broadcasts (`ws://<localIp>/ws`) emit the exact same nested structure (validated by `isValidLiveTelemetry()` in `firestore.rules` and parsed by `AquaFirebaseClient` + `TelemetryJsonParser`):

| Field | Type | Validation / Bounds | Notes |
| :--- | :---: | :--- | :--- |
| `levelPercent` | `Number` | `0.0 .. 100.0` | Continuous AJ-SR04T level (`0%` at `68 cm` → `100%` at `22 cm`) |
| `distanceCm` | `Number` | `0.0 .. 1000.0` | Raw sensor-to-water distance (`0.0` indicates echo timeout) |
| `waterDepthCm` | `Number` | `0.0 .. 1000.0` | Calculated `clamp(tankHeightCm - distanceCm, 0, tankHeightCm)` |
| `volumeLiters` | `Number` | `0.0 .. 100000.0` | `(levelPercent / 100) * tankCapacityLiters` |
| `flowRateLpm` | `Number` | `0.0 .. 500.0` | YF-S201 instantaneous flow rate (`L/min`) |
| `sessionLiters` | `Number` | `0.0 .. 100000.0` | Current fill/drain cycle volume (`L`) |
| `dailyTotalLiters` | `Number` | `0.0 .. 1000000.0` | Cumulative 24h volume (`L`, auto-resets every 86,400 s) |
| `mode` | `String` | `AUTO \| MANUAL \| SAFE_LOCK` | Active SCADA operating mode |
| `fsmState` | `String` | `IDLE \| FILLING \| DRAINING \| FULL \| FAULT \| OFFLINE` | Core 1 controller FSM state |
| `relays` | `Map` | `{ inValve, outValve, pump, aux }` (4 booleans) | Exact Active-LOW physical relay outputs (`IN1`–`IN4`) |
| `faults` | `Map` | `{ active: bool, code: enum, message: string <= 200 }` | `NONE`, `DRY_RUN_FAULT`, `ULTRASONIC_BLIND_SPOT`, `ULTRASONIC_TIMEOUT`, `OVERFLOW_RISK` |
| `system` | `Map` | `{ rssiDbm, uptimeSec, core0LoadPct, core1LoadPct, localIp, oledOnline, timestamp }` | Dual-core diagnostics, RSSI, local IP for auto-failover, and OLED health |
| `updatedAt` | `Timestamp` | `<= request.time + 5s` (Cloud via `REQUEST_TIME`) | Injected server-side via Firestore `:commit` transform; omitted on Local LAN WS |

---

## 3. Unified Command & Instant ACK Lifecycle (Cloud + Local LAN)

### Outbound Command Payload (Android → ESP32)

The same schema is written to `devices/{deviceId}/live/command` (Cloud) or sent as a text frame to `ws://<localIp>/ws` (Local LAN):

```json
{
  "cmdId": "550e8400-e29b-41d4-a716-446655440000",
  "mode": "MANUAL",
  "relays": {
    "inValve": true,
    "outValve": false,
    "pump": true,
    "aux": false
  },
  "emergencyStop": false,
  "resetFault": false,
  "calibration": {
    "tankHeightCm": 68.0,
    "blindSpotCm": 22.0,
    "tankCapacityLiters": 500.0,
    "autoFillStartPct": 30.0,
    "autoFillStopPct": 95.0
  }
}
```

### Hardware-ACK & Rejection Reconciliation (3500 ms Lock)

```mermaid
sequenceDiagram
    participant App as Android App (Owner UID)
    participant Link as Cloud Firestore OR Local LAN /ws
    participant ESP as ESP32 Core 0 / Core 1 (ESP32 UID)

    App->>Link: Dispatch command (cmdId = uuid, status = PENDING)
    Note over App: Control button locked with SYNCING spinner (3500 ms timeout)
    Link-->>ESP: Command delivered (1.2s Cloud poll OR instant /ws event)
    ESP->>ESP: Core 1 validates interlocks (Dead-Head, >=98% Overflow, Fault Lockout, Cal bounds)
    alt Interlock / Validation Rejected
        ESP->>Link: Cloud PATCH { status: "REJECTED", updatedAt: REQUEST_TIME } OR WS { type: "command_ack", cmdId, status: "REJECTED" }
        Link-->>App: Immediate REJECTED status
        Note over App: Clears spinner immediately, rolls back UI & logs warning
    else Safety Checks Passed
        ESP->>ESP: Core 1 actuates Active-LOW relays & updates OLED
        ESP->>Link: Cloud PATCH { status: "EXECUTED", updatedAt: REQUEST_TIME } OR WS { type: "command_ack", cmdId, status: "EXECUTED" }
        ESP->>Link: Immediate Telemetry push with updated relays/mode
        Link-->>App: Immediate EXECUTED confirmation + live telemetry
        Note over App: Reconciles UI state & unlocks button
    end
```

### Local LAN WebSocket Frames (`ws://<localIp>/ws`)

- **Telemetry Broadcast (ESP32 → Android @ 1 Hz + immediate on command):** Contains the 12 core telemetry fields (`levelPercent`, `distanceCm`, `waterDepthCm`, `volumeLiters`, `flowRateLpm`, `sessionLiters`, `dailyTotalLiters`, `mode`, `fsmState`, `relays`, `faults`, `system`).
- **Immediate Command ACK (ESP32 → Android):**
  ```json
  {
    "type": "command_ack",
    "cmdId": "550e8400-e29b-41d4-a716-446655440000",
    "status": "EXECUTED"
  }
  ```
  `TelemetryJsonParser.parseCommandAck()` intercepts `type == "command_ack"` before telemetry parsing and reconciles `_pendingControl` in `< 50 ms`.

---

## 4. Sanitized ESP32 Firestore REST `:commit` Reference

> **Security Note:** Store Wi-Fi and ESP32 Firebase device credentials in the gitignored `firmware/AquaIntel_IoT_v13/secrets.h` file (copied from `secrets.h.example`). Never commit live passwords or private tokens.

ESP32 Core 0 uses Firestore's `:commit` batch endpoint with a `fieldTransforms` server timestamp (`setToServerValue: "REQUEST_TIME"`) so `updatedAt` always passes `firestore.rules` even without SNTP clock sync:

```http
POST https://firestore.googleapis.com/v1/projects/<YOUR_FIREBASE_PROJECT_ID>/databases/<YOUR_FIRESTORE_DB_ID>/documents:commit HTTP/1.1
Host: firestore.googleapis.com
Authorization: Bearer <ESP32_FIREBASE_ID_TOKEN>
Content-Type: application/json

{
  "writes": [
    {
      "update": {
        "name": "projects/<YOUR_FIREBASE_PROJECT_ID>/databases/<YOUR_FIRESTORE_DB_ID>/documents/devices/aquaintel_01/live/telemetry",
        "fields": {
          "levelPercent":     { "doubleValue": 64.5 },
          "distanceCm":       { "doubleValue": 38.3 },
          "waterDepthCm":     { "doubleValue": 29.7 },
          "volumeLiters":     { "doubleValue": 322.5 },
          "flowRateLpm":      { "doubleValue": 4.8 },
          "sessionLiters":    { "doubleValue": 18.4 },
          "dailyTotalLiters": { "doubleValue": 142.0 },
          "mode":             { "stringValue": "AUTO" },
          "fsmState":         { "stringValue": "FILLING" },
          "relays": {
            "mapValue": {
              "fields": {
                "inValve":  { "booleanValue": true },
                "outValve": { "booleanValue": false },
                "pump":     { "booleanValue": true },
                "aux":      { "booleanValue": false }
              }
            }
          },
          "faults": {
            "mapValue": {
              "fields": {
                "active":  { "booleanValue": false },
                "code":    { "stringValue": "NONE" },
                "message": { "stringValue": "" }
              }
            }
          },
          "system": {
            "mapValue": {
              "fields": {
                "rssiDbm":      { "integerValue": "-58" },
                "uptimeSec":    { "integerValue": "18420" },
                "core0LoadPct": { "integerValue": "22" },
                "core1LoadPct": { "integerValue": "14" },
                "localIp":      { "stringValue": "192.168.1.105" },
                "oledOnline":   { "booleanValue": true },
                "timestamp":    { "integerValue": "18420000" }
              }
            }
          }
        }
      },
      "updateTransforms": [
        { "fieldPath": "updatedAt", "setToServerValue": "REQUEST_TIME" }
      ]
    }
  ]
}
```

---

## 5. Multi-UID Pairing & Background FCM Push Architecture

1. **Google Sign-In (Android):** Operators authenticate strictly via Google Sign-In (`CredentialManager`). Anonymous authentication is prohibited. Signing in automatically claims `devices/aquaintel_01` (if new) and registers the device's FCM token at `users/{uid}/fcmTokens/{installId}`.
2. **Dedicated ESP32 Firebase Account:** Create an Email/Password account in Firebase Console → **Authentication → Users**, put its credentials in `firmware/AquaIntel_IoT_v13/secrets.h`, and paste its Auth UID into **Settings → Firebase Cloud → ESP32 Auth UID**.
3. **Background Push Notifications (`functions/index.js`):** Cloud Functions v2 listens on `devices/{deviceId}/live/telemetry` in the named database and dispatches high-priority FCM data payloads (`CRITICAL` faults, `FULL`, `FILLING`, and `<= 15%` low-reserve alerts) to all authorized users' Android tokens—even when the Android app is swiped away.

---

## 6. Firebase Spark Free-Tier Quota Math

Single-document overwrite on `live/telemetry` keeps daily usage comfortably inside the Firebase Spark free tier (**20,000 writes/day**, **50,000 reads/day**):

| Operational Profile | Cadence | Daily Writes | Daily Reads (1 App) | Free-Tier Utilization |
| :--- | :--- | :---: | :---: | :--- |
| **Steady Monitoring (5s Keepalive + Event Delta)** | 1 write / 5s | `17,280 / day` | `17,280 / day` | `86.4% writes · 34.6% reads` |
| **Adaptive Idle (10–15s Keepalive)** | 1 write / 15s | `5,760 / day` | `5,760 / day` | `28.8% writes · 11.5% reads` |
| **Critical Audit Events (`events/*`)** | Incident-only | `< 50 / day` | `< 50 / day` | `< 0.3%` |

Historical telemetry charts are stored locally in Android **Room** (`telemetry_snapshots` + `notification_history`) rather than creating per-sample Firestore documents.
