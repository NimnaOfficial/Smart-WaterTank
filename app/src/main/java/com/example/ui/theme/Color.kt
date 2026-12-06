package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// --- OLED Precision Telemetry Surface Hierarchy ---
val OledCanvas = Color(0xFF000000)         // True OLED black canvas
val OledSurfaceL1 = Color(0xFF0E1116)      // Level 1 Card Surface
val OledTileActive = Color(0xFF161B22)     // Level 2 Raised Active Control Tile
val OledTileLocked = Color(0xFF10141A)     // Level 2 Locked / Disabled Tile
val OledBezel = Color(0xFF050A0F)          // SSD1306 OLED HUD inner bezel
val OledHairline = Color(0x14FFFFFF)       // 1.dp hairline border (#FFFFFF @ 8% alpha)
val OledHairlineStrong = Color(0x29FFFFFF) // Subtle elevated divider (#FFFFFF @ 16% alpha)

// --- Strict Industrial Semantic Accents (WCAG AA/AAA on #0E1116 / #000000) ---
val SuccessGreen = Color(0xFF30D158)       // Safe / Full / Green LED
val NeonGreen = Color(0xFF30D158)          // Alias aligned to OLED Precision Green
val AccentBlue = Color(0xFF0A84FF)         // Active Flow / Filling / Blue LED
val ElectricCyan = Color(0xFF32ADE6)       // Telemetry Cyan / Probe Wet
val WarningAmber = Color(0xFFFFD60A)       // Caution / Throttling / Override / Dead-Head
val ErrorRed = Color(0xFFFF453A)           // Critical / Dry-Run / Probe Fault / STOP ALL / Red LED

// --- High-Contrast Typography Tokens (WCAG AA/AAA) ---
val TextPrimary = Color(0xFFF5F7FA)        // Primary display & telemetry text (>17:1)
val TextSecondary = Color(0xFFA0AAB8)      // Secondary captions & labels (>7.5:1)
val TextMuted = Color(0xFF7B8798)          // Metadata & GPIO annotations (>4.8:1)

// --- Semantic Aliases Preserved for Compatibility ---
val CyberDarkBg = OledCanvas
val CyberCardBg = OledSurfaceL1
val CyberBorder = OledHairline
