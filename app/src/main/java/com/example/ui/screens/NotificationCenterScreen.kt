package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.NotificationEntity
import com.example.notifications.NotificationCategory
import com.example.notifications.NotificationTargetTab
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.categoryAccentColor
import com.example.ui.components.categoryIcon
import com.example.ui.theme.BloodRed
import com.example.ui.theme.BloodRedDark
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlass
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val FILTER_ALL = "ALL"

/**
 * Full-Screen AliExpress-inspired Categorized Notification Center (Obsidian Glassmorphism).
 * - Category filter chips: All, Critical, Water Cycles, System & Sync, Smart Advisor with live unread badges.
 * - Swipe right to mark read, swipe left to delete with Undo snackbar (protects active unacknowledged critical faults).
 * - Tap any card to mark read and deep-link directly to the relevant SCADA tab & fault card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationCenterScreen(
    notifications: List<NotificationEntity>,
    unreadCount: Int,
    onClose: () -> Unit,
    onOpenNotification: (NotificationEntity) -> Unit,
    onMarkRead: (Long) -> Unit,
    onMarkAllRead: () -> Unit,
    onDeleteNotification: (NotificationEntity) -> Unit,
    onRestoreNotification: (NotificationEntity) -> Unit,
    onClearRead: () -> Unit
) {
    BackHandler(onBack = onClose)

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var selectedFilter by remember { mutableStateOf(FILTER_ALL) }

    val unreadByCategory = remember(notifications) {
        notifications.filter { !it.isRead }.groupingBy { it.category }.eachCount()
    }

    val filteredNotifications = remember(notifications, selectedFilter) {
        if (selectedFilter == FILTER_ALL) {
            notifications
        } else {
            notifications.filter { it.category == selectedFilter }
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(OledCanvas)
            .testTag("notification_center_screen"),
        containerColor = OledCanvas,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(OledCanvas)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("notif_center_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to SCADA",
                            tint = TextPrimary
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Notification Center",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (unreadCount > 0) "$unreadCount unread SCADA events" else "All caught up",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (unreadCount > 0) LuminousCyan else TextMuted
                        )
                    }

                    TextButton(
                        onClick = onMarkAllRead,
                        enabled = unreadCount > 0,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("notif_mark_all_read")
                    ) {
                        Text(
                            text = "Mark All",
                            color = if (unreadCount > 0) LuminousCyan else TextMuted,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    TextButton(
                        onClick = onClearRead,
                        enabled = notifications.any { it.isRead },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("notif_clear_read")
                    ) {
                        Text(
                            text = "Clear Read",
                            color = if (notifications.any { it.isRead }) TextSecondary else TextMuted,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // AliExpress-style Category Filter Chips
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "chip_all") {
                        CategoryFilterChip(
                            label = "All",
                            unreadCount = unreadCount,
                            selected = selectedFilter == FILTER_ALL,
                            accent = LuminousCyan,
                            testTagName = "notif_filter_all",
                            onClick = { selectedFilter = FILTER_ALL }
                        )
                    }
                    items(NotificationCategory.entries, key = { it.wireName }) { category ->
                        CategoryFilterChip(
                            label = category.label,
                            unreadCount = unreadByCategory[category.wireName] ?: 0,
                            selected = selectedFilter == category.wireName,
                            accent = categoryAccentColor(category),
                            testTagName = "notif_filter_${category.wireName.lowercase()}",
                            onClick = { selectedFilter = category.wireName }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            if (filteredNotifications.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    GlassmorphicCard(
                        modifier = Modifier.widthIn(max = 460.dp),
                        accentGlow = LuminousCyan
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.NotificationsNone,
                                contentDescription = null,
                                tint = LuminousCyan,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "No Notifications Here",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Live fault alerts, tank fill milestones, failover notices, and smart leak advisories will appear here in real time.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = filteredNotifications,
                        key = { it.id }
                    ) { item ->
                        val isLockedCritical = item.isActiveCritical && !item.isAcknowledged
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { target ->
                                when (target) {
                                    SwipeToDismissBoxValue.StartToEnd -> {
                                        if (!item.isRead) {
                                            onMarkRead(item.id)
                                        }
                                        false
                                    }

                                    SwipeToDismissBoxValue.EndToStart -> {
                                        if (isLockedCritical) {
                                            coroutineScope.launch {
                                                snackbarHostState.showSnackbar(
                                                    message = "Active critical fault protected — mute or reset fault first",
                                                    duration = SnackbarDuration.Short
                                                )
                                            }
                                            false
                                        } else {
                                            onDeleteNotification(item)
                                            coroutineScope.launch {
                                                val res = snackbarHostState.showSnackbar(
                                                    message = "Notification deleted",
                                                    actionLabel = "Undo",
                                                    duration = SnackbarDuration.Short
                                                )
                                                if (res == SnackbarResult.ActionPerformed) {
                                                    onRestoreNotification(item)
                                                }
                                            }
                                            true
                                        }
                                    }

                                    SwipeToDismissBoxValue.Settled -> false
                                }
                            }
                        )

                        SwipeToDismissBox(
                            state = dismissState,
                            backgroundContent = {
                                val direction = dismissState.dismissDirection
                                val bgColor = when (direction) {
                                    SwipeToDismissBoxValue.StartToEnd -> SuccessGreen.copy(alpha = 0.22f)
                                    SwipeToDismissBoxValue.EndToStart -> BloodRed.copy(alpha = 0.25f)
                                    SwipeToDismissBoxValue.Settled -> Color.Transparent
                                }
                                val align = if (direction == SwipeToDismissBoxValue.StartToEnd) {
                                    Alignment.CenterStart
                                } else {
                                    Alignment.CenterEnd
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(bgColor)
                                        .padding(horizontal = 20.dp),
                                    contentAlignment = align
                                ) {
                                    if (direction == SwipeToDismissBoxValue.StartToEnd) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Default.DoneAll, contentDescription = "Mark read", tint = SuccessGreen)
                                            Text("Mark Read", color = SuccessGreen, fontWeight = FontWeight.Bold)
                                        }
                                    } else if (direction == SwipeToDismissBoxValue.EndToStart) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = if (isLockedCritical) "Protected" else "Delete",
                                                color = BloodRed,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = BloodRed)
                                        }
                                    }
                                }
                            },
                            content = {
                                NotificationInboxCard(
                                    item = item,
                                    onClick = { onOpenNotification(item) }
                                )
                            }
                        )
                    }

                    item(key = "notif_bottom_spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterChip(
    label: String,
    unreadCount: Int,
    selected: Boolean,
    accent: Color,
    testTagName: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else ObsidianGlass,
        border = BorderStroke(1.dp, if (selected) accent else GlassBorder),
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clickable(onClick = onClick)
            .testTag(testTagName)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) accent else TextSecondary
            )
            if (unreadCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accent)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = OledCanvas
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationInboxCard(
    item: NotificationEntity,
    onClick: () -> Unit
) {
    val category = remember(item.category) { NotificationCategory.fromWire(item.category) }
    val targetTab = remember(item.targetTab) { NotificationTargetTab.fromWire(item.targetTab) }
    val accent = categoryAccentColor(category)
    val icon = categoryIcon(category)
    val isActiveCritical = item.isActiveCritical && !item.isAcknowledged

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = when {
            isActiveCritical -> BloodRedDark.copy(alpha = 0.36f)
            !item.isRead -> ObsidianGlassStrong
            else -> ObsidianGlass
        },
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isActiveCritical -> BloodRed.copy(alpha = 0.75f)
                !item.isRead -> accent.copy(alpha = 0.42f)
                else -> GlassBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("notif_card_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                if (!item.isRead || isActiveCritical) accent else accent.copy(alpha = 0.3f),
                                accent.copy(alpha = 0.12f)
                            )
                        )
                    )
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.42f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = category.label,
                        tint = accent,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (!item.isRead) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(accent)
                                )
                            }
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (!item.isRead) FontWeight.Bold else FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formatRelativeTime(item.timestamp),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = item.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (item.telemetrySnapshot.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = OledCanvas.copy(alpha = 0.7f),
                                    border = BorderStroke(1.dp, GlassBorder)
                                ) {
                                    Text(
                                        text = item.telemetrySnapshot,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        color = accent,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (isActiveCritical) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = BloodRed.copy(alpha = 0.22f),
                                    border = BorderStroke(1.dp, BloodRed.copy(alpha = 0.6f))
                                ) {
                                    Text(
                                        text = "ACTIVE FAULT",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = BloodRed,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        val routeHint = when (targetTab) {
                            NotificationTargetTab.CONTROLS -> "Open Controls →"
                            NotificationTargetTab.ANALYTICS -> "Open Analytics →"
                            NotificationTargetTab.SETTINGS -> "Open Settings →"
                            NotificationTargetTab.DASHBOARD -> "Open Live Tank →"
                        }
                        Text(
                            text = routeHint,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accent
                        )
                    }
                }
            }
        }
    }
}

private fun formatRelativeTime(timestampMs: Long): String {
    val diffSec = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 45L -> "Just now"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        diffSec < 86_400L -> "${diffSec / 3600L}h ago"
        diffSec < 172_800L -> "Yesterday"
        else -> SimpleDateFormat("MMM d", Locale.US).format(Date(timestampMs))
    }
}
