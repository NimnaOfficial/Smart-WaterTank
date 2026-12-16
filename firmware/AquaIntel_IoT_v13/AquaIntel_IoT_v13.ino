/*
 * =====================================================================
 *  AquaIntel IoT v130 — Finalized Dual-Core Headless SCADA Firmware
 *  100% Aligned with AquaIntel Android App & Hardened firestore.rules
 *
 *  Hardware Pinout:
 *    - AJ-SR04T Waterproof Ultrasonic : TRIG = GPIO 18, ECHO = GPIO 32
 *    - YF-S201 Hall-Effect Flow       : SIG  = GPIO 13 (via 1k resistor)
 *    - 0.96" SSD1306 I2C OLED         : SDA  = GPIO 21, SCL  = GPIO 22
 *    - 4-Ch Active-LOW Relay Module   : IN1(IN)=26, IN2(OUT)=27,
 *                                       IN3(PUMP)=4, IN4(AUX)=15
 *    - Headless Rig                   : Physical LEDs & Buzzer REMOVED
 *
 *  Physical Tank Calibration Defaults (persisted in NVS & synced to Cloud):
 *    - tankHeightCm = 68.0 cm | blindSpotCm = 22.0 cm (46 cm usable)
 *    - tankCapacityLiters = 500.0 L | autoFillStartPct = 30% | Stop = 95%
 * =====================================================================
 */

#include <Arduino.h>
#include <Wire.h>
#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <Preferences.h>
#include <time.h>
#include <math.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <ArduinoJson.h>          // Requires ArduinoJson v7.x
#include <AsyncTCP.h>             // Required by ESPAsyncWebServer
#include <ESPAsyncWebServer.h>    // Serves ws://<localIp>/ws on port 80

// =====================================================================
// 1. USER CONFIGURATION (OPTIONAL GITIGNORED secrets.h + INLINE FALLBACK)
//    Recommended: copy secrets.h.example -> secrets.h and fill the 4
//    credentials there so your passwords are never committed to Git.
// =====================================================================
#if defined(__has_include)
  #if __has_include("secrets.h")
    #include "secrets.h"
  #endif
#endif

#ifndef WIFI_SSID
  #define WIFI_SSID               "YOUR_WIFI_SSID"              // Must be 2.4 GHz
#endif
#ifndef WIFI_PASSWORD
  #define WIFI_PASSWORD           "YOUR_WIFI_PASSW"
#endif

// Set to false for offline / Local LAN USB bench testing; true for Cloud Sync
#define ENABLE_CLOUD_FIRESTORE  true

// Auto-filled from app/google-services.json & firebase_applet_config.xml
#define FIREBASE_API_KEY        "AIzaSyD7oy5HfOEf3yZ5BJMz_IkYddJXI_iNPcQ"
#define FIREBASE_PROJECT_ID     "gen-lang-client-0430407640"

// Exact Named Firestore DB from app/src/main/res/values/firebase_applet_config.xml
#define FIRESTORE_DATABASE_ID   "ai-studio-android-aquainte-2cc17597-d7fd-418e-ba8a-a99cb62acfee"

// Matches AquaFirebaseClient.kt & AppPreferencesRepository.kt default Device ID
#define DEVICE_ID               "aquaintel_01"

// Dedicated Firebase Email/Password account whose UID is added in App -> Paired ESP32 Auth UID
#ifndef DEVICE_AUTH_EMAIL
  #define DEVICE_AUTH_EMAIL       "esp32-device@yourdomain.com"
#endif
#ifndef DEVICE_AUTH_PASSWORD
  #define DEVICE_AUTH_PASSWORD    "YOUR_DEVICE_ACCOUNT_PASSWORD"
#endif
// =====================================================================
// 2. FINALIZED v13.0 HARDWARE PINOUT
// =====================================================================
// Active-LOW Relay Module (LOW = ON / Energized, HIGH = OFF)
#define RELAY_ON        LOW
#define RELAY_OFF       HIGH


#define IN_VALVE_PIN    26    // Relay IN1: Inlet Solenoid Valve
#define OUT_VALVE_PIN   27    // Relay IN2: Outlet Solenoid Valve
#define PUMP_PIN        4     // Relay IN3: 12V Water Pump
#define AUX_RELAY_PIN   15    // Relay IN4: Spare / Auxiliary Relay

// Sensors (Headless: no physical LEDs or Buzzer)
#define TRIG_PIN        18    // AJ-SR04T Trigger
#define ECHO_PIN        32    // AJ-SR04T Echo (use 1k/2k divider if VCC = 5V)
#define FLOW_PIN        13    // YF-S201 Signal (via 1k series resistor)

// I2C OLED Display
#define OLED_SDA        21
#define OLED_SCL        22
#define SCREEN_WIDTH    128
#define SCREEN_HEIGHT   64

// =====================================================================
// 3. SENSOR, SAFETY & TIMING CONSTANTS
// =====================================================================
const float    PULSES_PER_LITRE          = 450.0f;
const float    DRY_RUN_MIN_LPM           = 0.2f;     // Matches ScadaSafetyEngine
const uint32_t DRY_RUN_TIMEOUT_MS        = 5500UL;   // > 5s continuous low flow
const uint32_t FULL_STABLE_DEBOUNCE_MS   = 3000UL;   // 3s stability before stop
const uint32_t SENSOR_INTERVAL_MS        = 150UL;    // Ultrasonic poll rate
const uint32_t FLOW_INTERVAL_MS          = 1000UL;   // 1 Hz flow integration
const uint32_t OLED_INTERVAL_MS          = 100UL;    // 10 FPS display refresh
const uint32_t WS_PUSH_INTERVAL_MS       = 1000UL;   // 1 Hz LAN WebSocket push
const uint32_t CLOUD_PUSH_INTERVAL_MS    = 2000UL;   // 2s heartbeat (< 10s watchdog)
const uint32_t CLOUD_CMD_POLL_MS         = 1200UL;   // Fast command poll (< 3500ms ACK)
const uint32_t WIFI_RETRY_INTERVAL_MS    = 15000UL;  // Reconnect nudge if Wi-Fi drops
const uint32_t AUTH_RETRY_BACKOFF_MS     = 15000UL;  // Avoid hammering auth endpoint on error
const uint8_t  MAX_CONSECUTIVE_TIMEOUTS  = 20;       // ~3.0s without echo -> FAULT
const float    ULTRASONIC_MAX_CM         = 400.0f;
const int      MEDIAN_WINDOW             = 5;
const float    EMA_ALPHA                 = 0.35f;    // Matches app EMA smoothing

// =====================================================================
// 4. SHARED DATA STRUCTURES (PROTECTED BY stateMutex)
// =====================================================================
struct CalibrationConfig {
  float tankHeightCm       = 68.0f;   // Shortened physical tank (68 - 22 = 46 cm usable)
  float blindSpotCm        = 22.0f;   // AJ-SR04T safe air gap
  float tankCapacityLiters = 500.0f;
  float autoFillStartPct   = 30.0f;
  float autoFillStopPct    = 95.0f;
};

struct RelayState {
  bool inValve  = false;
  bool outValve = false;
  bool pump     = false;
  bool aux      = false;
};

struct SystemData {
  // Continuous Ultrasonic Telemetry
  float      levelPercent     = 0.0f;
  float      distanceCm       = 0.0f;
  float      waterDepthCm     = 0.0f;
  float      volumeLiters     = 0.0f;

  // YF-S201 Flow Telemetry
  float      flowRateLpm      = 0.0f;
  float      sessionLiters    = 0.0f;
  float      dailyTotalLiters = 0.0f;

  // Mode, FSM & Actuators
  String     mode             = "AUTO";   // "AUTO" | "MANUAL" | "SAFE_LOCK"
  String     fsmState         = "IDLE";   // "IDLE" | "FILLING" | "DRAINING" | "FULL" | "FAULT"
  RelayState relays;

  // Fault Engine
  bool       faultActive      = false;
  String     faultCode        = "NONE";   // "NONE" | "DRY_RUN_FAULT" | "ULTRASONIC_BLIND_SPOT" | "ULTRASONIC_TIMEOUT" | "OVERFLOW_RISK"
  String     faultMessage     = "";

