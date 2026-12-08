# Protocol & Firebase Cloud Firestore Specification — AquaIntel IoT v13.0

This document defines the unified telemetry/command JSON contract shared across **Firebase Cloud Firestore** (`FIREBASE_CLOUD`) and **Local WebSocket LAN** (`LOCAL_WEBSOCKET`), documents the zero-trust Multi-UID pairing workflow and Spark free-tier quota math, and provides **sanitized ESP32 JSON & Firestore REST reference snippets** for academic viva demonstrations.

---

## 1. Firestore Document Topology & Schema (`firestore.rules` & `firebase-blueprint.json`)

All cloud traffic targets a dedicated named Firestore database (configured via `R.string.firestore_database_id` and `firebase.json`) governed by a strict **default-deny catch-all rule**.

| Firestore Path | Writer(s) | Reader(s) | Retention / Semantics |
| :--- | :--- | :--- | :--- |
| `devices/{deviceId}` | Owner (`ownerUid`) | `ownerUid` or `uid in authorizedUids` | Device registry & bounded Multi-UID allowlist (`1..10` UIDs). `ownerUid` is immutable after creation. |
| `devices/{deviceId}/live/telemetry` | Authorized UIDs (ESP32 or Owner Loopback) | Authorized UIDs | Single flat overwrite document (20 strictly validated fields). `list` and `delete` denied. |
| `devices/{deviceId}/live/command` | Owner writes `PENDING`; ESP32 transitions `PENDING -> EXECUTED \| REJECTED` | Authorized UIDs | Single reboot-safe command slot. Only the 12 whitelisted SCADA commands are accepted. |
| `devices/{deviceId}/live/command_ack` | Authorized UIDs (ESP32 Core 0) | Authorized UIDs | Single command ACK slot correlated strictly by UUID `requestId`. |
| `devices/{deviceId}/events/{eventId}` | Authorized UIDs (`issuedBy == request.auth.uid`) | Authorized UIDs (via `array-contains` query) | **Immutable append-only audit log** (`update` and `delete` forbidden) for critical safety incidents. |

---

## 2. Unified Telemetry Contract (20 Validated Fields)

Both ESP32 Core 0 Firestore writes and Local WebSocket broadcasts use the exact same field names (parsed by `AquaFirebaseClient` and `AquaIntelViewModel.parseTelemetryPayload`):

| Field | Type | Validation / Bounds | Notes |
| :--- | :---: | :--- | :--- |
| `levelPercent` | `Int` | `0..100` | Stepped BC547 level (`0`, `10`, `20`, `40`, `75`, or `100`) |
| `probes` | `Map` | `{p0: bool\|null, p1..p4: bool}` | `p0` is `null` in 4-probe mode (renders `"N/A"` in UI) |
| `flowLPM` | `Number` | `>= 0.0` | YF-S201 instantaneous flow rate (L/min) |
| `totalLiters` | `Number` | `>= 0.0` | Cumulative liters pumped |
| `pulses` | `Int` | `>= 0` | Raw Hall-effect pulses (`450 pulses/L`) |
| `fsmState` | `String` | 8-state enum wire name | `STATE_BOOT`, `STATE_IDLE`, `STATE_FILLING`, `STATE_THROTTLING`, `STATE_FULL`, `STATE_CRITICAL_LOW`, `STATE_DRY_RUN_FAULT`, `STATE_MANUAL_OVERRIDE` |
| `inValve` | `Boolean` | `true` / `false` | Inlet solenoid relay (`GPIO 26`) |
| `outValve` | `Boolean` | `true` / `false` | Outlet solenoid relay (`GPIO 27`) |
| `pump` | `Boolean` | `true` / `false` | Water pump relay (`GPIO 4`) |
| `alarm` | `Boolean` | `true` / `false` | Buzzer / alarm relay (`GPIO 15`) |
| `probeFault` | `Boolean` | `true` / `false` | Firmware-authoritative probe fault flag (never overwritten client-side) |
| `dryRunFault` | `Boolean` | `true` / `false` | Latched 60s `< 0.1 L/min` dry-run lockout flag |
| `fullStabilitySec` | `Int` | `0..3` | Consecutive seconds `P4 (100%)` has remained wet |
| `dryRunSec` | `Int` | `>= 0` | Elapsed low-flow seconds while `pump == true` |
| `oledLines` | `Array<String>` | `size == 2` | Exact mirror of the 2-line SSD1306 hardware OLED display |
| `bootSessionId` | `String` | `<= 64 chars` | Rotated on every ESP32 reboot; prevents stale command replay |
| `deviceIp` | `String` | `<= 64 chars` | ESP32 local LAN IP (displayed in Pro diagnostics) |
| `heartbeatSeq` | `Int` | `>= 0` (monotonic) | Incremented on every ESP32 publish; proves live server freshness |
| `uptimeMs` | `Int` | `>= 0` | ESP32 `millis()` uptime |
| `updatedAt` | `Timestamp` | `request.time` (Cloud) / `timestamp` (WS) | Firestore `FieldValue.serverTimestamp()` on Cloud; epoch ms on WS |

