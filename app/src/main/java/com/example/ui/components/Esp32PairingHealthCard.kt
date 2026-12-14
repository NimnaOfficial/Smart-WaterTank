package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.ActiveLinkSource
import com.example.data.models.FaultCode
import com.example.data.models.ScadaSafetyEngine
import com.example.data.models.TransportMode
import com.example.ui.theme.BloodRed
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.ObsidianGlassSubtle
import com.example.ui.theme.ProPurple
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.DashboardUiState

/**
 * Compact Obsidian Glass diagnostic card verifying live ESP32 v13.0 pairing,
 * OLED online/headless state, AJ-SR04T echo health, Dual-Core loads, and
 * auto-discovered Local LAN IP switching.
 */
@Composable
fun Esp32PairingHealthCard(
    uiState: DashboardUiState,
    onSwitchToLan: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tel = uiState.telemetry
    val sys = tel.system
    val cfg = uiState.appConfig
    val pairing = uiState.pairingDiagnostics
    val isOnline = !uiState.watchdog.isOffline

    val liveReportedIp = sys.localIp.trim()
    val hasValidLiveIp = ScadaSafetyEngine.isValidEsp32LocalIp(liveReportedIp)
    val effectiveIp = if (hasValidLiveIp) liveReportedIp else cfg.serverIp.trim()
    val hasActionableIp = ScadaSafetyEngine.isValidEsp32LocalIp(effectiveIp) || effectiveIp.isNotBlank()

    val (statusLabel, statusTint) = when {
        uiState.cloudAuthRequired -> "SIGN IN NEEDED" to WarningAmber
        cfg.transportMode == TransportMode.FIREBASE_CLOUD &&
            pairing.deviceRegistered &&
            !pairing.esp32UidAuthorized -> "UID NOT PAIRED" to WarningAmber
        isOnline -> "PAIRED & LIVE" to SuccessGreen
        else -> "WAITING ESP32" to WarningAmber
    }

    val timingHint = when {
        cfg.transportMode == TransportMode.SIMULATOR -> "Bench Simulator · Instant ACK"
        cfg.transportMode == TransportMode.LOCAL_WEBSOCKET ||
            uiState.systemMetrics.activeLink == ActiveLinkSource.LOCAL_LAN ->
            "LAN 3.5s ACK · 10s Watchdog"
        else -> "Cloud 6.5s ACK · 15s Watchdog"
    }

    val (pairingText, pairingTint) = when {
        cfg.transportMode == TransportMode.SIMULATOR -> "Bench Sim" to WarningAmber
        cfg.transportMode == TransportMode.LOCAL_WEBSOCKET -> "Direct LAN" to ProPurple
        uiState.cloudAuthRequired -> "Auth Needed" to WarningAmber
        pairing.esp32UidAuthorized -> "UID Paired (${pairing.authorizedCount})" to SuccessGreen
        pairing.deviceRegistered -> "UID Pending" to WarningAmber
        else -> "Syncing..." to TextSecondary
    }

    val (oledText, oledTint) = when {
        !isOnline && sys.uptimeSec == 0L -> "Unknown" to TextMuted
        sys.oledOnline -> "OLED Online" to SuccessGreen
        else -> "Headless Mode" to LuminousCyan
    }

    val activeFault = uiState.activeFault
    val (echoText, echoTint) = when {
        activeFault.active && activeFault.code == FaultCode.ULTRASONIC_TIMEOUT ->
            "Echo Timeout" to BloodRed
        activeFault.active && activeFault.code == FaultCode.ULTRASONIC_BLIND_SPOT ->
            "Blind Zone (<${ScadaSafetyEngine.formatCalibrationNumber(uiState.calibration.blindSpotCm)}cm)" to BloodRed
        tel.distanceCm > 0f ->
            "${"%.1f".format(tel.distanceCm)} cm OK" to LuminousCyan
        else -> "Awaiting Echo" to TextMuted
    }

    val coresText = "C0 ${sys.core0LoadPct}% · C1 ${sys.core1LoadPct}%"
    val coresTint = if (sys.core0LoadPct > 85 || sys.core1LoadPct > 85) WarningAmber else ProPurple

    GlassmorphicCard(
        accentGlow = statusTint,
        modifier = modifier.testTag("esp32_pairing_health_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ESP32 PAIRING & HARDWARE HEALTH",
                    style = MaterialTheme.typography.labelLarge,
                    color = LuminousCyan,
                    letterSpacing = 0.7.sp
                )
                Text(
                    text = timingHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = statusTint.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, statusTint.copy(alpha = 0.5f)),
                modifier = Modifier.testTag("pairing_status_badge")
            ) {
                Text(
                    text = statusLabel,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusTint,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DiagnosticPill(
                icon = Icons.Default.VerifiedUser,
                label = "FIRESTORE UID",
                value = pairingText,
                accent = pairingTint,
                modifier = Modifier.weight(1f)
            )
            DiagnosticPill(
                icon = Icons.Default.Tv,
                label = "I2C DISPLAY",
                value = oledText,
                accent = oledTint,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DiagnosticPill(
                icon = Icons.Default.Sensors,
                label = "AJ-SR04T ECHO",
                value = echoText,
                accent = echoTint,
                modifier = Modifier.weight(1f)
            )
            DiagnosticPill(
                icon = Icons.Default.Memory,
                label = "DUAL-CORE · ${sys.rssiDbm} dBm",
                value = coresText,
                accent = coresTint,
                modifier = Modifier.weight(1f)
            )
        }

        if (!pairing.lastError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = BloodRed.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, BloodRed.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Warning, contentDescription = "Pairing warning", tint = BloodRed, modifier = Modifier.size(14.dp))
                    Text(
                        text = pairing.lastError,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ObsidianGlassStrong,
            border = BorderStroke(1.dp, GlassBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Wifi,
                        contentDescription = "ESP32 LAN IP",
                        tint = ProPurple,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = if (hasValidLiveIp) "AUTO-DISCOVERED LAN IP" else "SAVED ESP32 LAN IP",
                            fontSize = 9.sp,
                            color = TextMuted,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = effectiveIp.ifBlank { "Not discovered yet" },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { onSwitchToLan(effectiveIp) },
                    enabled = hasActionableIp,
                    border = BorderStroke(1.dp, ProPurple.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("pairing_switch_lan_button")
                ) {
                    Text(
                        text = if (cfg.transportMode == TransportMode.LOCAL_WEBSOCKET) "Reconnect" else "Use LAN",
                        color = ProPurple,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticPill(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = ObsidianGlassSubtle,
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontSize = 9.sp,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = value,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