  // System Diagnostics
  int        rssiDbm          = -60;
  uint32_t   uptimeSec        = 0;
  int        core0LoadPct     = 0;
  int        core1LoadPct     = 0;
  String     localIp          = "0.0.0.0";
  bool       oledOnline       = false;
  uint64_t   timestampMs      = 0;

  // Sync, Warm-Up & Deferred NVS Persistence Flags
  String     lastAppliedCmdId = "";
  bool       ackPushRequested = false;
  bool       sensorReady      = false;
  bool       nvsCalDirty      = false;
  bool       nvsCmdDirty      = false;
  CalibrationConfig cal;
};

// =====================================================================
// 5. GLOBALS, MUTEXES & PERIPHERALS
// =====================================================================
Adafruit_SSD1306  display(SCREEN_WIDTH, SCREEN_HEIGHT, &Wire, -1);
AsyncWebServer    webServer(80);
AsyncWebSocket    ws("/ws");
Preferences       prefs;

// Lock ordering rule (prevents deadlock): ALWAYS stateMutex -> logMutex
SemaphoreHandle_t stateMutex = nullptr;
SemaphoreHandle_t logMutex   = nullptr;
SystemData        sysData;

/*/*
 * =====================================================================
 *  AquaIntel IoT v13.0 — Optional Local Secrets Header (Template)
 *
 *  HOW TO USE:
 *    1. Copy this file to:  firmware/AquaIntel_IoT_v13/secrets.h
 *    2. Fill in your 4 real credentials below.
 *    3. secrets.h is gitignored automatically — never commit real
 *       Wi-Fi passwords or Firebase device passwords to GitHub.
 * =====================================================================
 */
#pragma once

// 2.4 GHz Wi-Fi Network Credentials
#define WIFI_SSID               "YOUR_WIFI_SSID"
#define WIFI_PASSWORD           "YOUR_WIFI_PASSWORD"

// Dedicated Firebase Email/Password account for the ESP32
// (Paste its Firebase Auth UID into Android App -> Settings -> Paired ESP32 Auth UID)
#define DEVICE_AUTH_EMAIL       "esp32-device@yourdomain.com"
#define DEVICE_AUTH_PASSWORD    "YOUR_DEVICE_ACCOUNT_PASSWORD"*/
// Dual-core safe ISR counter
portMUX_TYPE      flowMux    = portMUX_INITIALIZER_UNLOCKED;
volatile uint32_t pulseCount = 0;

// Filter & FSM state (accessed under stateMutex)
float    medianBuf[MEDIAN_WINDOW];
int      medianCount        = 0;
int      medianIdx          = 0;
float    emaDistanceCm      = -1.0f;
uint8_t  timeoutStreak      = 0;
bool     dryRunTimerActive  = false;
uint32_t dryRunLowFlowStart = 0;
bool     fullTimerActive    = false;
uint32_t fullStableStart    = 0;
bool     autoPumpLatched    = false;
int      lastDayOfYear      = -1;

// OLED 2-line rolling log (protected by logMutex) & Core 1 Serial buffer
String   terminalLog[2]     = { "> AQUAINTEL v13.0", "> BOOTING..." };
String   serialRxBuf        = "";

// Core 0 Firebase Auth state (rollover-safe duration tracking + error backoff)
String   fbIdToken          = "";
uint32_t fbTokenAcquiredMs  = 0;
uint32_t fbTokenValidMs     = 0;
uint32_t fbLastAuthFailMs   = 0;
bool     fbAuthFailedOnce   = false;

// =====================================================================
// 6. THREAD-SAFE ISR, FORMATTING, LOGGING & NVS HELPERS
// =====================================================================
void IRAM_ATTR onFlowPulse() {
  portENTER_CRITICAL_ISR(&flowMux);
  pulseCount++;
  portEXIT_CRITICAL_ISR(&flowMux);
}

bool isPlaceholder(const char* val) {
  if (!val || val[0] == '\0') return true;
  if (strncmp(val, "YOUR_", 5) == 0) return true;
  if (strstr(val, "yourdomain.com") != nullptr) return true;
  return false;
}

float safeClampFloat(float v, float lo, float hi) {
  if (!isfinite(v)) return lo;
  if (v < lo) return lo;
  if (v > hi) return hi;
  return v;
}

float round1(float v) {
  return roundf(v * 10.0f) / 10.0f;
}

String u64ToString(uint64_t v) {
  char buf[24];
  snprintf(buf, sizeof(buf), "%llu", (unsigned long long)v);
  return String(buf);
}

void pushLog(const char* msg) {
  if (logMutex && xSemaphoreTake(logMutex, pdMS_TO_TICKS(25)) == pdTRUE) {
    terminalLog[0] = terminalLog[1];
    terminalLog[1] = String("> ") + msg;
    Serial.println(terminalLog[1]);
    xSemaphoreGive(logMutex);
  } else {
    Serial.print("> ");
    Serial.println(msg);
  }
}

void loadPersistentStateFromNVS(SystemData& d) {
  prefs.begin("aquaintel", true);
  d.cal.tankHeightCm       = safeClampFloat(prefs.getFloat("tankH",  68.0f),  25.0f, 1000.0f);
  d.cal.blindSpotCm        = safeClampFloat(prefs.getFloat("blind",  22.0f),  10.0f, 100.0f);
  d.cal.tankCapacityLiters = safeClampFloat(prefs.getFloat("capL",   500.0f), 10.0f, 100000.0f);
  d.cal.autoFillStartPct   = safeClampFloat(prefs.getFloat("fStart", 30.0f),  5.0f,  90.0f);
  d.cal.autoFillStopPct    = safeClampFloat(prefs.getFloat("fStop",  95.0f),  20.0f, 99.0f);
  if (d.cal.tankHeightCm <= d.cal.blindSpotCm) {
    d.cal.tankHeightCm = 68.0f;
    d.cal.blindSpotCm  = 22.0f;
  }
  if (d.cal.autoFillStartPct >= d.cal.autoFillStopPct) {
    d.cal.autoFillStartPct = 30.0f;
    d.cal.autoFillStopPct  = 95.0f;
  }
  d.lastAppliedCmdId = prefs.getString("lastCd", "");
  prefs.end();
}

void writeRelaysToHardware(const RelayState& r) {
  digitalWrite(IN_VALVE_PIN,  r.inValve  ? RELAY_ON : RELAY_OFF);
  digitalWrite(OUT_VALVE_PIN, r.outValve ? RELAY_ON : RELAY_OFF);
  digitalWrite(PUMP_PIN,      r.pump     ? RELAY_ON : RELAY_OFF);
  digitalWrite(AUX_RELAY_PIN, r.aux      ? RELAY_ON : RELAY_OFF);
}

// Must be called while holding stateMutex
void triggerFaultLocked(const char* code, const char* msg) {
  sysData.faultActive  = true;
  sysData.faultCode    = code;
  sysData.faultMessage = String(msg).substring(0, 200);
  sysData.fsmState     = "FAULT";
  sysData.mode         = "SAFE_LOCK";
  autoPumpLatched      = false;
  dryRunTimerActive    = false;

  // Hard cut all water-moving actuators immediately
  sysData.relays.inValve  = false;
  sysData.relays.outValve = false;
  sysData.relays.pump     = false;
  writeRelayToHardware(sysData.relays);
  sysData.ackPushRequested = true;
}

// =====================================================================
// 7. AJ-SR04T ULTRASONIC MEDIAN + EMA FILTER
// =====================================================================
float computeMedian(const float* arr, int n) {
  float tmp[MEDIAN_WINDOW];
  for (int i = 0; i < n; i++) tmp[i] = arr[i];
  for (int i = 1; i < n; i++) {
    float key = tmp[i];
    int j = i - 1;
    while (j >= 0 && tmp[j] > key) {
      tmp[j + 1] = tmp[j];
      j--;
    }
    tmp[j + 1] = key;
  }
  return tmp[n / 2];
}

