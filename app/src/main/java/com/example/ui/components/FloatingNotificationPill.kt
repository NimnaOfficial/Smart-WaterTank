package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.notifications.FloatingNotificationBanner
import com.example.notifications.NotificationCategory
import com.example.notifications.NotificationInlineAction
import com.example.ui.theme.BloodRed
import com.example.ui.theme.BloodRedDark
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.ProPurple
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import kotlin.math.roundToInt

/**
 * Dynamic-Island / AliExpress-inspired Floating Obsidian Glass Notification Pill.
 * - Slides down from top safe area with spring physics.
 * - Swipe-up gesture dismisses cleanly.
 * - Glowing left accent bar color-coded by SCADA severity/category.
 * - 1-tap inline action chip (View, Mute, Stop Pump, Reset) + tap body to deep-link.
 */
@Composable
fun FloatingNotificationPill(
    banner: FloatingNotificationBanner?,
    onTapBanner: (FloatingNotificationBanner) -> Unit,
    onInlineAction: (FloatingNotificationBanner) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var dragOffsetY by remember(banner?.id) { mutableFloatStateOf(0f) }
    val animatedDragY by animateFloatAsState(
        targetValue = dragOffsetY,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "floatingPillDrag"
    )

    AnimatedVisibility(
        visible = banner != null,
        enter = slideInVertically(
            initialOffsetY = { -it - 40 },
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { -it - 40 }) + fadeOut(),
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        val current = banner ?: return@AnimatedVisibility
        val accent = categoryAccentColor(current.category)
        val icon = categoryIcon(current.category)
        val cardBg = if (current.sticky) {
            BloodRedDark.copy(alpha = 0.94f)
        } else {
            ObsidianGlassStrong.copy(alpha = 0.95f)
        }

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cardBg,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (current.sticky) BloodRed.copy(alpha = 0.85f) else accent.copy(alpha = 0.55f)
                ),
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .offset { IntOffset(0, animatedDragY.roundToInt().coerceAtMost(12)) }
                    .shadow(
                        elevation = 16.dp,
                        shape = RoundedCornerShape(20.dp),
                        ambientColor = accent,
                        spotColor = accent
                    )
                    .pointerInput(current.id) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragOffsetY < -52f) {
                                    onDismiss()
                                }
                                dragOffsetY = 0f
                            },
                            onDragCancel = { dragOffsetY = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                dragOffsetY = (dragOffsetY + dragAmount).coerceIn(-160f, 16f)
                            }
                        )
                    }
                    .clickable { onTapBanner(current) }
                    .testTag("floating_notification_pill")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    // Glowing left severity bar
                    Box(
                        modifier = Modifier
                            .width(5.dp)
                            .fillMaxHeight()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(accent, accent.copy(alpha = 0.45f))
                                )
                            )
                    )

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Category icon orb
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.18f))
                                .border(1.dp, accent.copy(alpha = 0.5f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = current.category.label,
                                tint = if (current.sticky) Color.White else accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = current.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (current.sticky) Color.White else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (current.telemetrySnapshot.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = OledCanvas.copy(alpha = 0.55f),
                                        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
                                    ) {
                                        Text(
                                            text = current.telemetrySnapshot,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.sp,
                                            color = if (current.sticky) Color.White else accent,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = current.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (current.sticky) Color.White.copy(alpha = 0.9f) else TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        // Inline 1-tap action chip
                        val actionBg = when (current.inlineAction) {
                            NotificationInlineAction.STOP_PUMP,
                            NotificationInlineAction.RESET_FAULT -> Color.White
                            else -> accent.copy(alpha = 0.2f)
                        }
                        val actionFg = when (current.inlineAction) {
                            NotificationInlineAction.STOP_PUMP,
                            NotificationInlineAction.RESET_FAULT -> BloodRedDark
                            else -> if (current.sticky) Color.White else accent
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = actionBg,
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clickable { onInlineAction(current) }
                                .testTag("floating_pill_action")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = current.inlineAction.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = actionFg
                                )
                            }
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("floating_pill_dismiss")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss notification",
                                tint = if (current.sticky) Color.White.copy(alpha = 0.8f) else TextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun categoryAccentColor(category: NotificationCategory): Color = when (category) {
    NotificationCategory.CRITICAL -> BloodRed
    NotificationCategory.WATER_CYCLES -> LuminousCyan
    NotificationCategory.SYSTEM_SYNC -> ProPurple
    NotificationCategory.SMART_ADVISOR -> WarningAmber
}

internal fun categoryIcon(category: NotificationCategory): ImageVector = when (category) {
    NotificationCategory.CRITICAL -> Icons.Default.Warning
    NotificationCategory.WATER_CYCLES -> Icons.Default.WaterDrop
    NotificationCategory.SYSTEM_SYNC -> Icons.Default.Sync
    NotificationCategory.SMART_ADVISOR -> Icons.Default.AutoAwesome
}
