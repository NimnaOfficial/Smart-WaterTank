# Hardware & Wiring Reference — AquaIntel IoT v13.0

This guide documents the finalized **ESP32 Dual-Core (FreeRTOS)** electrical design, conflict-free GPIO allocation, **AJ-SR04T waterproof ultrasonic level sensor**, **YF-S201 Hall-effect flow sensor**, **4-Channel Active-LOW opto-isolated relay module**, **Star Grounding & inductive protection**, physical tank calibration, and Arduino IDE flashing checklist for **AquaIntel IoT v13.0**.

> [!CAUTION]
> Review the electrical safety disclosures in [`SECURITY.md`](../SECURITY.md#4-electrical-galvanic--hydraulic-safety-disclosures-12v--33v-hardware) before energizing the 12V 3A power rail. Never apply mains AC or unprotected 5V sensor signals directly to ESP32 3.3V GPIOs.

---

## 1. Finalized Headless ESP32 GPIO Pinout Table

The v13.0 rig is **headless** (all physical status LEDs and the piezo buzzer were removed). Visual telemetry is rendered on the local **SSD1306 0.96" OLED** and synced in real time to the **AquaIntel Android SCADA app** (which handles audible alarms, haptics, and multi-tier push notifications).

Every GPIO below avoids ESP32 boot-strapping faults, flash SPI pins (`GPIO 6–11`), and Wi-Fi/ADC2 contention:

| GPIO | Mode | Connected Peripheral | Electrical & Firmware Notes |
| :---: | :---: | :--- | :--- |
| **GPIO 26** | `OUTPUT` (Active-LOW) | Relay `IN1` — **Inlet Valve** | Safe-boot: driven `HIGH` (OFF) **before** `pinMode(..., OUTPUT)` |
| **GPIO 27** | `OUTPUT` (Active-LOW) | Relay `IN2` — **Outlet Valve** | Safe-boot `HIGH` (OFF); distribution outlet control |
| **GPIO 4** | `OUTPUT` (Active-LOW) | Relay `IN3` — **12V Water Pump** | Dead-Head interlocked with `IN1`, `>= 98%` overflow guard & `> 5s` dry-run lockout |
| **GPIO 15** | `OUTPUT` (Active-LOW) | Relay `IN4` — **Aux / Spare Relay** | Customizable label in Android Pro Mode; safe-boot `HIGH` (OFF) |
| **GPIO 18** | `OUTPUT` | AJ-SR04T Ultrasonic **`TRIG`** | `10 µs` trigger burst on Core 1 every 250 ms |
| **GPIO 32** | `INPUT` | AJ-SR04T Ultrasonic **`ECHO`** | **Mandatory voltage divider** (`10 kΩ / 20 kΩ` or `1 kΩ / 2 kΩ`) to step 5V ECHO down to 3.3V |
| **GPIO 13** | `INPUT_PULLUP` (ISR) | YF-S201 Hall-Effect Flow Sensor | `RISING` edge ISR (`450 pulses/L` → `pulseHz / 7.5 = L/min`); step 5V pulse down to 3.3V |
| **GPIO 21** | `I2C SDA` | SSD1306 0.96" OLED (128×64) | 3.3V I2C, auto-probed at `0x3C` (fallback `0x3D`), non-blocking if disconnected |
| **GPIO 22** | `I2C SCL` | SSD1306 0.96" OLED (128×64) | 3.3V I2C (`400 kHz` / standard `100 kHz` Wire) |

---

## 2. Physical Tank Geometry & Ultrasonic Calibration

The **AJ-SR04T** waterproof ultrasonic probe has a physical **22 cm minimum blind zone** below the transducer face. The finalized shortened tank rig uses the following factory defaults across **both** the ESP32 firmware (`NVS` defaults) and the Android app (`TankCalibration` & Firestore `live/calibration`):

| Parameter | Default Value | Valid Range | Meaning |
| :--- | :---: | :---: | :--- |
| `tankHeightCm` | **`68.0 cm`** | `25 – 1000 cm` | Vertical distance from AJ-SR04T transducer face to empty tank floor |
| `blindSpotCm` | **`22.0 cm`** | `10 – 100 cm` | Minimum safe air gap above 100% water line (must be `< tankHeightCm`) |
| **Usable Water Column** | **`46.0 cm`** | `tankHeightCm - blindSpotCm` | Effective continuous measurement span (`0%` at `68 cm` → `100%` at `22 cm`) |
| `tankCapacityLiters` | **`500.0 L`** | `10 – 100,000 L` | Tank volume at `100%` usable level |
| `autoFillStartPct` | **`30.0%`** | `5 – 90%` | `AUTO` mode starts fill sequence (opens `IN1`, then starts `IN3` pump) |
| `autoFillStopPct` | **`95.0%`** | `20 – 99%` | `AUTO` mode stops pump (`IN3`) first, then closes `IN1` (must be `> startPct`) |

### Continuous Level Math & Fault Thresholds

$$\text{waterDepthCm} = \text{clamp}(\text{tankHeightCm} - \text{distanceCm},\; 0,\; \text{tankHeightCm})$$

$$\text{levelPercent} = \text{clamp}\!\left(\frac{\text{tankHeightCm} - \text{distanceCm}}{\text{tankHeightCm} - \text{blindSpotCm}} \times 100,\; 0,\; 100\right)$$

- **5-Sample Median + EMA Filtering (Core 1):** Eliminates acoustic splash outliers and surface ripples before computing depth, level percent, and liters.
- **`ULTRASONIC_TIMEOUT`:** Triggered after 5 consecutive `0 cm` / invalid echo reads (`pulseIn` timeout `30,000 µs`). Relays cut off safely.
- **`ULTRASONIC_BLIND_SPOT`:** Triggered immediately when `0 < distanceCm < blindSpotCm` (`< 22 cm`). Pump and inlet valve cut off immediately.
- **`DRY_RUN_FAULT`:** Triggered when Pump (`IN3`) is `ON` and YF-S201 `flowRateLpm < 0.2 L/min` continuously for `> 5 seconds`. Latches `SAFE_LOCK` until operator executes `RESET FAULT`.
- **`OVERFLOW_RISK`:** Blocks turning Pump (`IN3`) ON whenever `levelPercent >= 98%`.

---

## 3. Dual-Core FreeRTOS Architecture

| ESP32 Core | Task | Loop Rate | Responsibilities |
| :---: | :--- | :---: | :--- |
| **Core 1** | `TaskControlCore1` | `4 Hz` (250 ms) | AJ-SR04T median+EMA sampling, YF-S201 flow integration, hardware interlocks, AUTO/MANUAL/SAFE_LOCK FSM, Active-LOW relay actuation, SSD1306 OLED HUD |
| **Core 0** | `TaskNetworkCore0` | `~50 Hz` loop | Wi-Fi auto-reconnect, `AsyncWebServer` (`ws://<localIp>/ws` @ 1 Hz + instant `command_ack`), Firebase Email/Password auth (15s retry backoff + 50 min refresh), Cloud Firestore REST `:commit` (5s keepalive + immediate state-change push) & command polling (1.2s) |

All shared state crosses cores exclusively via FreeRTOS mutex `dataMutex`, and NVS flash calibration writes are deferred to Core 0 only when values actually change.

---

## 4. Power Distribution, Star Grounding & Inductive Protection

```text
  [12V 3A Certified DC PSU]
     ├── +12V Rail ──┬──> IN1 Solenoid (+1N4007 Flyback Diode)  ──> Relay IN1 COM/NO
     │               ├──> IN2 Solenoid (+1N4007 Flyback Diode)  ──> Relay IN2 COM/NO
     │               ├──> 12V Water Pump (+1N4007 Flyback Diode)──> Relay IN3 COM/NO
     │               └──> LM2596 Buck Converter (Tuned to 5.00V DC)
     │                       │  (+ 470 µF Electrolytic + 100 nF Ceramic Decoupling)
     │                       ├──> Relay Module JD-VCC (JD-VCC/VCC Jumper REMOVED!)
     │                       ├──> ESP32 VIN (5V)
     │                       ├──> AJ-SR04T VCC (5V; ECHO stepped down to 3.3V -> GPIO 32)
     │                       └──> YF-S201 VCC (5V; Pulse stepped down to 3.3V -> GPIO 13)
     │
     └── 0V Return ──> [ SINGLE STAR GROUND BUS ]
                          ├── LM2596 GND Out
                          ├── ESP32 GND
                          ├── Relay Board GND
                          ├── AJ-SR04T, YF-S201 & SSD1306 GND
                          └── 12V Actuator Return Leads
```

**Mandatory Hardware Protections:**
1. **Remove `JD-VCC / VCC` Jumper:** Powers relay coils from the decoupled 5.0V LM2596 rail instead of the ESP32 regulator, preventing brownout resets when multiple relays switch.
2. **Active-LOW Safe Boot:** Firmware writes `HIGH` to GPIOs `26, 27, 4, 15` **before** calling `pinMode(..., OUTPUT)` so relays never chatter during reset.
3. **1N4007 Flyback Diodes:** Soldered across `IN1`, `IN2`, and the `12V` pump (cathode stripe to `+12V`) to suppress inductive kickback.
4. **3.3V Signal Level Shifting:** Both `AJ-SR04T ECHO (GPIO 32)` and `YF-S201 Signal (GPIO 13)` must pass through a `10 kΩ / 20 kΩ` resistor divider so 5V outputs never exceed ESP32's 3.3V GPIO maximum.
5. **Star Grounding:** All high-current 12V returns and low-level sensor grounds terminate at one central Star Ground point.

---

## 5. Arduino IDE Firmware Setup & Bench Commissioning

The finalized firmware lives in an Arduino IDE–ready folder:
- Sketch: `firmware/AquaIntel_IoT_v13/AquaIntel_IoT_v13.ino`
- Credentials template: `firmware/AquaIntel_IoT_v13/secrets.h.example`

### Required Arduino Libraries
- `ArduinoJson` (v7.x)
- `ESPAsyncWebServer` + `AsyncTCP`
- `Adafruit GFX Library` + `Adafruit SSD1306`

### Flashing Steps
1. Copy `firmware/AquaIntel_IoT_v13/secrets.h.example` to `firmware/AquaIntel_IoT_v13/secrets.h` (gitignored automatically) and fill in your 4 secrets (`WIFI_SSID`, `WIFI_PASSWORD`, `DEVICE_AUTH_EMAIL`, `DEVICE_AUTH_PASSWORD`).
2. Open `firmware/AquaIntel_IoT_v13/AquaIntel_IoT_v13.ino` in Arduino IDE, select **ESP32 Dev Module**, and flash.
3. Open Serial Monitor at **`115200 baud`**: verify Wi-Fi IP, Firebase Auth UID (`[AUTH] Signed in successfully!`), and first ultrasonic echo distance.
4. Paste the ESP32's Firebase Auth UID into the Android app's **Settings → Firebase Cloud → ESP32 Auth UID** so `firestore.rules` authorizes the device under `devices/aquaintel_01`.
5. **Dry-Run & Interlock Bench Test:** Verify LM2596 output is `5.00V ± 0.05V`, confirm `JD-VCC` jumper is removed, switch to `MANUAL` in the Android app, attempt `PUMP ON` with `IN1` closed (must reject via Dead-Head Guard), then open `IN1` and confirm pump start/stop and `< 22 cm` blind-spot fault cutoff.