// Returns raw distance in cm, or -1.0f on timeout/out-of-range
float sampleUltrasonicCm() {
  digitalWrite(TRIG_PIN, OW);
  delayMicroseconds(3);
  digitalWrite(TRIG_PIN, HIGH);
  delayMicroseconds(20);  // 20us trigger pulse required by AJ-SR04T
  digitalWrite(TRIG_PIN, LOW);

  unsigned long echoUs = pulseIn(ECHO_PIN, HIGH, 30000UL);
  if (echoUs == 0) return -1.0f;

  float cm = ((float)echoUs * 0.0343f) * 0.5f;
  if (cm < 1.0f || cm > ULTRASONIC_MAX_CM) return -1.0f;
  return cm;
}

uint64_t getEpochMs() {
  struct timeval tv;
  gettimeofday(&tv, nullptr);
  if (tv.tv_sec > 1700000000L) {
    return (uint64_t)tv.tv_sec * 1000ULL + (uint64_t)(tv.tv_usec / 1000ULL);
  }
  return (uint64_t)millis();
}

void saveCalibrationToNVS(const CalibrationConfig& c) {
  prefs.begin("aquaintel", false);
  prefs.putFloat("tankH",  c.tankHeightCm);
  prefs.putFloat("blind",  c.blindSpotCm);
  prefs.putFloat("capL",   c.tankCapacityLiters);
  prefs.putFloat("fStart", c.autoFillStartPct);
  prefs.putFloat("fStop",  c.autoFillStopPct);
  prefs.end();
}

void saveLastCmdIdToNVS(const String& cmdId) {
  if (cmdId.isEmpty()) return;
  prefs.begin("aquaintel", false);
  prefs.putString("lastCmd", cmdId);
  prefs.end();
}

// =====================================================================
// 8. UNIFIED COMMAND APPLIER (WS, FIRESTORE & SERIAL CLI)
//    Returns true if EXECUTED, false if REJECTED by safety interlock
// =====================================================================
bool applyCalibrationObjectLocked(JsonObjectConst cal) {
  CalibrationConfig next = sysData.cal;
  if (!cal["tankHeightCm"].isNull())       next.tankHeightCm       = safeClampFloat(cal["tankHeightCm"].as<float>(),       25.0f, 1000.0f);
  if (!cal["blindSpotCm"].isNull())        next.blindSpotCm        = safeClampFloat(cal["blindSpotCm"].as<float>(),        10.0f, 100.0f);
  if (!cal["tankCapacityLiters"].isNull()) next.tankCapacityLiters = safeClampFloat(cal["tankCapacityLiters"].as<float>(), 10.0f, 100000.0f);
  if (!cal["autoFillStartPct"].isNull())   next.autoFillStartPct   = safeClampFloat(cal["autoFillStartPct"].as<float>(),   5.0f,  90.0f);
  if (!cal["autoFillStopPct"].isNull())    next.autoFillStopPct    = safeClampFloat(cal["autoFillStopPct"].as<float>(),    20.0f, 99.0f);

  bool valid = (next.tankHeightCm > next.blindSpotCm) && (next.autoFillStartPct < next.autoFillStopPct);
  if (!valid) return false;

  bool changed = fabsf(next.tankHeightCm - sysData.cal.tankHeightCm) > 0.05f ||
                 fabsf(next.blindSpotCm - sysData.cal.blindSpotCm) > 0.05f ||
                 fabsf(next.tankCapacityLiters - sysData.cal.tankCapacityLiters) > 0.05f ||
                 fabsf(next.autoFillStartPct - sysData.cal.autoFillStartPct) > 0.05f ||
                 fabsf(next.autoFillStopPct - sysData.cal.autoFillStopPct) > 0.05f;

  if (changed) {
    sysData.cal         = next;
    sysData.nvsCalDirty = true; // Deferred to Core 1 so WS callback never blocks on flash
    pushLog("CAL UPDATED");
  }
  return true;
}

bool applyIncomingCommandJson(JsonVariantConst doc, TickType_t mutexWaitTicks = portMAX_DELAY) {
  if (!stateMutex || xSemaphoreTake(stateMutex, mutexWaitTicks) != pdTRUE) {
    return false;
  }

  String cmdId = doc["cmdId"] | "";
  if (cmdId.length() > 0 && cmdId == sysData.lastAppliedCmdId) {
    xSemaphoreGive(stateMutex);
    return true; // Already executed earlier — safe to confirm EXECUTED
  }
  if (cmdId.length() > 0) {
    sysData.lastAppliedCmdId = cmdId;
    sysData.nvsCmdDirty      = true;
  }

  bool executed = true;

  // 1. Calibration update (matches Telemetry.kt & firestore.rules bounds)
  if (doc["calibration"].is<JsonObjectConst>()) {
    if (!applyCalibrationObjectLocked(doc["calibration"].as<JsonObjectConst>())) {
      executed = false;
      pushLog("BLK: BAD CAL");
    }
  }

  // 2. Emergency Stop (highest priority — always succeeds)
  if (doc["emergencyStop"] | false) {
    sysData.mode            = "MANUAL";
    autoPumpLatched         = false;
    dryRunTimerActive       = false;
    sysData.relays.inValve  = false;
    sysData.relays.outValve = false;
    sysData.relays.pump     = false;
    sysData.relays.aux      = false;
    writeRelaysToHardware(sysData.relays);
    pushLog("EMERGENCY STOP!");
    sysData.ackPushRequested = true;
    xSemaphoreGive(stateMutex);
    return true;
  }

  // 3. Fault Reset (flushes stale filter & timer state)
  if (doc["resetFault"] | false) {
    sysData.faultActive  = false;
    sysData.faultCode    = "NONE";
    sysData.faultMessage = "";
    dryRunTimerActive    = false;
    dryRunLowFlowStart   = 0;
    timeoutStreak        = 0;
    medianCount          = 0;
    medianIdx            = 0;
    emaDistanceCm        = -1.0f;
    fullTimerActive      = false;
    if (sysData.mode == "SAFE_LOCK") sysData.mode = "AUTO";
    pushLog("FAULT RESET OK");
  }

  // 4. Mode Switch
  if (doc["mode"].is<const char*>()) {
    String m = doc["mode"].as<String>();
    if (m == "AUTO" || m == "MANUAL") {
      if (!sysData.faultActive) {
        if (sysData.mode != m) {
          sysData.mode = m;
          if (m == "MANUAL") autoPumpLatched = false;
          pushLog(m == "AUTO" ? "MODE -> AUTO" : "MODE -> MANUAL");
        }
      } else {
        executed = false;
        pushLog("BLK: FAULT ACTIVE");
      }
    }
  }

  // 5. Manual Relay Control (Dead-Head & >= 98% Overflow Interlocks matching App)
  if (doc["relays"].is<JsonObjectConst>()) {
    if (sysData.mode == "MANUAL" && !sysData.faultActive) {
      JsonObjectConst r = doc["relays"];
      bool nextIn   = r["inValve"].is<bool>()  ? r["inValve"].as<bool>()  : sysData.relays.inValve;
      bool nextOut  = r["outValve"].is<bool>() ? r["outValve"].as<bool>() : sysData.relays.outValve;
      bool nextAux  = r["aux"].is<bool>()      ? r["aux"].as<bool>()      : sysData.relays.aux;
      bool nextPump = r["pump"].is<bool>()     ? r["pump"].as<bool>()     : sysData.relays.pump;

      // Overflow Guard: block turning Pump ON at >= 98%
      if (nextPump && sysData.levelPercent >= 98.0f) {
        nextPump = false;
        executed = false;
        pushLog("BLK: TANK >= 98%");
      }

      // Dead-Head Guard: Pump cannot run while Inlet Valve (IN1) is closed
      if (nextPump && !nextIn) {
        if (sysData.relays.pump) {
          nextIn   = true;  // Refuse closing IN1 while Pump is running
          executed = false;
          pushLog("BLK: STOP PUMP 1ST");
        } else {
          nextPump = false; // Refuse starting Pump while IN1 is closed
          executed = false;
          pushLog("BLK: OPEN IN1 1ST");
        }
      }

      if (nextPump && !sysData.relays.pump) {
        sysData.sessionLiters = 0.0f;
        dryRunTimerActive     = false;
      }

      sysData.relays.inValve  = nextIn;
      sysData.relays.outValve = nextOut;
      sysData.relays.pump     = nextPump;
      sysData.relays.aux      = nextAux;
      writeRelaysToHardware(sysData.relays);
    } else if (sysData.faultActive) {
      executed = false;
    }
  }

  sysData.ackPushRequested = true;
  xSemaphoreGive(stateMutex);
  return executed;
}

