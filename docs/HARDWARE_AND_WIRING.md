# Hardware & Wiring Reference — AquaIntel IoT v13.0

This guide documents the complete electrical design, conflict-free **ESP32 DevKit** GPIO allocation, **3.3V pulsed BC547 conductive probe array**, **Star Grounding & inductive protection**, Bill of Materials (BOM), and bench commissioning checklist for AquaIntel IoT v13.0.

> [!CAUTION]
> Review the electrical safety disclosures in [`SECURITY.md`](../SECURITY.md#4-electrical-galvanic--hydraulic-safety-disclosures-12v--33v-hardware) before energizing the 12V 3A power rail. Never introduce mains AC or 12V DC into submerged tank probes.

---

## 1. Conflict-Free ESP32 GPIO Pinout Table

Every pin below was selected to avoid ESP32 strapping conflicts, flash SPI pins (`GPIO 6–11`), and ADC2/Wi-Fi contention while keeping `GPIO 34` available as an optional input-only 5th probe.

| GPIO | Mode | Connected Peripheral | Notes & Electrical Spec |
| :---: | :---: | :--- | :--- |
| **GPIO 26** | `OUTPUT` | Relay CH1 — Inlet Solenoid (`IN`) | Opto-isolated active-LOW/HIGH matched to relay board |
| **GPIO 27** | `OUTPUT` | Relay CH2 — Outlet Solenoid (`OUT`) | Locked OFF automatically in `STATE_CRITICAL_LOW` |
| **GPIO 4** | `OUTPUT` | Relay CH3 — Water Pump (`PUMP`) | Dead-Head interlocked with `GPIO 26` |
| **GPIO 15** | `OUTPUT` | Relay CH4 — Alarm / Buzzer (`ALARM`) | Active during `CRITICAL_LOW`, `DRY_RUN`, `PROBE_WIRING_FAULT` |
| **GPIO 21** | `I2C SDA` | SSD1306 0.96" OLED (128×64) | 3.3V logic I2C (`0x3C`) |
| **GPIO 22** | `I2C SCL` | SSD1306 0.96" OLED (128×64) | 3.3V logic I2C (`0x3C`) |
| **GPIO 13** | `OUTPUT` | Red Status LED | `220 Ω` series resistor — Priority 1 (Fault / Critical Low) |
| **GPIO 19** | `OUTPUT` | Green Status LED | `220 Ω` series resistor — Priority 2 (Full / Idle / Manual) |
| **GPIO 23** | `OUTPUT` | Blue Status LED | `220 Ω` series resistor — Priority 3 (Filling / Throttling) |
| **GPIO 25** | `INPUT` (ISR) | YF-S201 Hall-Effect Flow Meter | `450 pulses/L`; use `10 kΩ / 20 kΩ` divider (5V signal → 3.3V safe) |
| **GPIO 18** | `OUTPUT` | Probe Array Excitation Pulse | Drives common tank probe rail at 3.3V for ~10 ms every 500 ms |
| **GPIO 32** | `INPUT_PULLUP` | Conductive Probe `P1` (**20%**) | BC547 NPN collector (active-LOW when submerged) |
| **GPIO 33** | `INPUT_PULLUP` | Conductive Probe `P2` (**40%**) | BC547 NPN collector (active-LOW when submerged) |
| **GPIO 14** | `INPUT_PULLUP` | Conductive Probe `P3` (**75%**) | BC547 NPN collector (active-LOW when submerged) |
| **GPIO 5** | `INPUT_PULLUP` | Conductive Probe `P4` (**100%**) | BC547 NPN collector (active-LOW when submerged) |
| **GPIO 34** | `INPUT` *(Opt)* | Conductive Probe `P0` (**10%**) | Input-only pin — requires external `10 kΩ` pull-up to `3.3V` |

---

## 2. Why Pulsed 3.3V BC547 Probes Replaced Ultrasonic Sensing

In v12.0, the AJ-SR04T waterproof ultrasonic sensor suffered from a **~20 cm minimum blind zone** (unsuitable for compact tanks), condensation beading on the transducer face, and acoustic scatter from turbulent inlet water splashes.

### Anti-Corrosion Pulsing (~98% Electrolysis Reduction)

Applying continuous DC voltage to submerged metal probes causes rapid anodic oxidation and mineral scaling. AquaIntel v13.0 drives the common bottom reference probe exclusively from **`GPIO 18`** in short duty-cycled bursts:

$$\text{Duty Cycle} = \frac{10\text{ ms ON}}{500\text{ ms Period}} = 2.0\% \implies \mathbf{98\% \text{ Electrolysis Reduction}}$$

### Per-Channel BC547 Transistor Conditioning Circuit (3.3V Logic)

```text
  ESP32 GPIO 18 (3.3V Pulsed) ──[ 1 kΩ ]──> Common Reference Probe (Tank Bottom)
                                                     │
                                              (Water Conductance)
                                                     │
  Level Probe (P1..P4 / Opt P0) ──[ 10 kΩ ]──┐       ▼
                                             ├──> Base (B) of BC547 NPN
                                 [ 100 kΩ ]  │      │
                                  Pull-Down  │      ├── Collector (C) ──> ESP32 GPIO (32/33/14/5/34)
                                     │       │      │                     (with 10 kΩ pull-up to 3.3V)
                                    GND     GND     └── Emitter (E) ────> Star GND
```

- **Submerged (WET):** Microamp current flows from pulsed `GPIO 18` through water into the `BC547` base → transistor saturates → pulls ESP32 GPIO **LOW** (`!digitalRead(pin) == true`).
- **Exposed (DRY):** `100 kΩ` base pull-down keeps `BC547` cleanly cut off → GPIO reads **HIGH** (`false`).

### Sanitized ESP32 Core 1 Pulsed Probe Scan Snippet (Reference)

```cpp
// Executed on ESP32 Core 1 every 500 ms (~2% duty cycle -> ~98% less electrolysis)
struct ProbeReading {
  bool p0; // Optional GPIO 34 (true if USE_FIVE_PROBES)
  bool p1; // GPIO 32 (20%)
  bool p2; // GPIO 33 (40%)
  bool p3; // GPIO 14 (75%)
  bool p4; // GPIO 5  (100%)
  bool wiringFault;
};

ProbeReading scanConductiveProbes(bool useFiveProbes) {
  digitalWrite(18, HIGH);            // Energize common tank rail at 3.3V
  vTaskDelay(pdMS_TO_TICKS(10));     // 10 ms settle time for BC547 saturation

  ProbeReading r{};
  r.p0 = useFiveProbes ? (digitalRead(34) == LOW) : false;
  r.p1 = (digitalRead(32) == LOW);
  r.p2 = (digitalRead(33) == LOW);
  r.p3 = (digitalRead(14) == LOW);
  r.p4 = (digitalRead(5)  == LOW);

  digitalWrite(18, LOW);             // De-energize immediately (490 ms OFF)

  // Impossible wet-above-dry anomaly detection -> PROBE_WIRING_FAULT
  bool impossible4 = (r.p4 && (!r.p3 || !r.p2 || !r.p1)) ||
                     (r.p3 && (!r.p2 || !r.p1)) ||
                     (r.p2 && !r.p1);
  bool impossible5 = useFiveProbes && !r.p0 && (r.p1 || r.p2 || r.p3 || r.p4);
  r.wiringFault = impossible4 || impossible5;
  return r;
}
```

---

## 3. Power Distribution, Star Grounding & Inductive Protection

```text
  [12V 3A Certified DC PSU]
     ├── +12V Rail ──┬──> IN Solenoid (+1N4007 Flyback Diode) ──> Relay CH1 COM/NO
     │               ├──> OUT Solenoid (+1N4007 Flyback Diode) ─> Relay CH2 COM/NO
     │               ├──> 12V Water Pump (+1N4007 Flyback Diode)> Relay CH3 COM/NO
     │               └──> LM2596 Buck Converter (Tuned to 5.00V DC)
     │                       │  (+ 470 µF Electrolytic + 100 nF Ceramic Decoupling)
     │                       ├──> Relay Module JD-VCC (JD-VCC/VCC Jumper REMOVED!)
     │                       ├──> ESP32 VIN (5V)
     │                       └──> YF-S201 VCC (5V; Signal stepped down to 3.3V)
     │
     └── 0V Return ──> [ SINGLE STAR GROUND BUS ]
                          ├── LM2596 GND Out
                          ├── ESP32 GND
                          ├── Relay Board GND
                          ├── BC547 Emitters & SSD1306 GND
                          └── 12V Actuator Return Leads
```

**Mandatory Hardware Protections:**
1. **Remove `JD-VCC / VCC` Jumper:** Forces the 4-channel relay coils to pull switching current directly from the decoupled 5.0V LM2596 rail rather than the ESP32's internal 3.3V/5V USB regulator—preventing brownout resets when multiple relays click simultaneously.
2. **1N4007 Flyback Diodes:** Soldered directly across the terminals of the `IN` solenoid, `OUT` solenoid, and `12V` water pump (cathode stripe to `+12V`) to clamp inductive voltage spikes.
3. **Star Grounding:** All high-current 12V returns and low-level sensor grounds terminate at one central Star Ground bus bar, preventing pump switching currents from lifting the ground reference of `GPIO 25` or the `BC547` stages.

---

## 4. Bill of Materials (BOM)

| Qty | Component | Specification | Subsystem |
| :---: | :--- | :--- | :--- |
| 1 | ESP32 DevKit V1 (30/38-pin) | Dual-core Xtensa LX6, Wi-Fi 2.4 GHz | Edge Controller (Core 1 + Core 0) |
| 1 | 4-Channel 5V Opto-Isolated Relay Module | Removable `JD-VCC` jumper, 10A contacts | `IN`, `OUT`, `PUMP`, `ALARM` switching |
| 1 | 12V DC Water Pump | Submersible/inline 12V DC (`<= 1.5A`) | Tank Refill Actuator |
| 2 | 12V DC Solenoid Water Valves | Normally Closed (NC), 1/2" BSP | `IN` Valve (`GPIO 26`) & `OUT` Valve (`GPIO 27`) |
| 1 | YF-S201 Hall-Effect Flow Sensor | 1–30 L/min, `450 pulses/L` | Flow Metering & 60s Dry-Run Detection |
| 1 | 0.96" SSD1306 OLED Display | 128×64, I2C (`0x3C`) | Local Hardware SCADA HUD |
| 4–5 | BC547 NPN Transistors | TO-92, `10 kΩ` base + `100 kΩ` pull-down | Pulsed Conductive Level Probes (`P1–P4`, opt `P0`) |
| 5–6 | Stainless Steel Probe Rods (SS316) | Corrosion-resistant electrodes | Common + `20%`, `40%`, `75%`, `100%` (+ opt `10%`) |
| 1 | LM2596 Step-Down Buck Converter | Adjusted to `5.00V` + `470 µF` & `100 nF` caps | Logic & Relay Coil Rail |
| 1 | 12V 3A Certified DC Power Supply | Double-insulated UL/CE adapter | Main System Power |
| 3 | 1N4007 Rectifier Diodes | 1000V 1A | Inductive Flyback Suppression |
| 3 | 5 mm Status LEDs (Red, Green, Blue) | + `3 × 220 Ω` resistors | Mutually Exclusive Status Indicators |
| 1 | Active 5V / 12V Piezo Buzzer | Driven via Relay CH4 (`GPIO 15`) | Fault & Critical Low Audible Alarm |

---

## 5. Bench Commissioning Checklist (Before Wet Testing)

1. **Dry Power Check:** Disconnect ESP32 and actuators. Adjust the LM2596 potentiometer with a multimeter until output reads exactly **`5.00V ± 0.05V`**.
2. **Jumper & Diode Audit:** Confirm the relay board `JD-VCC / VCC` jumper is **removed**, and verify 1N4007 cathode stripes face `+12V` across the pump and both solenoids.
3. **Probe Logic Bench Test:** Power the ESP32 over USB/5V without 12V connected. Bridge `GPIO 18` to `P1 -> P4` sequentially through a `10 kΩ` test resistor; verify stepped levels (`20% -> 40% -> 75% -> 100%`) and confirm bridging `P4` alone immediately triggers **`PROBE_WIRING_FAULT`** + **Red LED**.
4. **Dead-Head Interlock Test:** Switch Android app to `OVERRIDE ON`, tap `PUMP ON` while `IN` is closed, and confirm rejection on both Android and ESP32 Core 1.
5. **Wet Flow Calibration:** Energize 12V rail, pump exactly 1.0 L into a graduated cylinder, and verify YF-S201 registers `~450 pulses` (`±5%`).