---

## 3. Whitelisted SCADA Commands & Anti-Replay Handshake

Only **12 exact command strings** (`ScadaCommand`) are permitted by `firestore.rules` and `ScadaSafetyEngine`:

- **Master Controls (4):** `AUTO`, `OVERRIDE ON`, `STOP ALL`, `RESET`
- **Manual-Only Actuators (8 — require `STATE_MANUAL_OVERRIDE`):** `IN OPEN`, `IN CLOSE`, `OUT OPEN`, `OUT CLOSE`, `PUMP ON`, `PUMP OFF`, `ALARM ON`, `ALARM OFF`

### Anti-Replay & Session Binding Lifecycle

```mermaid
sequenceDiagram
    participant App as Android App (Owner UID)
    participant FS as Cloud Firestore (Multi-UID Rules)
    participant ESP as ESP32 Core 0 / Core 1 (ESP32 UID)

    App->>FS: SET live/command { command: "PUMP ON", requestId: "uuid-42", targetSessionId: "boot_9f2a", status: "PENDING" }
    Note over App: Button locked with spinner (4.0s Cloud / 2.5s LAN timeout)
    ESP->>FS: Poll / Listen live/command
    alt targetSessionId != current bootSessionId
        ESP->>FS: PATCH live/command { status: "REJECTED" }
        ESP->>FS: SET live/command_ack { requestId: "uuid-42", accepted: false, reason: "STALE_SESSION" }
    else Valid Session & Core 1 Safety Guard Passes
        ESP->>ESP: Core 1 Executes Interlocked Actuation
        ESP->>FS: PATCH live/command { status: "EXECUTED" }
        ESP->>FS: SET live/command_ack { requestId: "uuid-42", accepted: true, reason: "OK", fsmState: "STATE_MANUAL_OVERRIDE" }
        ESP->>FS: SET live/telemetry { heartbeatSeq: +1, pump: true, ... }
    end
    FS-->>App: Snapshot live/command_ack (filtered by exact pendingRequestId)
    Note over App: Reconciles UI state & unlocks button
```

---

## 4. Multi-UID Pairing Flow (Zero-Trust)

1. **Operator Claims Device:** User signs in with Google on Android (`CredentialManager`). `AquaFirebaseClient.connectDevice()` checks `devices/{deviceId}`; if absent, it creates the document with `ownerUid = uid` and `authorizedUids = [uid]`.
2. **ESP32 Dedicated Account:** In Firebase Console → **Authentication → Email/Password**, create a dedicated device user (e.g., `esp32-tank01@example.local`) and copy its **Auth UID**.
3. **Owner Authorizes ESP32:** Operator pastes the ESP32 Auth UID into **Settings → Firebase Cloud → ESP32 Auth UID**. `AquaFirebaseClient.updateAuthorizedEsp32Uid()` updates `authorizedUids` to `[ownerUid, esp32Uid]` (max 10 UIDs). Any third-party Firebase user is denied all reads and writes by `firestore.rules`.

---

## 5. Firebase Spark Free-Tier Quota Math

The flat single-document overwrite architecture (`live/telemetry`) was specifically engineered to stay comfortably inside the **Firebase Spark Plan free tier** (**20,000 writes/day** and **50,000 reads/day**):

| Operational Scenario | Cadence | Daily Firestore Writes | Daily Firestore Reads (1 Active App) | Spark Free Tier Headroom |
| :--- | :--- | :---: | :---: | :--- |
| **Idle / Steady State (Event + 15s Keepalive)** | 1 write / 15s | `5,760 writes/day` | `5,760 reads/day` | **28.8% writes · 11.5% reads** |
| **Active Monitoring (5s Heartbeat, 24/7 Continuous)** | 1 write / 5s | `17,280 writes/day` | `17,280 reads/day` | **86.4% writes · 34.6% reads** |
| **Realistic Daily Profile (2h Active @ 5s + 22h Idle @ 15s)** | Adaptive | **`6,720 writes/day`** | **`6,720 reads/day`** | **33.6% writes · 13.4% reads** |
| **Critical Audit Events (`events/*`)** | Incident-only | `< 50 writes/day` | `< 50 reads/day` | `< 0.3%` |