// =====================================================================
// 9. SERIALIZE TELEMETRY & COMMAND ACK (EXACT v13.0 JSON CONTRACT)
// =====================================================================
String buildTelemetryJson(TickType_t mutexWaitTicks = portMAX_DELAY) {
  if (!stateMutex || xSemaphoreTake(stateMutex, mutexWaitTicks) != pdTRUE) {
    return "";
  }

  JsonDocument doc;
  doc["levelPercent"]     = round1(safeClampFloat(sysData.levelPercent,     0.0f, 100.0f));
  doc["distanceCm"]       = round1(safeClampFloat(sysData.distanceCm,       0.0f, 1000.0f));
  doc["waterDepthCm"]     = round1(safeClampFloat(sysData.waterDepthCm,     0.0f, 1000.0f));
  doc["volumeLiters"]     = round1(safeClampFloat(sysData.volumeLiters,     0.0f, 100000.0f));
  doc["flowRateLpm"]      = round1(safeClampFloat(sysData.flowRateLpm,      0.0f, 500.0f));
  doc["sessionLiters"]    = round1(safeClampFloat(sysData.sessionLiters,    0.0f, 100000.0f));
  doc["dailyTotalLiters"] = round1(safeClampFloat(sysData.dailyTotalLiters, 0.0f, 1000000.0f));
  doc["mode"]             = sysData.mode;
  doc["fsmState"]         = sysData.fsmState;

  JsonObject rel = doc["relays"].to<JsonObject>();
  rel["inValve"]  = sysData.relays.inValve;
  rel["outValve"] = sysData.relays.outValve;
  rel["pump"]     = sysData.relays.pump;
  rel["aux"]      = sysData.relays.aux;

  JsonObject flt = doc["faults"].to<JsonObject>();
  flt["active"]  = sysData.faultActive;
  flt["code"]    = sysData.faultCode;
  flt["message"] = sysData.faultMessage.substring(0, 200);

  JsonObject sys = doc["system"].to<JsonObject>();
  sys["rssiDbm"]      = constrain(sysData.rssiDbm, -120, 0);
  sys["uptimeSec"]    = sysData.uptimeSec;
  sys["core0LoadPct"] = constrain(sysData.core0LoadPct, 0, 100);
  sys["core1LoadPct"] = constrain(sysData.core1LoadPct, 0, 100);
  sys["localIp"]      = sysData.localIp.substring(0, 64);
  sys["oledOnline"]   = sysData.oledOnline;
  sys["timestamp"]    = sysData.timestampMs;

  xSemaphoreGive(stateMutex);

  String out;
  serializeJson(doc, out);
  return out;
}

String buildCommandAckJson(const String& cmdId, bool executed) {
  JsonDocument doc;
  doc["type"]   = "command_ack";
  doc["cmdId"]  = cmdId;
  doc["status"] = executed ? "EXECUTED" : "REJECTED";
  String out;
  serializeJson(doc, out);
  return out;
}

// =====================================================================
// 10. NON-BLOCKING OLED RENDERER, DIAGNOSTIC SCAN & SERIAL CLI (CORE 1)
// =====================================================================
void renderOLED() {
  xSemaphoreTake(stateMutex, portMAX_DELAY);
  if (!sysData.oledOnline) {
    xSemaphoreGive(stateMutex);
    return;
  }
  SystemData snap = sysData;
  xSemaphoreGive(stateMutex);

  String log0, log1;
  if (logMutex && xSemaphoreTake(logMutex, pdMS_TO_TICKS(10)) == pdTRUE) {
    log0 = terminalLog[0];
    log1 = terminalLog[1];
    xSemaphoreGive(logMutex);
  }

  display.clearDisplay();
  display.setTextColor(SSD1306_WHITE);

  // Left vertical graphical tank bar (0–100%)
  display.drawRect(0, 0, 24, 64, SSD1306_WHITE);
  int pctInt = (int)safeClampFloat(snap.levelPercent, 0.0f, 100.0f);
  int fillH  = map(pctInt, 0, 100, 0, 62);
  display.fillRect(1, 63 - fillH, 22, fillH, SSD1306_WHITE);

  // Right telemetry panel
  const int col = 28;
  display.fillRect(col, 0, 100, 10, SSD1306_WHITE);
  display.setTextColor(SSD1306_BLACK);
  display.setTextSize(1);
  display.setCursor(col + 2, 1);

  if (snap.faultActive)           display.print("! " + snap.faultCode.substring(0, 13));
  else if (snap.mode == "MANUAL") display.print("MANUAL MODE");
  else                            display.print("AUTO: " + snap.fsmState);

  display.setTextColor(SSD1306_WHITE);
  display.setCursor(col, 12);
  display.printf("%.0f%% %.1fcm", snap.levelPercent, snap.waterDepthCm);

  display.setCursor(col, 22);
  display.printf("IN:%s OUT:%s", snap.relays.inValve ? "ON" : "--", snap.relays.outValve ? "ON" : "--");

  display.setCursor(col, 32);
  display.printf("P:%s %.1fL/m", snap.relays.pump ? "ON" : "--", snap.flowRateLpm);

  display.drawFastHLine(col, 42, 100, SSD1306_WHITE);
  display.setCursor(col, 45);
  display.print(log0.substring(0, 16));
  display.setCursor(col, 55);
  display.print(log1.substring(0, 16));
  display.display();
}

void runHardwareDiagnostics() {
  Serial.println("\n--- HARDWARE DIAGNOSTIC SCAN ---");
  int i2cFound = 0;
  for (uint8_t addr = 1; addr < 127; addr++) {
    Wire.beginTransmission(addr);
    if (Wire.endTransmission() == 0) {
      Serial.printf("[I2C] Found device at 0x%02X\n", (unsigned int)addr);
      i2cFound++;
    }
  }
  if (i2cFound == 0) {
    Serial.println("[I2C] No devices found! Check OLED 3.3V, GND, GPIO 21(SDA), GPIO 22(SCL).");
  }

  float rawCm = sampleUltrasonicCm();
  if (rawCm < 0.0f) {
    Serial.println("[AJ-SR04T] Raw echo: TIMEOUT (check 5V power, 1k/2k divider, GPIO 18/32, probe plug).");
  } else {
    Serial.printf("[AJ-SR04T] Raw echo: %.1f cm\n", rawCm);
  }
  Serial.printf("[WIFI] Status=%d IP=%s RSSI=%d dBm\n",
                (int)WiFi.status(), WiFi.localIP().toString().c_str(), WiFi.RSSI());
  Serial.printf("[HEAP] Free=%u bytes\n", (unsigned int)ESP.getFreeHeap());
  Serial.println("--------------------------------\n");
}

