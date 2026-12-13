package com.example.notifications

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicBoolean

enum class NotificationCategory(
    val wireName: String,
    val label: String
) {
    CRITICAL("CRITICAL", "Critical"),
    WATER_CYCLES("WATER_CYCLES", "Water Cycles"),
    SYSTEM_SYNC("SYSTEM_SYNC", "System & Sync"),
    SMART_ADVISOR("SMART_ADVISOR", "Smart Advisor");

    companion object {
        fun fromWire(raw: String?): NotificationCategory {
            if (raw.isNullOrBlank()) return WATER_CYCLES
            return entries.firstOrNull { it.wireName.equals(raw.trim(), ignoreCase = true) }
                ?: WATER_CYCLES
        }
    }
}

enum class NotificationSeverity(val wireName: String) {
    CRITICAL("CRITICAL"),
    HIGH("HIGH"),
    DEFAULT("DEFAULT"),
    INFO("INFO");

    companion object {
        fun fromWire(raw: String?): NotificationSeverity {
            if (raw.isNullOrBlank()) return DEFAULT
            return entries.firstOrNull { it.wireName.equals(raw.trim(), ignoreCase = true) }
                ?: DEFAULT
        }
    }
}

enum class NotificationTargetTab(val route: String) {
    DASHBOARD("DASHBOARD"),
    CONTROLS("CONTROLS"),
    ANALYTICS("ANALYTICS"),
    SETTINGS("SETTINGS");

    companion object {
        fun fromWire(raw: String?): NotificationTargetTab {
            if (raw.isNullOrBlank()) return DASHBOARD
            return entries.firstOrNull { it.route.equals(raw.trim(), ignoreCase = true) }
                ?: DASHBOARD
        }
    }
}

enum class NotificationInlineAction(val label: String) {
    VIEW("View"),
    MUTE_ALARM("Mute"),
    STOP_PUMP("Stop Pump"),
    RESET_FAULT("Reset")
}

@Immutable
data class NotificationEvent(
    val dedupKey: String,
    val title: String,
    val body: String,
    val category: NotificationCategory,
    val severity: NotificationSeverity,
    val telemetrySnapshot: String = "",
    val faultCode: String = "NONE",
    val targetTab: NotificationTargetTab = NotificationTargetTab.DASHBOARD,
    val inlineAction: NotificationInlineAction = NotificationInlineAction.VIEW,
    val timestampMs: Long = System.currentTimeMillis(),
    val isActiveCritical: Boolean = category == NotificationCategory.CRITICAL,
    val suppressShadeSound: Boolean = false
)

@Immutable
data class LiveActivityState(
    val isFilling: Boolean,
    val levelPercent: Int,
    val volumeLiters: Int,
    val flowRateLpm: Float,
    val etaLabel: String?
) {
    val subtext: String
        get() = buildString {
            append("$levelPercent% • $volumeLiters L • ${"%.1f".format(flowRateLpm)} L/min")
            if (!etaLabel.isNullOrBlank()) {
                append(" • $etaLabel")
            }
        }
}

sealed class LiveActivityDecision {
    data object Unchanged : LiveActivityDecision()
    data class ShowOrUpdate(val state: LiveActivityState) : LiveActivityDecision()
    data object Dismiss : LiveActivityDecision()
}

@Immutable
data class FloatingNotificationBanner(
    val id: Long,
    val title: String,
    val body: String,
    val category: NotificationCategory,
    val severity: NotificationSeverity,
    val telemetrySnapshot: String,
    val faultCode: String,
    val targetTab: NotificationTargetTab,
    val inlineAction: NotificationInlineAction,
    val sticky: Boolean,
    val timestampMs: Long
)

enum class ShadeActionType {
    EMERGENCY_STOP,
    MUTE_ALARM,
    RESET_FAULT,
    STOP_FILL
}

/**
 * Lightweight process-wide event bus bridging lockscreen BroadcastReceiver quick actions
 * to the active ViewModel (when alive) plus foreground state tracking for Smart Pill vs Shade delivery.
 */
object AquaNotificationBus {
    private val _shadeActions = MutableSharedFlow<ShadeActionType>(extraBufferCapacity = 8)
    val shadeActions: SharedFlow<ShadeActionType> = _shadeActions.asSharedFlow()

    private val foregroundFlag = AtomicBoolean(false)
    val isAppInForeground: Boolean
        get() = foregroundFlag.get()

    fun setAppForeground(inForeground: Boolean) {
        foregroundFlag.set(inForeground)
    }

    fun emitShadeAction(action: ShadeActionType): Boolean {
        return _shadeActions.tryEmit(action)
    }

    const val EXTRA_TARGET_TAB = "extra_target_tab"
    const val EXTRA_HIGHLIGHT_FAULT = "extra_highlight_fault"
    const val EXTRA_ACTION_TYPE = "extra_action_type"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
}
