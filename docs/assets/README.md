# AquaIntel IoT v13.0 — Visual Assets Drop-In Guide

This folder stores the real Android screenshots and physical ESP32 hardware rig photographs referenced in the root [`README.md`](../../README.md).

Because the Markdown image links in `README.md` are already wired to the exact filenames below, simply save your real captures here and commit them—**no Markdown edits required**.

---

## Required Asset Filenames

| Filename | What to Capture | Recommended Format & Aspect |
| :--- | :--- | :--- |
| `simple-dashboard.png` | **Simple Mode Home** on pure-black OLED canvas showing animated tank level, dynamic aquatic glow, Smart Advisor healthy/filling card, and 1-tap `Safe Top-Up` / `Pause Safely` CTA | PNG · `1080×2400` (9:20 portrait) |
| `pro-scada-dashboard.png` | **Pro SCADA Mode Dashboard** showing `MasterScadaBar`, `HeroTankTelemetryCard`, `ProbeStatusRail` (`P1–P4` or `P0–P4`), `FlowAndOledHudCard` (mirrored SSD1306 lines), and `ManualActuatorGrid` | PNG · `1080×2400` (9:20 portrait) |
| `smart-advisor-fault.png` | **Smart Advisor & Safety Interlock Alert** — trigger Scenario `6` (`DRY_RUN_FAULT`) or Scenario `7` (`PROBE_WIRING_FAULT`) in the v13.0 Simulator to showcase crimson glow, red alert banner, and guided recovery button | PNG · `1080×2400` (9:20 portrait) |
| `trends-analytics.png` | **Analytics & Audit Logs Screen** showing the `ConsumptionChart` (level + flow curves) and Room-backed humanized/raw Activity Log timeline | PNG · `1080×2400` (9:20 portrait) |
| `hardware-rig.jpg` | **Physical ESP32 Hardware Bench Rig** clearly showing the ESP32 DevKit, 4-channel opto-isolated relay module (with `JD-VCC` jumper removed), LM2596 buck converter, BC547 probe array, YF-S201 flow meter, and lit SSD1306 OLED | JPEG · `1920×1080` (16:9 landscape, `< 2 MB`) |

---

## Capture & Viva Presentation Tips

1. **Pure-Black OLED Fidelity:** Capture Android screenshots directly via Android Studio Logcat/Device Manager or `adb exec-out screencap -p > docs/assets/simple-dashboard.png` rather than photographing the phone screen, so the `#000000` background and aquatic glow render crisply.
2. **Privacy Hygiene:** Before capturing `SettingsModal` or `DashboardScreen`, verify no personal email addresses, Firebase Auth UIDs, or private LAN IP details you wish to keep private are exposed (or run the captures in **Simulator** mode).
3. **Hardware Photography:** Shoot the bench rig under diffuse overhead lighting so the SSD1306 OLED two-line readout and the active mutually exclusive status LED (**Red**, **Green**, or **Blue**) remain readable without glare.