void pollSerialNonBlocking() {
  while (Serial.available()) {
    char c = (char)Serial.read();
    if (c == '\r') continue;
    if (c != '\n') {
      if (serialRxBuf.length() < 64) serialRxBuf += c;
      continue;
    }

    serialRxBuf.trim();
    serialRxBuf.toUpperCase();
    String cmd = serialRxBuf;
    serialRxBuf = "";
    if (cmd.isEmpty()) return;

    if (cmd == "STATUS") {
      Serial.println(buildTelemetryJson());
      return;
    }
    if (cmd == "SCAN") {
      runHardwareDiagnostics();
      return;
    }

    JsonDocument doc;
    if (cmd == "AUTO")                                doc["mode"] = "AUTO";
    else if (cmd == "MANUAL" || cmd == "OVERRIDE ON") doc["mode"] = "MANUAL";
    else if (cmd == "STOP ALL")                       doc["emergencyStop"] = true;
    else if (cmd == "RESET")                          doc["resetFault"] = true;
    else if (cmd == "IN OPEN")                        doc["relays"]["inValve"]  = true;
    else if (cmd == "IN CLOSE")                       doc["relays"]["inValve"]  = false;
    else if (cmd == "OUT OPEN")                       doc["relays"]["outValve"] = true;
    else if (cmd == "OUT CLOSE")                      doc["relays"]["outValve"] = false;
    else if (cmd == "PUMP ON")                        doc["relays"]["pump"]     = true;
    else if (cmd == "PUMP OFF")                       doc["relays"]["pump"]     = false;
    else if (cmd == "AUX ON")                         doc["relays"]["aux"]      = true;
    else if (cmd == "AUX OFF")                        doc["relays"]["aux"]      = false;
    else {
      Serial.println("Commands: AUTO | MANUAL | STOP ALL | RESET | IN/OUT OPEN/CLOSE | PUMP/AUX ON/OFF | STATUS | SCAN");
      return;
    }
    applyIncomingCommandJson(doc.as<JsonVariantConst>());
  }
}

// =====================================================================
// 11. CORE 1 TASK: DETERMINISTIC SENSING, SAFETY, NVS & FSM
// =====================================================================
void TaskControlCore1(void* pvParameters) {
  uint32_t lastSensorMs = 0;
  uint32_t lastFlowMs   = 0;
  uint32_t lastOledMs   = 0;

  for (;;) {
    uint32_t loopStartUs = micros();
    uint32_t now         = millis();

    // --- A. AJ-SR04T ULTRASONIC READ (Every 150 ms, pulseIn OUTSIDE mutex) ---
    if (now - lastSensorMs >= SENSOR_INTERVAL_MS) {
      lastSensorMs = now;
      float rawCm = sampleUltrasonicCm();

      xSemaphoreTake(stateMutex, portMAX_DELAY);
      if (rawCm < 0.0f) {
        timeoutStreak++;
        if (timeoutStreak >= MAX_CONSECUTIVE_TIMEOUTS && !sysData.faultActive) {
          sysData.sensorReady = true;
          triggerFaultLocked("ULTRASONIC_TIMEOUT", "No echo from AJ-SR04T sensor");
          pushLog("FAULT: NO ECHO");
        }
      } else {
        timeoutStreak       = 0;
        sysData.sensorReady = true;

        // 5-sample median eliminates single-reading water-ripple glitches
        medianBuf[medianIdx] = rawCm;
        medianIdx = (medianIdx + 1) % MEDIAN_WINDOW;
        if (medianCount < MEDIAN_WINDOW) medianCount++;
        float medCm = computeMedian(medianBuf, medianCount);

        // EMA smoothing (initialized on first valid reading — zero boot spike)
        if (emaDistanceCm < 0.0f) emaDistanceCm = medCm;
        else emaDistanceCm = EMA_ALPHA * medCm + (1.0f - EMA_ALPHA) * emaDistanceCm;

        float usableDepth = fmaxf(1.0f, sysData.cal.tankHeightCm - sysData.cal.blindSpotCm);
        float depthCm     = safeClampFloat(sysData.cal.tankHeightCm - emaDistanceCm, 0.0f, sysData.cal.tankHeightCm);
        float pct         = safeClampFloat((depthCm / usableDepth) * 100.0f, 0.0f, 100.0f);

        sysData.distanceCm   = safeClampFloat(emaDistanceCm, 0.0f, 1000.0f);
        sysData.waterDepthCm = depthCm;
        sysData.levelPercent = pct;
        sysData.volumeLiters = safeClampFloat((pct / 100.0f) * sysData.cal.tankCapacityLiters, 0.0f, 100000.0f);

        // Blind-spot / overflow safety guard
        if (emaDistanceCm < sysData.cal.blindSpotCm) {
          if (!sysData.faultActive) {
            triggerFaultLocked("ULTRASONIC_BLIND_SPOT", "Water entered AJ-SR04T blind zone");
            pushLog("FAULT: BLIND SPOT");
          }
        }
      }
      xSemaphoreGive(stateMutex);
    }

    // --- B. YF-S201 FLOW INTEGRATION (Every 1000 ms) ---
    if (now - lastFlowMs >= FLOW_INTERVAL_MS) {
      uint32_t dtMs = now - lastFlowMs;
      lastFlowMs = now;

      uint32_t pulses = 0;
      portENTER_CRITICAL(&flowMux);
      pulses     = pulseCount;
      pulseCount = 0;
      portEXIT_CRITICAL(&flowMux);

      float litersThisTick = (float)pulses / PULSES_PER_LITRE;
      float lpm            = litersThisTick * (60000.0f / (float)(dtMs == 0 ? 1UL : dtMs));

      // Reset dailyTotalLiters at local midnight once NTP is synced
      struct tm timeinfo;
      bool resetDaily = false;
      if (getLocalTime(&timeinfo, 0)) {
        if (lastDayOfYear != -1 && timeinfo.tm_yday != lastDayOfYear) {
          resetDaily = true;
        }
        lastDayOfYear = timeinfo.tm_yday;
      }

      xSemaphoreTake(stateMutex, portMAX_DELAY);
      sysData.flowRateLpm      = safeClampFloat(lpm, 0.0f, 500.0f);
      sysData.sessionLiters    = safeClampFloat(sysData.sessionLiters + litersThisTick, 0.0f, 100000.0f);
      sysData.dailyTotalLiters = safeClampFloat(
        resetDaily ? litersThisTick : (sysData.dailyTotalLiters + litersThisTick),
        0.0f, 1000000.0f
      );
      sysData.uptimeSec   = now / 1000UL;
      sysData.timestampMs = getEpochMs();
      xSemaphoreGive(stateMutex);
    }

    // --- C. SAFETY INTERLOCKS, AUTOMATION FSM & DEFERRED NVS SAVES ---
    CalibrationConfig calToSave;
    String cmdToSave;
    bool doSaveCal = false;
    bool doSaveCmd = false;

    xSemaphoreTake(stateMutex, portMAX_DELAY);

    // 1. Universal Dry-Run Guard (active in BOTH AUTO & MANUAL)
    if (sysData.relays.pump && !sysData.faultActive) {
      if (sysData.flowRateLpm < DRY_RUN_MIN_LPM) {
        if (!dryRunTimerActive) {
          dryRunTimerActive  = true;
          dryRunLowFlowStart = now;
        } else if (now - dryRunLowFlowStart >= DRY_RUN_TIMEOUT_MS) {
          triggerFaultLocked("DRY_RUN_FAULT", "Pump ON with < 0.2 L/min for > 5s");
          pushLog("FAULT: DRY RUN!");
        }
      } else {
        dryRunTimerActive = false;
      }
    } else {
      dryRunTimerActive = false;
    }

    // 2. Universal Overflow Guard (>= 98% cuts pump & inlet even in MANUAL)
    if (sysData.relays.pump && sysData.levelPercent >= 98.0f && !sysData.faultActive) {
      if (sysData.mode == "MANUAL") {
        triggerFaultLocked("OVERFLOW_RISK", "Tank reached >= 98% while Pump was ON");
        pushLog("FAULT: OVERFLOW!");
      } else {
        sysData.relays.pump    = false;
        sysData.relays.inValve = false;
        autoPumpLatched        = false;
        writeRelaysToHardware(sysData.relays);
        pushLog("SAFE CUT >= 98%");
        sysData.ackPushRequested = true;
      }
    }

    // 3. AUTO Mode State Machine (runs offline autonomously)
    if (!sysData.faultActive && sysData.mode == "AUTO" && emaDistanceCm > 0.0f) {
      // Outlet valve protection: close <= 15% (critical low), open >= 20%
      if (sysData.levelPercent <= 15.0f)      sysData.relays.outValve = false;
      else if (sysData.levelPercent >= 20.0f) sysData.relays.outValve = true;

      // Full tank 3s debounce check (capped safely at 98% max)
      float effectiveStopPct = fminf(sysData.cal.autoFillStopPct, 98.0f);
      bool stableFull = false;
      if (sysData.levelPercent >= effectiveStopPct) {
        if (!fullTimerActive) {
          fullTimerActive = true;
          fullStableStart = now;
        } else if (now - fullStableStart >= FULL_STABLE_DEBOUNCE_MS) {
          stableFull = true;
        }
      } else {
        fullTimerActive = false;
      }

      if (sysData.levelPercent <= sysData.cal.autoFillStartPct && !autoPumpLatched) {
        autoPumpLatched       = true;
        sysData.sessionLiters = 0.0f;
        dryRunTimerActive     = false;
        pushLog("AUTO: FILL START");
        sysData.ackPushRequested = true;
      } else if (stableFull && autoPumpLatched) {
        autoPumpLatched = false;
        pushLog("AUTO: TANK FULL");
        sysData.ackPushRequested = true;
      }

      sysData.relays.inValve = autoPumpLatched;
      sysData.relays.pump    = autoPumpLatched;
      writeRelaysToHardware(sysData.relays);

      if (autoPumpLatched)                                           sysData.fsmState = "FILLING";
      else if (sysData.levelPercent >= effectiveStopPct)             sysData.fsmState = "FULL";
      else if (sysData.relays.outValve && sysData.flowRateLpm > 0.2f) sysData.fsmState = "DRAINING";
      else                                                           sysData.fsmState = "IDLE";
    } else if (!sysData.faultActive && sysData.mode == "MANUAL") {
      if (sysData.relays.pump)          sysData.fsmState = "FILLING";
      else if (sysData.relays.outValve) sysData.fsmState = "DRAINING";
      else                              sysData.fsmState = "IDLE";
    }

    // Grab deferred NVS writes to execute outside mutex
    if (sysData.nvsCalDirty) {
      calToSave           = sysData.cal;
      sysData.nvsCalDirty = false;
      doSaveCal           = true;
    }
    if (sysData.nvsCmdDirty) {
      cmdToSave           = sysData.lastAppliedCmdId;
      sysData.nvsCmdDirty = false;
      doSaveCmd           = true;
    }

    uint32_t busyUs = micros() - loopStartUs;
    sysData.core1LoadPct = constrain((int)(busyUs / 200UL), 1, 99);
    xSemaphoreGive(stateMutex);

    // Execute flash writes cleanly outside stateMutex
    if (doSaveCal) saveCalibrationToNVS(calToSave);
    if (doSaveCmd) saveLastCmdIdToNVS(cmdToSave);

    // --- D. NON-BLOCKING SERIAL CLI & 10 FPS OLED ---
    pollSerialNonBlocking();
    if (now - lastOledMs >= OLED_INTERVAL_MS) {
      lastOledMs = now;
      renderOLED();
    }

    vTaskDelay(pdMS_TO_TICKS(20));
  }
}