> **Key Optimization:** Never write a new document per telemetry sample in Firestore. Always overwrite the single `devices/{deviceId}/live/telemetry` document on Cloud, and store historical time-series locally in Android **Room v2** (`telemetry_snapshots`, throttled to 2s and pruned to 1,000 rows).

---

## 6. Sanitized ESP32 Reference Snippets (Viva Presentation Ready)

### A. Unified ESP32 WebSocket Telemetry JSON (`ws://<esp32-ip>:8765`)

```json
{
  "type": "telemetry",
  "levelPercent": 40,
  "probes": {
    "p0": null,
    "p1": true,
    "p2": true,
    "p3": false,
    "p4": false
  },
  "flowLPM": 4.6,
  "totalLiters": 18.42,
  "pulses": 8289,
  "fsmState": "STATE_FILLING",
  "inValve": true,
  "outValve": true,
  "pump": true,
  "alarm": false,
  "probeFault": false,
  "dryRunFault": false,
  "fullStabilitySec": 0,
  "dryRunSec": 0,
  "oledLines": [
    "FILLING 40% 4.6L",
    "IN:ON P:ON O:ON"
  ],
  "bootSessionId": "esp32_boot_a7f3",
  "deviceIp": "192.168.1.100",
  "heartbeatSeq": 142,
  "uptimeMs": 710240,
  "timestamp": 1765120000000
}
```

### B. ESP32 WebSocket Command Request & ACK JSON

```json
// Android -> ESP32 (Local WebSocket)
{
  "type": "command",
  "command": "PUMP ON",
  "requestId": "req-9c21d48a-61e0-49f1-8f02-23c1b5908211"
}

// ESP32 -> Android (Command ACK)
{
  "type": "command_ack",
  "requestId": "req-9c21d48a-61e0-49f1-8f02-23c1b5908211",
  "command": "PUMP ON",
  "accepted": false,
  "reason": "DEAD_HEAD_GUARD: Open IN valve before starting PUMP"
}
```

### C. Sanitized ESP32 Core 0 Firestore REST Telemetry `PATCH` (Reference)

> **Security Reminder:** Load `FIREBASE_API_KEY`, `ESP32_EMAIL`, and `ESP32_PASSWORD` from a git-ignored `secrets.h` header on the ESP32—never hardcode live credentials in committed firmware.

```http
PATCH https://firestore.googleapis.com/v1/projects/<YOUR_FIREBASE_PROJECT_ID>/databases/<YOUR_FIRESTORE_DB_ID>/documents/devices/aquaintel_01/live/telemetry HTTP/1.1
Host: firestore.googleapis.com
Authorization: Bearer <ESP32_FIREBASE_ID_TOKEN>
Content-Type: application/json

{
  "fields": {
    "levelPercent":     { "integerValue": "40" },
    "probes": {
      "mapValue": {
        "fields": {
          "p0": { "nullValue": null },
          "p1": { "booleanValue": true },
          "p2": { "booleanValue": true },
          "p3": { "booleanValue": false },
          "p4": { "booleanValue": false }
        }
      }
    },
    "flowLPM":          { "doubleValue": 4.6 },
    "totalLiters":      { "doubleValue": 18.42 },
    "pulses":           { "integerValue": "8289" },
    "fsmState":         { "stringValue": "STATE_FILLING" },
    "inValve":          { "booleanValue": true },
    "outValve":         { "booleanValue": true },
    "pump":             { "booleanValue": true },
    "alarm":            { "booleanValue": false },
    "probeFault":       { "booleanValue": false },
    "dryRunFault":      { "booleanValue": false },
    "fullStabilitySec": { "integerValue": "0" },
    "dryRunSec":        { "integerValue": "0" },
    "oledLines": {
      "arrayValue": {
        "values": [
          { "stringValue": "FILLING 40% 4.6L" },
          { "stringValue": "IN:ON P:ON O:ON" }
        ]
      }
    },
    "bootSessionId":    { "stringValue": "esp32_boot_a7f3" },
    "deviceIp":         { "stringValue": "192.168.1.100" },
    "heartbeatSeq":     { "integerValue": "142" },
    "uptimeMs":         { "integerValue": "710240" },
    "updatedAt":        { "timestampValue": "2026-12-07T09:00:00Z" }
  }
}
```

> **Note on `updatedAt`:** When using the Firestore REST `:commit` transform endpoint (`setToServerValue: "REQUEST_TIME"`), Firestore injects exact server time so `request.resource.data.updatedAt == request.time` passes in `firestore.rules`.
