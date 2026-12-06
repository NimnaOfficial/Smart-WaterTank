package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// --- 3.0 Pure-Black Borderless OLED Surface Hierarchy ---
val OledCanvas = Color(0xFF000000)         // True 3.0 pitch-black OLED canvas
val OledSurfaceL1 = Color(0xFF000000)      // Seamless borderless canvas (zero box contrast)
val OledPillFill = Color(0x12FFFFFF)       // Soft borderless pill/button fill (#FFFFFF @ 7%)
val OledSoftFill = Color(0x0DFFFFFF)       // Whisper-light input & chip fill (#FFFFFF @ 5%)
val OledTileActive = Color(0x16FFFFFF)     // Borderless active interactive fill (#FFFFFF @ 9%)
val OledTileLocked = Color(0x08FFFFFF)     // Subtle dimmed inactive/locked fill (#FFFFFF @ 3%)
val OledBezel = Color(0xFF000000)          // Frameless OLED HUD directly on #000000
val OledHairline = Color.Transparent       // Zero borders in 3.0 borderless system
val OledHairlineStrong = Color.Transparent // Zero dividers in 3.0 borderless system

// --- Vivid Industrial Semantic Accents (WCAG AAA on #000000) ---
val SuccessGreen = Color(0xFF30D158)       // Safe / Full / Green LED
val NeonGreen = Color(0xFF30D158)          // Alias aligned to OLED Precision Green
val AccentBlue = Color(0xFF0A84FF)         // Active Flow / Filling / Blue LED
val ElectricCyan = Color(0xFF32ADE6)       // Telemetry Cyan / Probe Wet
val WarningAmber = Color(0xFFFFD60A)       // Caution / Throttling / Override / Dead-Head
val ErrorRed = Color(0xFFFF453A)           // Critical / Dry-Run / Probe Fault / STOP ALL / Red LED

// --- High-Contrast Typography Tokens (WCAG AAA on #000000) ---
val TextPrimary = Color(0xFFF7F9FC)        // Crisp white display & telemetry text (>19:1)
val TextSecondary = Color(0xFFA2AEBE)      // Secondary captions & labels (>8.5:1)
val TextMuted = Color(0xFF7B889A)          // Metadata & GPIO annotations (>5.3:1)

// --- Semantic Aliases Preserved for Compatibility ---
val CyberDarkBg = OledCanvas
val CyberCardBg = OledCanvas
val CyberBorder = Color.Transparent