// =====================================================================
// 12. CORE 0 NETWORKING: WEBSOCKET + HARDENED FIRESTORE REST SYNC
// =====================================================================
void onWsEvent(AsyncWebSocket* server, AsyncWebSocketClient* client,
               AwsEventType type, void* arg, uint8_t* data, size_t len) {
  if (type == WS_EVT_CONNECT) {
    bool ready = false;
    if (stateMutex && xSemaphoreTake(stateMutex, pdMS_TO_TICKS(50)) == pdTRUE) {
      ready = sysData.sensorReady;
      xSemaphoreGive(stateMutex);
    }
    if (ready) {
      String snap = buildTelemetryJson(pdMS_TO_TICKS(50));
      if (!snap.isEmpty()) client->text(snap);
    }
  } else if (type == WS_EVT_DATA) {
    AwsFrameInfo* info = (AwsFrameInfo*)arg;
    if (info->final && info->index == 0 && info->len == len && info->opcode == WS_TEXT) {
      JsonDocument doc;
      if (deserializeJson(doc, data, len) == DeserializationError::Ok) {
        String cmdId = doc["cmdId"] | "";
        bool ok = applyIncomingCommandJson(doc.as<JsonVariantConst>(), pdMS_TO_TICKS(50));
        if (cmdId.length() > 0) {
          client->text(buildCommandAckJson(cmdId, ok));
        }
      }
    }
  }
}

#if ENABLE_CLOUD_FIRESTORE
bool cloudConfigValid() {
  return !isPlaceholder(FIREBASE_API_KEY) &&
         !isPlaceholder(FIREBASE_PROJECT_ID) &&
         !isPlaceholder(FIRESTORE_DATABASE_ID) &&
         !isPlaceholder(DEVICE_AUTH_EMAIL) &&
         !isPlaceholder(DEVICE_AUTH_PASSWORD);
}

void invalidateFirebaseToken() {
  fbIdToken      = "";
  fbTokenValidMs = 0;
}

bool refreshFirebaseAuthToken() {
  if (!cloudConfigValid()) return false;
  uint32_t now = millis();
  if (fbIdToken.length() > 0 && (now - fbTokenAcquiredMs) < fbTokenValidMs) {
    return true;
  }
  if (fbAuthFailedOnce && (now - fbLastAuthFailMs) < AUTH_RETRY_BACKOFF_MS) {
    return false;
  }

  WiFiClientSecure client;
  client.setInsecure();
  client.setTimeout(4);
  HTTPClient http;
  String url = String("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=") + FIREBASE_API_KEY;

  if (!http.begin(client, url)) {
    fbAuthFailedOnce = true;
    fbLastAuthFailMs = now;
    return false;
  }
  http.setTimeout(3500);
  http.addHeader("Content-Type", "application/json");

  JsonDocument req;
  req["email"]             = DEVICE_AUTH_EMAIL;
  req["password"]          = DEVICE_AUTH_PASSWORD;
  req["returnSecureToken"] = true;
  String body;
  serializeJson(req, body);

  int code = http.POST(body);
  if (code == 200) {
    JsonDocument res;
    if (deserializeJson(res, http.getString()) == DeserializationError::Ok) {
      fbIdToken         = res["idToken"].as<String>();
      uint32_t expSec   = res["expiresIn"].as<String>().toInt();
      fbTokenAcquiredMs = millis();
      fbTokenValidMs    = (expSec > 300UL ? (expSec - 300UL) : 3000UL) * 1000UL;
      fbAuthFailedOnce  = false;
      http.end();
      client.stop();
      pushLog("FIREBASE AUTH OK");
      return true;
    }
  } else {
    Serial.printf("[AUTH ERR] HTTP %d — check API key, email & password (retrying in 15s).\n", code);
  }
  fbAuthFailedOnce = true;
  fbLastAuthFailMs = millis();
  http.end();
  client.stop();
  return false;
}

