package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

/**
 * AquaIntel IoT v13.0 Stepped BC547 Probe Threshold Strip:
 * - <20%: Critical Low (Red LED + Buzzer + OUT valve locked closed)
 * - 40%: Auto-Fill Start Trigger (STATE_FILLING)
 * - 75%: Nominal Healthy Level (Blue LED)
 * - 100%: Tank Full Cutoff (Green LED after 3-second stability check)
 */
@Composable
fun HysteresisBar(
    levelPercent: Int,
    useFiveProbes: Boolean = false,
    fullStabilitySec: Int = 0,
    modifier: Modifier = Modifier
) {
    val clamped = levelPercent.coerceIn(0, 100)
    val markers = if (useFiveProbes) listOf(10, 20, 40, 75, 100) else listOf(20, 40, 75, 100)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("20% CRIT-LOW", fontSize = 10.sp, color = ErrorRed, fontWeight = FontWeight.Bold)
            Text("40% FILL", fontSize = 10.sp, color = AccentBlue, fontWeight = FontWeight.Bold)
            Text("75% NOMINAL", fontSize = 10.sp, color = ElectricCyan, fontWeight = FontWeight.Bold)
            Text("100% 3s-FULL", fontSize = 10.sp, color = SuccessGreen, fontWeight = FontWeight.Bold)
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
        ) {
            val w = size.width
            val h = size.height
            val trackH = 10.dp.toPx()
            val trackTop = (h - trackH) / 2f

            // Background track
            drawRoundRect(
                color = CyberBorder,
                topLeft = Offset(0f, trackTop),
                size = Size(w, trackH),
                cornerRadius = CornerRadius(trackH / 2f)
            )

            // Critical Low Zone (0-20%)
            drawRoundRect(
                color = ErrorRed.copy(alpha = 0.28f),
                topLeft = Offset(0f, trackTop),
                size = Size(w * 0.20f, trackH),
                cornerRadius = CornerRadius(trackH / 2f)
            )

            // Auto-Fill Zone (20-40%)
            drawRect(
                color = AccentBlue.copy(alpha = 0.26f),
                topLeft = Offset(w * 0.20f, trackTop),
                size = Size(w * 0.20f, trackH)
            )

            // Nominal Zone (40-75%)
            drawRect(
                color = ElectricCyan.copy(alpha = 0.22f),
                topLeft = Offset(w * 0.40f, trackTop),
                size = Size(w * 0.35f, trackH)
            )

            // Full Approach Zone (75-100%)
            drawRoundRect(
                color = SuccessGreen.copy(alpha = 0.25f),
                topLeft = Offset(w * 0.75f, trackTop),
                size = Size(w * 0.25f, trackH),
                cornerRadius = CornerRadius(trackH / 2f)
            )

            // Discrete BC547 probe checkpoint notches
            markers.forEach { cp ->
                val x = (w * cp / 100f).coerceIn(4.dp.toPx(), w - 4.dp.toPx())
                val wet = clamped >= cp
                val notchColor = when {
                    cp == 100 && wet -> SuccessGreen
                    cp <= 20 -> ErrorRed
                    cp == 40 -> AccentBlue
                    else -> ElectricCyan
                }
                drawCircle(
                    color = if (wet) notchColor else notchColor.copy(alpha = 0.4f),
                    radius = if (wet) 4.dp.toPx() else 3.dp.toPx(),
                    center = Offset(x, h / 2f)
                )
            }

            // Current active stepped level marker
            val activeX = (w * clamped / 100f).coerceIn(7.dp.toPx(), w - 7.dp.toPx())
            val activeColor = when {
                clamped < 20 -> ErrorRed
                clamped <= 40 -> AccentBlue
                clamped >= 100 -> SuccessGreen
                else -> ElectricCyan
            }
            drawCircle(
                color = activeColor,
                radius = 7.dp.toPx(),
                center = Offset(activeX, h / 2f)
            )
        }

        val statusText = when {
            clamped < 20 -> "Below 20% (P1 dry) — Critical Low: OUT valve locked closed, Red LED + Buzzer"
            clamped <= 40 -> "At/below 40% (P2) — Auto-Fill trigger threshold (STATE_FILLING)"
            clamped >= 100 && fullStabilitySec in 1..2 -> "100% probe wet — running 3s stability check ($fullStabilitySec/3s)"
            clamped >= 100 -> "100% probe stable (P4) — Tank Full cutoff, Green LED active"
            else -> "Nominal reserve (P3 75% band) — Blue LED active"
        }
        Text(
            text = statusText,
            fontSize = 11.sp,
            color = TextSecondary,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}
