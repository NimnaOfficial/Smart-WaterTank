package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.ActiveLinkSource
import com.example.data.models.FaultStatus
import com.example.data.models.SystemMetrics
import com.example.data.models.VirtualLedStatus
import com.example.data.models.WatchdogState
import com.example.ui.theme.BloodRed
import com.example.ui.theme.BloodRedDark
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlass
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.ProPurple
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Top SCADA Header for the Headless ESP32 Rig:
 * - Virtual Status LED Bar (LINK, ACTIVE/FILL, FAULT) replacing removed hardware LEDs
 * - Live Transport Pill (CLOUD SYNC cyan / LOCAL LAN purple / OFFLINE red) + latency + RSSI
 * - Instant Simple | Pro Mode Switcher
 * - Slide-down Critical Alert Banner with Mute/Acknowledge Alarm & Reset Fault actions
 */
@Composable
fun VirtualLedHeader(
    virtualLeds: VirtualLedStatus,
    metrics: SystemMetrics,
    rssiDbm: Int,
    watchdog: WatchdogState,
    activeFault: FaultStatus,
    isCriticalAlarmActive: Boolean,
    isAlarmMuted: Boolean,
    isProMode: Boolean,
    unreadNotificationCount: Int = 0,
    onOpenNotifications: () -> Unit = {},
    onToggleProMode: (Boolean) -> Unit,
    onMuteAlarm: () -> Unit,
    onResetFault: () -> Unit,
    onReconnect: () -> Unit
) {
    val pillColor = when (metrics.activeLink) {
        ActiveLinkSource.CLOUD_SYNC -> LuminousCyan
        ActiveLinkSource.LOCAL_LAN -> ProPurple
        ActiveLinkSource.SIMULATOR -> ProPurple
        ActiveLinkSource.OFFLINE -> BloodRed
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(OledCanvas)
            .statusBarsPadding()
    ) {
        // Row 1: Brand + Simple/Pro Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(ObsidianGlassStrong)
                    .border(1.dp, LuminousCyan.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.WaterDrop,
                    contentDescription = "AquaIntel",
                    tint = LuminousCyan,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isProMode) "AquaIntel Pro" else "AquaIntel",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "v13.0 · AJ-SR04T SCADA",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = TextMuted
                )
            }

            NotificationBellButton(
                unreadCount = unreadNotificationCount,
                hasCriticalFault = activeFault.active || watchdog.isOffline,
                onClick = onOpenNotifications
            )

            Spacer(modifier = Modifier.width(6.dp))

            SimpleProSwitcher(
                isProMode = isProMode,
                onToggleProMode = onToggleProMode
            )
        }

        // Row 2: Virtual Status LED Bar (LINK | ACTIVE/FILL | FAULT) + Live Connection Pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Virtual Status LEDs
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = ObsidianGlass,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VirtualLedDot(
                        label = "LINK",
                        active = virtualLeds.linkActive,
                        color = if (virtualLeds.isLocalLan) ProPurple else SuccessGreen
                    )
                    VirtualLedDot(
                        label = "FILL",
                        active = virtualLeds.activeFill,
                        color = LuminousCyan
                    )
                    VirtualLedDot(
                        label = "FAULT",
                        active = virtualLeds.faultActive,
                        color = BloodRed
                    )
                }
            }

            // Live Transport Pill + Latency + RSSI
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = pillColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, pillColor.copy(alpha = 0.45f)),
                modifier = Modifier.testTag("transport_status_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = metrics.activeLink.badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = pillColor
                    )
                    if (metrics.activeLink != ActiveLinkSource.OFFLINE) {
                        Text(
                            text = "${metrics.latencyMs}ms · ${rssiDbm}dBm",
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // Slide-Down Critical Alarm & Offline Banner
        AnimatedVisibility(
            visible = isCriticalAlarmActive,
            enter = expandVertically(tween(240)) + fadeIn(tween(220)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(180))
        ) {
            val isOfflineOnly = !activeFault.active && watchdog.isOffline
            val title = if (isOfflineOnly) {
                val ago = if (watchdog.staleSeconds > 0L) "Last seen ${watchdog.staleSeconds}s ago" else "Awaiting heartbeat"
                "Hardware Offline — $ago"
            } else {
                activeFault.code.title
            }
            val body = if (isOfflineOnly) {
                "Last-known readings preserved. Relay controls are locked until ESP32 reconnects."
            } else {
                activeFault.displayMessage()
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("critical_alarm_banner"),
                shape = RoundedCornerShape(16.dp),
                color = BloodRedDark.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, BloodRed)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Critical Alarm",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = body,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.88f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onMuteAlarm,
                            enabled = !isAlarmMuted,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .testTag("mute_alarm_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.NotificationsOff,
                                contentDescription = "Mute Alarm",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isAlarmMuted) "Muted" else "Mute / Ack",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Button(
                            onClick = if (isOfflineOnly) onReconnect else onResetFault,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = BloodRedDark
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .testTag("banner_recovery_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isOfflineOnly) "Reconnect" else "Reset Fault",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VirtualLedDot(label: String, active: Boolean, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .drawBehind {
                    if (active) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(color.copy(alpha = 0.65f), Color.Transparent)
                            ),
                            radius = size.maxDimension * 1.4f
                        )
                    }
                }
                .clip(CircleShape)
                .background(if (active) color else TextMuted.copy(alpha = 0.35f))
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) TextPrimary else TextMuted
        )
    }
}