// Writes exact 13-key telemetry doc using REQUEST_TIME so updatedAt <= request.time ALWAYS passes
bool pushTelemetryToFirestore() {
  if (!refreshFirebaseAuthToken()) return false;

  xSemaphoreTake(stateMutex, portMAX_DELAY);
  SystemData s = sysData;
  xSemaphoreGive(stateMutex);

  String docPath = String("projects/") + FIREBASE_PROJECT_ID +
                   "/databases/" + FIRESTORE_DATABASE_ID +
                   "/documents/devices/" + DEVICE_ID + "/live/telemetry";

  String commitUrl = String("https://firestore.googleapis.com/v1/projects/") + FIREBASE_PROJECT_ID +
                     "/databases/" + FIRESTORE_DATABASE_ID + "/documents:commit";

  JsonDocument root;
  JsonObject w0  = root["writes"].add<JsonObject>();
  JsonObject upd = w0["update"].to<JsonObject>();
  upd["name"]    = docPath;
  JsonObject f   = upd["fields"].to<JsonObject>();

  f["levelPercent"]["doubleValue"]     = round1(safeClampFloat(s.levelPercent,     0.0f, 100.0f));
  f["distanceCm"]["doubleValue"]       = round1(safeClampFloat(s.distanceCm,       0.0f, 1000.0f));
  f["waterDepthCm"]["doubleValue"]     = round1(safeClampFloat(s.waterDepthCm,     0.0f, 1000.0f));
  f["volumeLiters"]["doubleValue"]     = round1(safeClampFloat(s.volumeLiters,     0.0f, 100000.0f));
  f["flowRateLpm"]["doubleValue"]      = round1(safeClampFloat(s.flowRateLpm,      0.0f, 500.0f));
  f["sessionLiters"]["doubleValue"]    = round1(safeClampFloat(s.sessionLiters,    0.0f, 100000.0f));
  f["dailyTotalLiters"]["doubleValue"] = round1(safeClampFloat(s.dailyTotalLiters, 0.0f, 1000000.0f));
  f["mode"]["stringValue"]             = s.mode;
  f["fsmState"]["stringValue"]         = s.fsmState;

  JsonObject rf = f["relays"]["mapValue"]["fields"].to<JsonObject>();
  rf["inValve"]["booleanValue"]  = s.relays.inValve;
  rf["outValve"]["booleanValue"] = s.relays.outValve;
  rf["pump"]["booleanValue"]     = s.relays.pump;
  rf["aux"]["booleanValue"]      = s.relays.aux;

  JsonObject ff = f["faults"]["mapValue"]["fields"].to<JsonObject>();
  ff["active"]["booleanValue"] = s.faultActive;
  ff["code"]["stringValue"]    = s.faultCode;
  ff["message"]["stringValue"] = s.faultMessage.substring(0, 200);

  JsonObject sf = f["system"]["mapValue"]["fields"].to<JsonObject>();
  sf["rssiDbm"]["integerValue"]      = String(constrain(s.rssiDbm, -120, 0));
  sf["uptimeSec"]["integerValue"]    = String((unsigned long)s.uptimeSec);
  sf["core0LoadPct"]["integerValue"] = String(constrain(s.core0LoadPct, 0, 100));
  sf["core1LoadPct"]["integerValue"] = String(constrain(s.core1LoadPct, 0, 100));
  sf["localIp"]["stringValue"]       = s.localIp.substring(0, 64);
  sf["oledOnline"]["booleanValue"]   = s.oledOnline;
  sf["timestamp"]["integerValue"]    = u64ToString(s.timestampMs);

  JsonObject t0 = w0["updateTransforms"].add<JsonObject>();
  t0["fieldPath"]        = "updatedAt";
  t0["setToServerValue"] = "REQUEST_TIME";

  String payload;
  serializeJson(root, payload);

  WiFiClientSecure client;
  client.setInsecure();
  client.setTimeout(4);
  HTTPClient http;
  if (!http.begin(client, commitUrl)) return false;
  http.setTimeout(3500);
  http.addHeader("Authorization", "Bearer " + fbIdToken);
  http.addHeader("Content-Type", "application/json");
  int code = http.POST(payload);
  http.end();
  client.stop();

  if (code == 401) invalidateFirebaseToken();
  else if (code == 403) Serial.println("[FS 403] Telemetry denied — pair ESP32 Auth UID in App Settings!");
  else if (code == 404) Serial.println("[FS 404] Named DB or project ID not found.");
  return (code == 200);
}

// Patches ONLY ['status', 'updatedAt'] per firestore.rules Action 2
void ackFirestoreCommandStatus(const char* newStatus) {
  if (!refreshFirebaseAuthToken()) return;

  String docPath = String("projects/") + FIREBASE_PROJECT_ID +
                   "/databases/" + FIRESTORE_DATABASE_ID +
                   "/documents/devices/" + DEVICE_ID + "/live/command";

  String commitUrl = String("https://firestore.googleapis.com/v1/projects/") + FIREBASE_PROJECT_ID +
                     "/databases/" + FIRESTORE_DATABASE_ID + "/documents:commit";

  JsonDocument root;
  JsonObject w0  = root["writes"].add<JsonObject>();
  JsonObject upd = w0["update"].to<JsonObject>();
  upd["name"]    = docPath;
  upd["fields"]["status"]["stringValue"] = newStatus;
  w0["updateMask"]["fieldPaths"].add("status");

  JsonObject t0 = w0["updateTransforms"].add<JsonObject>();
  t0["fieldPath"]        = "updatedAt";
  t0["setToServerValue"] = "REQUEST_TIME";

  String payload;
  serializeJson(root, payload);

  WiFiClientSecure client;
  client.setInsecure();
  client.setTimeout(4);
  HTTPClient http;
  if (!http.begin(client, commitUrl)) return;
  http.setTimeout(3500);
  http.addHeader("Authorization", "Bearer " + fbIdToken);
  http.addHeader("Content-Type", "application/json");
  int code = http.POST(payload);
  http.end();
  client.stop();

  if (code == 401) invalidateFirebaseToken();
}

float readFirestoreNumber(JsonVariantConst v) {
  if (!v["doubleValue"].isNull())  return v["doubleValue"].as<float>();
  if (!v["integerValue"].isNull()) return v["integerValue"].as<String>().toFloat();
  return -1.0f;
}

void parseFirestoreCalibrationDoc(const String& raw) {
  JsonDocument fsDoc;
  if (deserializeJson(fsDoc, raw) != DeserializationError::Ok) return;
  JsonObjectConst cf = fsDoc["fields"];
  if (cf.isNull()) return;

  JsonDocument calDoc;
  JsonObject cal = calDoc.to<JsonObject>();
  float v;
  if ((v = readFirestoreNumber(cf["tankHeightCm"])) > 0.0f)       cal["tankHeightCm"]       = v;
  if ((v = readFirestoreNumber(cf["blindSpotCm"])) > 0.0f)        cal["blindSpotCm"]        = v;
  if ((v = readFirestoreNumber(cf["tankCapacityLiters"])) > 0.0f) cal["tankCapacityLiters"] = v;
  if ((v = readFirestoreNumber(cf["autoFillStartPct"])) > 0.0f)   cal["autoFillStartPct"]   = v;
  if ((v = readFirestoreNumber(cf["autoFillStopPct"])) > 0.0f)    cal["autoFillStopPct"]    = v;

  xSemaphoreTake(stateMutex, portMAX_DELAY);
  applyCalibrationObjectLocked(cal);
  xSemaphoreGive(stateMutex);
}

void parseFirestoreCommandDoc(const String& raw) {
  JsonDocument fsDoc;
  if (deserializeJson(fsDoc, raw) != DeserializationError::Ok) return;
  JsonObjectConst f = fsDoc["fields"];
  if (f.isNull()) return;

  // Execute ONLY PENDING commands (never re-run EXECUTED or REJECTED docs)
  if (!f["status"]["stringValue"].is<const char*>()) return;
  String status = f["status"]["stringValue"].as<String>();
  if (status != "PENDING") return;

  JsonDocument cmd;
  if (f["cmdId"]["stringValue"].is<const char*>())   cmd["cmdId"]         = f["cmdId"]["stringValue"].as<const char*>();
  if (f["mode"]["stringValue"].is<const char*>())    cmd["mode"]          = f["mode"]["stringValue"].as<const char*>();
  if (f["emergencyStop"]["booleanValue"].is<bool>()) cmd["emergencyStop"] = f["emergencyStop"]["booleanValue"].as<bool>();
  if (f["resetFault"]["booleanValue"].is<bool>())    cmd["resetFault"]    = f["resetFault"]["booleanValue"].as<bool>();

  JsonObjectConst rf = f["relays"]["mapValue"]["fields"];
  if (!rf.isNull()) {
    if (rf["inValve"]["booleanValue"].is<bool>())  cmd["relays"]["inValve"]  = rf["inValve"]["booleanValue"].as<bool>();
    if (rf["outValve"]["booleanValue"].is<bool>()) cmd["relays"]["outValve"] = rf["outValve"]["booleanValue"].as<bool>();
    if (rf["pump"]["booleanValue"].is<bool>())     cmd["relays"]["pump"]     = rf["pump"]["booleanValue"].as<bool>();
    if (rf["aux"]["booleanValue"].is<bool>())      cmd["relays"]["aux"]      = rf["aux"]["booleanValue"].as<bool>();
  }

  JsonObjectConst cf = f["calibration"]["mapValue"]["fields"];
  if (!cf.isNull()) {
    float v;
    if ((v = readFirestoreNumber(cf["tankHeightCm"])) > 0.0f)       cmd["calibration"]["tankHeightCm"]       = v;
    if ((v = readFirestoreNumber(cf["blindSpotCm"])) > 0.0f)        cmd["calibration"]["blindSpotCm"]        = v;
    if ((v = readFirestoreNumber(cf["tankCapacityLiters"])) > 0.0f) cmd["calibration"]["tankCapacityLiters"] = v;
    if ((v = readFirestoreNumber(cf["autoFillStartPct"])) > 0.0f)   cmd["calibration"]["autoFillStartPct"]   = v;
    if ((v = readFirestoreNumber(cf["autoFillStopPct"])) > 0.0f)    cmd["calibration"]["autoFillStopPct"]    = v;
  }

  bool ok = applyIncomingCommandJson(cmd.as<JsonVariantConst>());
  ackFirestoreCommandStatus(ok ? "EXECUTED" : "REJECTED");
}

