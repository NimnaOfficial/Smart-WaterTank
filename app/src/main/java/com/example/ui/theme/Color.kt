package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// --- Pure Deep Black Canvas & Obsidian Glassmorphism Hierarchy ---
val OledCanvas = Color(0xFF000000)           // Pure #000000 deep black background
val ObsidianGlass = Color(0xB8101622)        // rgba(16, 22, 34, 0.72) primary glass card
val ObsidianGlassStrong = Color(0xD9101622)  // rgba(16, 22, 34, 0.85) elevated controls/nav
val ObsidianGlassSubtle = Color(0x80101622)  // rgba(16, 22, 34, 0.50) nested metric chips
val GlassBorder = Color(0x14FFFFFF)          // rgba(255, 255, 255, 0.08) 1px subtle border
val GlassBorderActive = Color(0x3300D4FF)    // Luminous cyan active focus ring

// --- Primary Water & Cloud Sync Accents (Deep Sea Blue -> Luminous Aqua/Cyan) ---
val DeepSeaBlue = Color(0xFF0A2E52)          // Deep oceanic base gradient
val LuminousCyan = Color(0xFF00D4FF)         // Primary water, active fill & Cloud Sync accent
val ElectricCyan = LuminousCyan              // Alias
val AccentBlue = Color(0xFF0EA5E9)           // Secondary aquatic highlight

// --- Pro Mode, Analytics & Local LAN Accents (Deep Dark Purple) ---
val ProPurpleDark = Color(0xFF6D28D9)        // Deep purple surface accent
val ProPurple = Color(0xFF8B5CF6)            // Luminous purple LAN / Pro / Analytics accent

// --- Critical Faults & Emergency Stop ONLY (Blood Dark Red) ---
val BloodRedDark = Color(0xFF991B1B)         // Deep blood red danger fill
val BloodRed = Color(0xFFEF4444)             // Critical alert / Emergency stop accent
val ErrorRed = BloodRed                      // Alias

// --- Supporting Status Accents ---
val SuccessGreen = Color(0xFF22C55E)         // Healthy / Link OK / Full
val WarningAmber = Color(0xFFF59E0B)         // Syncing / Manual Override / Caution

// --- High-Contrast Typography Tokens ---
val TextPrimary = Color(0xFFF8FAFC)          // Crisp white primary telemetry text
val TextSecondary = Color(0xFF94A3B8)        // Secondary labels & descriptions
val TextMuted = Color(0xFF64748B)            // GPIO pins & technical metadata