@Composable
private fun SimpleProSwitcher(
    isProMode: Boolean,
    onToggleProMode: (Boolean) -> Unit
) {
    val simpleBg by animateColorAsState(
        targetValue = if (!isProMode) LuminousCyan.copy(alpha = 0.22f) else Color.Transparent,
        animationSpec = tween(200),
        label = "simpleBg"
    )
    val proBg by animateColorAsState(
        targetValue = if (isProMode) ProPurple.copy(alpha = 0.28f) else Color.Transparent,
        animationSpec = tween(200),
        label = "proBg"
    )

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(ObsidianGlass)
            .border(1.dp, GlassBorder, RoundedCornerShape(999.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(simpleBg)
                .clickable { onToggleProMode(false) }
                .heightIn(min = 34.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("mode_toggle_simple"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Simple",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (!isProMode) FontWeight.Bold else FontWeight.Medium,
                color = if (!isProMode) LuminousCyan else TextSecondary
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(proBg)
                .clickable { onToggleProMode(true) }
                .heightIn(min = 34.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("mode_toggle_pro"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Pro",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isProMode) FontWeight.Bold else FontWeight.Medium,
                color = if (isProMode) ProPurple else TextSecondary
            )
        }
    }
}

@Composable
private fun NotificationBellButton(
    unreadCount: Int,
    hasCriticalFault: Boolean,
    onClick: () -> Unit
) {
    val badgeColor = if (hasCriticalFault) BloodRed else LuminousCyan
    Box(contentAlignment = Alignment.Center) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .testTag("open_notifications_button")
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(ObsidianGlass)
                    .border(
                        width = 1.dp,
                        color = if (unreadCount > 0) badgeColor.copy(alpha = 0.55f) else GlassBorder,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = if (unreadCount > 0) {
                        "Open Notification Center ($unreadCount unread)"
                    } else {
                        "Open Notification Center"
                    },
                    tint = if (unreadCount > 0) badgeColor else TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = unreadCount > 0,
            enter = scaleIn(tween(180)) + fadeIn(tween(180)),
            exit = scaleOut(tween(150)) + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-4).dp, y = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(badgeColor)
                    .border(1.5.dp, OledCanvas, CircleShape)
                    .padding(horizontal = 5.dp, vertical = 1.dp)
                    .testTag("notification_unread_badge"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (hasCriticalFault) Color.White else OledCanvas
                )
            }
        }
    }
}