void pollFirestoreDoc(const char* leafDoc) {
  if (!refreshFirebaseAuthToken()) return;
  String url = String("https://firestore.googleapis.com/v1/projects/") + FIREBASE_PROJECT_ID +
               "/databases/" + FIRESTORE_DATABASE_ID +
               "/documents/devices/" + DEVICE_ID + "/live/" + leafDoc;

  WiFiClientSecure client;
  client.setInsecure();
  client.setTimeout(4);
  HTTPClient http;
  if (!http.begin(client, url)) return;
  http.setTimeout(3500);
  http.addHeader("Authorization", "Bearer " + fbIdToken);
  int code = http.GET();
  if (code == 200) {
    String body = http.getString();
    http.end();
    client.stop();
    if (strcmp(leafDoc, "command") == 0)           parseFirestoreCommandDoc(body);
    else if (strcmp(leafDoc, "calibration") == 0)  parseFirestoreCalibrationDoc(body);
    return;
  }
  http.end();
  client.stop();
  if (code == 401) invalidateFirebaseToken();
}
#endif

void TaskCommsCore0(void* pvParameters) {
  bool wifiConfigured = !isPlaceholder(WIFI_SSID);
  if (wifiConfigured) {
    WiFi.mode(WIFI_STA);
    WiFi.setAutoReconnect(true);
    WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  } else {
    pushLog("WIFI: OFFLINE MODE");
  }

  bool     serverStarted   = false;
  bool     calBootLoaded   = false;
  uint32_t lastWifiRetryMs = 0;
  uint32_t lastWsPushMs    = 0;
  uint32_t lastCloudPushMs = 0;
  uint32_t lastCmdPollMs   = 0;
  uint32_t bootMs          = millis();

  for (;;) {
    uint32_t startUs = micros();
    uint32_t now     = millis();

    if (wifiConfigured && WiFi.status() != WL_CONNECTED) {
      if (now - lastWifiRetryMs >= WIFI_RETRY_INTERVAL_MS) {
        lastWifiRetryMs = now;
        WiFi.reconnect();
      }
    }

    if (wifiConfigured && WiFi.status() == WL_CONNECTED) {
      if (!serverStarted) {
        configTime(19800, 0, "pool.ntp.org", "time.google.com"); // UTC+5:30 Sri Lanka
        ws.onEvent(onWsEvent);
        webServer.addHandler(&ws);
        webServer.begin();
        serverStarted = true;
        pushLog(("IP " + WiFi.localIP().toString()).c_str());
      }

      xSemaphoreTake(stateMutex, portMAX_DELAY);
      sysData.rssiDbm = constrain(WiFi.RSSI(), -120, 0);
      sysData.localIp = WiFi.localIP().toString();
      bool readyToPush = sysData.sensorReady || (now - bootMs >= 3500UL);
      bool urgentAck   = sysData.ackPushRequested;
      if (urgentAck && readyToPush) sysData.ackPushRequested = false;
      xSemaphoreGive(stateMutex);

      ws.cleanupClients();

      // Local LAN WebSocket telemetry (1 Hz OR immediate on command ACK)
      if (readyToPush && (urgentAck || (now - lastWsPushMs >= WS_PUSH_INTERVAL_MS))) {
        lastWsPushMs = now;
        if (ws.count() > 0) {
          String json = buildTelemetryJson();
          if (!json.isEmpty()) ws.textAll(json);
        }
      }

#if ENABLE_CLOUD_FIRESTORE
      if (cloudConfigValid()) {
        if (!calBootLoaded) {
          pollFirestoreDoc("calibration");
          calBootLoaded = true;
        }
        if (now - lastCmdPollMs >= CLOUD_CMD_POLL_MS) {
          lastCmdPollMs = now;
          pollFirestoreDoc("command");
        }
        if (readyToPush && (urgentAck || (now - lastCloudPushMs >= CLOUD_PUSH_INTERVAL_MS))) {
          lastCloudPushMs = now;
          pushTelemetryToFirestore();
        }
      }
#endif
    }

    uint32_t busyUs = micros() - startUs;
    xSemaphoreTake(stateMutex, portMAX_DELAY);
    sysData.core0LoadPct = constrain((int)(busyUs / 1000UL), 1, 99);
    xSemaphoreGive(stateMutex);

    vTaskDelay(pdMS_TO_TICKS(50));
  }
}

// =====================================================================
// 13. SETUP & IDLE LOOP
// =====================================================================
void setup() {
  Serial.begin(115200);
  delay(500);

  // 1. Safe-Boot Active-LOW Relays FIRST (HIGH before OUTPUT prevents boot click)
  const int relayPins[4] = { IN_VALVE_PIN, OUT_VALVE_PIN, PUMP_PIN, AUX_RELAY_PIN };
  for (int i = 0; i < 4; i++) {
    digitalWrite(relayPins[i], RELAY_OFF);
    pinMode(relayPins[i], OUTPUT);
  }

  // 2. Sensors
  pinMode(TRIG_PIN, OUTPUT);
  digitalWrite(TRIG_PIN, LOW);
  pinMode(ECHO_PIN, INPUT);
  pinMode(FLOW_PIN, INPUT_PULLUP);
  attachInterrupt(digitalPinToInterrupt(FLOW_PIN), onFlowPulse, FALLING);

  // 3. Mutexes & Persistent NVS State Load
  stateMutex = xSemaphoreCreateMutex();
  logMutex   = xSemaphoreCreateMutex();
  loadPersistentStateFromNVS(sysData);

  // 4. Real I2C OLED Hardware Probe (checks 0x3C and 0x3D before init)
  Wire.begin(OLED_SDA, OLED_SCL);
  uint8_t oledAddr = 0;
  const uint8_t probeAddrs[2] = { 0x3C, 0x3D };
  for (int i = 0; i < 2; i++) {
    Wire.beginTransmission(probeAddrs[i]);
    if (Wire.endTransmission() == 0) {
      oledAddr = probeAddrs[i];
      break;
    }
  }

  if (oledAddr != 0 && display.begin(SSD1306_SWITCHCAPVCC, oledAddr)) {
    sysData.oledOnline = true;
    Serial.printf("[OK] OLED detected at 0x%02X\n", (unsigned int)oledAddr);
    display.clearDisplay();
    display.setTextSize(1);
    display.setTextColor(SSD1306_WHITE);
    display.setCursor(0, 0);
    display.println("AquaIntel IoT v13.0");
    display.println("Headless Dual-Core");
    display.display();
  } else {
    sysData.oledOnline = false;
    Serial.println("[WARN] No I2C OLED ACK at 0x3C or 0x3D — running headless.");
  }

  Serial.println("\n=== AquaIntel IoT v13.0 Finalized Dual-Core Ready ===");
  Serial.println("Type SCAN for hardware check, or STATUS for live JSON.");

  // 5. Launch Dual-Core FreeRTOS Tasks (Core 0: 16KB TLS stack, Core 1: 8KB control)
  xTaskCreatePinnedToCore(TaskControlCore1, "Control_C1",  8192, nullptr, 2, nullptr, 1);
  xTaskCreatePinnedToCore(TaskCommsCore0,   "Comms_C0",   16384, nullptr, 1, nullptr, 0);
}

void loop() {
  vTaskDelay(pdMS_TO_TICKS(1000));
}
