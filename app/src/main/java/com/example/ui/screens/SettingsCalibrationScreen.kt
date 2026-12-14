package com.example.ui.screens

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.models.BenchScenario
import com.example.data.models.PendingControlKey
import com.example.data.models.ScadaSafetyEngine
import com.example.data.models.TankCalibration
import com.example.data.models.TransportMode
import com.example.data.preferences.NotificationPreferences
import com.example.network.AquaWebSocketClient
import com.example.ui.components.CloudSignInPanel
import com.example.ui.components.Esp32PairingHealthCard
import com.example.ui.components.GlassmorphicCard
import com.example.ui.theme.BloodRed
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ObsidianGlassStrong
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.ProPurple
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.DashboardUiState

@Composable
fun SettingsCalibrationScreen(
    uiState: DashboardUiState,
    onSaveCalibration: (TankCalibration) -> Unit,
    onSelectTransportMode: (TransportMode) -> Unit,
    onSaveDeviceId: (String) -> Unit,
    onSaveEsp32AuthUid: (String) -> Unit,
    onRunCloudLoopback: () -> Unit,
    authError: String?,
    authInfoMessage: String?,
    onEmailSignIn: (String, String) -> Unit,
    onForgotPassword: (String) -> Unit,
    onClearAuthFeedback: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onSaveServerEndpoint: (String, Int) -> Unit,
    onUpdateAuxLabel: (String) -> Unit,
    onUpdateAlarmPrefs: (Boolean, Boolean) -> Unit,
    onUpdateAutoFailover: (Boolean) -> Unit,
    onUpdateNotificationPrefs: (NotificationPreferences) -> Unit,
    onToggleAlwaysOnMonitor: (Boolean) -> Unit,
    onSimCriticalDryRunNotif: () -> Unit,
    onSimLiveFillProgress: () -> Unit,
    onSimFailoverPill: () -> Unit,
    onSimSmartLeakAdvisor: () -> Unit,
    onTriggerBenchScenario: (BenchScenario) -> Unit,
    onSwitchToLan: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cfg = uiState.appConfig
    val cal = uiState.calibration
    val notifPrefs = cfg.notifications

    fun checkNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    var hasNotificationPermission by remember { mutableStateOf(checkNotificationPermission()) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    // Re-check permission whenever user returns from Android App Notification Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationPermission = checkNotificationPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Calibration draft fields (preserving decimals like 68.5 while stripping trailing .0)
    var heightDraft by remember(cal.tankHeightCm) { mutableStateOf(ScadaSafetyEngine.formatCalibrationNumber(cal.tankHeightCm)) }
    var blindSpotDraft by remember(cal.blindSpotCm) { mutableStateOf(ScadaSafetyEngine.formatCalibrationNumber(cal.blindSpotCm)) }
    var capacityDraft by remember(cal.tankCapacityLiters) { mutableStateOf(ScadaSafetyEngine.formatCalibrationNumber(cal.tankCapacityLiters)) }
    var startPctDraft by remember(cal.autoFillStartPct) { mutableStateOf(ScadaSafetyEngine.formatCalibrationNumber(cal.autoFillStartPct)) }
    var stopPctDraft by remember(cal.autoFillStopPct) { mutableStateOf(ScadaSafetyEngine.formatCalibrationNumber(cal.autoFillStopPct)) }

    val draftCalibration = remember(heightDraft, blindSpotDraft, capacityDraft, startPctDraft, stopPctDraft) {
        TankCalibration(
            tankHeightCm = heightDraft.toFloatOrNull() ?: 0f,
            blindSpotCm = blindSpotDraft.toFloatOrNull() ?: 0f,
            tankCapacityLiters = capacityDraft.toFloatOrNull() ?: 0f,
            autoFillStartPct = startPctDraft.toFloatOrNull() ?: 0f,
            autoFillStopPct = stopPctDraft.toFloatOrNull() ?: 0f
        )
    }
    val validationError = remember(draftCalibration) { draftCalibration.validate() }

    // Connection & Aux draft fields
    var deviceIdDraft by remember(cfg.deviceId) { mutableStateOf(cfg.deviceId) }
    var esp32UidDraft by remember(cfg.esp32AuthUid) { mutableStateOf(cfg.esp32AuthUid) }
    var ipDraft by remember(cfg.serverIp) { mutableStateOf(cfg.serverIp) }
    var portDraft by remember(cfg.serverPort) { mutableStateOf(cfg.serverPort.toString()) }
    var auxLabelDraft by remember(cfg.auxRelayLabel) { mutableStateOf(cfg.auxRelayLabel) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OledCanvas),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 0. Live ESP32 Pairing & Hardware Health Diagnostics
            item(key = "settings_pairing_health") {
                Esp32PairingHealthCard(
                    uiState = uiState,
                    onSwitchToLan = onSwitchToLan
                )
            }

            // 1. Tank & AJ-SR04T Ultrasonic Calibration
            item(key = "settings_calibration") {
                val isSyncingCal = uiState.pendingControl == PendingControlKey.CALIBRATION
                GlassmorphicCard(accentGlow = LuminousCyan) {
                    SectionHeader(
                        icon = Icons.Default.Straighten,
                        title = "TANK & AJ-SR04T CALIBRATION",
                        subtitle = "Persisted to Firestore & synced to ESP32 firmware",
                        accent = LuminousCyan
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = heightDraft,
                            onValueChange = { heightDraft = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Tank Height (cm)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("cal_tank_height_input")
                        )
                        OutlinedTextField(
                            value = blindSpotDraft,
                            onValueChange = { blindSpotDraft = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Blind Spot (cm)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("cal_blind_spot_input")
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = capacityDraft,
                        onValueChange = { capacityDraft = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Tank Capacity (Liters)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("cal_capacity_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = startPctDraft,
                            onValueChange = { startPctDraft = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Auto-Fill Start (%)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("cal_start_pct_input")
                        )
                        OutlinedTextField(
                            value = stopPctDraft,
                            onValueChange = { stopPctDraft = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Auto-Fill Stop (%)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("cal_stop_pct_input")
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    if (validationError != null) {
                        Text(
                            text = validationError,
                            style = MaterialTheme.typography.bodySmall,
                            color = BloodRed
                        )
                    } else {
                        Text(
                            text = "Usable water column: ${ScadaSafetyEngine.formatCalibrationNumber(draftCalibration.usableColumnCm)} cm · Blind zone: < ${ScadaSafetyEngine.formatCalibrationNumber(draftCalibration.blindSpotCm)} cm",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { onSaveCalibration(draftCalibration) },
                        enabled = validationError == null && !isSyncingCal,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LuminousCyan,
                            contentColor = OledCanvas
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("save_calibration_button")
                    ) {
                        if (isSyncingCal) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = OledCanvas)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("SYNCING TO ESP32...", fontWeight = FontWeight.Bold)
                        } else {
                            Text("Save & Sync Calibration", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 2. Dual-Transport & Firebase Cloud Sync
            item(key = "settings_cloud_transport") {
                GlassmorphicCard(accentGlow = ProPurple) {
                    SectionHeader(
                        icon = Icons.Default.Cloud,
                        title = "DUAL-TRANSPORT & CLOUD SYNC",
                        subtitle = "Primary Firebase Firestore with automatic Local LAN failover",
                        accent = ProPurple
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TransportMode.entries.forEach { mode ->
                            val selected = cfg.transportMode == mode
                            val tint = when (mode) {
                                TransportMode.FIREBASE_CLOUD -> LuminousCyan
                                TransportMode.LOCAL_WEBSOCKET -> ProPurple
                                TransportMode.SIMULATOR -> WarningAmber
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) tint.copy(alpha = 0.22f) else ObsidianGlassStrong,
                                border = BorderStroke(1.dp, if (selected) tint else GlassBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .clickable { onSelectTransportMode(mode) }
                                    .testTag("transport_mode_${mode.wireName.lowercase()}")
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                    Text(
                                        text = mode.shortLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) tint else TextSecondary
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Auto-failover toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Failover to Local LAN", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Switch to ws://<ip>/ws if Cloud stalls & auto-return on resume",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = cfg.autoFailoverEnabled,
                            onCheckedChange = onUpdateAutoFailover,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = OledCanvas,
                                checkedTrackColor = ProPurple
                            ),
                            modifier = Modifier.testTag("auto_failover_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Cloud Account Sign-In Status (Email & Password or Google)
                    if (uiState.authUser.isSignedIn) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SuccessGreen.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = uiState.authUser.displayName.ifBlank { "Cloud Account Signed In" },
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = uiState.authUser.email.ifBlank { uiState.authUser.uid },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                                OutlinedButton(
                                    onClick = onGoogleSignOut,
                                    border = BorderStroke(1.dp, GlassBorder),
                                    modifier = Modifier.testTag("google_sign_out_button")
                                ) {
                                    Text("Sign Out", color = TextPrimary)
                                }
                            }
                        }
                    } else {
                        CloudSignInPanel(
                            isLoading = uiState.isAuthLoading,
                            authError = authError,
                            infoMessage = authInfoMessage,
                            onEmailSignIn = onEmailSignIn,
                            onForgotPassword = onForgotPassword,
                            onGoogleSignIn = onGoogleSignIn,
                            onClearFeedback = onClearAuthFeedback
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = deviceIdDraft,
                        onValueChange = { deviceIdDraft = it },
                        label = { Text("Firestore Device ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("device_id_input")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = esp32UidDraft,
                        onValueChange = { esp32UidDraft = it },
                        label = { Text("Paired ESP32 Auth UID (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("esp32_uid_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                onSaveDeviceId(deviceIdDraft)
                                onSaveEsp32AuthUid(esp32UidDraft)
                            },
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp).testTag("save_cloud_ids_button")
                        ) {
                            Text("Save IDs", color = TextPrimary)
                        }
                        Button(
                            onClick = onRunCloudLoopback,
                            enabled = uiState.authUser.isSignedIn && !uiState.isLoopbackRunning,
                            colors = ButtonDefaults.buttonColors(containerColor = ProPurple, contentColor = Color.White),
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp).testTag("cloud_loopback_button")
                        ) {
                            if (uiState.isLoopbackRunning) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Text("Loopback Test", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // 3. Local LAN WebSocket Configuration
            item(key = "settings_lan_ws") {
                val previewUrl = remember(ipDraft, portDraft) {
                    AquaWebSocketClient.buildWebSocketUrl(ipDraft, portDraft.toIntOrNull() ?: 80)
                }
                GlassmorphicCard(accentGlow = ProPurple) {
                    SectionHeader(
                        icon = Icons.Default.Wifi,
                        title = "LOCAL LAN WEBSOCKET",
                        subtitle = "Direct zero-latency ESP32 endpoint for offline/LAN operation",
                        accent = ProPurple
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = ipDraft,
                            onValueChange = { ipDraft = it },
                            label = { Text("ESP32 Local IP") },
                            singleLine = true,
                            modifier = Modifier.weight(2f).testTag("lan_ip_input")
                        )
                        OutlinedTextField(
                            value = portDraft,
                            onValueChange = { portDraft = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Port") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("lan_port_input")
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Endpoint: $previewUrl",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = ProPurple
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { onSaveServerEndpoint(ipDraft, portDraft.toIntOrNull() ?: 80) },
                        colors = ButtonDefaults.buttonColors(containerColor = ProPurple, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp).testTag("save_lan_endpoint_button")
                    ) {
                        Text("Save LAN Endpoint", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 4. Headless Mobile Alarm Center & IN4 Custom Label
            item(key = "settings_alarm_aux") {
                GlassmorphicCard(accentGlow = WarningAmber) {
                    SectionHeader(
                        icon = Icons.Default.NotificationsActive,
                        title = "HEADLESS ALARM & AUX RELAY",
                        subtitle = "Mobile app acts as primary visual/audio alarm center (no physical buzzer)",
                        accent = WarningAmber
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Audible Critical Alert Tone", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text("Intermittent alarm pulse on DRY_RUN, BLIND_SPOT, TIMEOUT or OFFLINE", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Switch(
                            checked = cfg.alarmSoundEnabled,
                            onCheckedChange = { onUpdateAlarmPrefs(it, cfg.alarmHapticsEnabled) },
                            colors = SwitchDefaults.colors(checkedThumbColor = OledCanvas, checkedTrackColor = WarningAmber),
                            modifier = Modifier.testTag("alarm_sound_switch")
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Haptic Vibration Pulse", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text("Vibrate phone during active critical alerts until muted", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Switch(
                            checked = cfg.alarmHapticsEnabled,
                            onCheckedChange = { onUpdateAlarmPrefs(cfg.alarmSoundEnabled, it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = OledCanvas, checkedTrackColor = WarningAmber),
                            modifier = Modifier.testTag("alarm_haptics_switch")
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = auxLabelDraft,
                            onValueChange = { if (it.length <= 24) auxLabelDraft = it },
                            label = { Text("IN4 (GPIO 15) Custom Label") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("settings_aux_label_input")
                        )
                        OutlinedButton(
                            onClick = { onUpdateAuxLabel(auxLabelDraft) },
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.heightIn(min = 52.dp).testTag("settings_save_aux_label")
                        ) {
                            Text("Save", color = LuminousCyan, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 5. Real-Time Notifications, Quiet Hours & Always-On Monitor
            item(key = "settings_notifications") {
                GlassmorphicCard(accentGlow = LuminousCyan) {
                    SectionHeader(
                        icon = Icons.Default.Notifications,
                        title = "NOTIFICATIONS & LIVE ALERTS",
                        subtitle = "5-tier Android channels, lockscreen actions & Quiet Hours",
                        accent = LuminousCyan
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    // Android 13+ POST_NOTIFICATIONS Permission Rationale Card
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = BloodRed.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, BloodRed.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Enable Push & Lockscreen Alerts",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "AquaIntel uses Android notifications for headless pump dry-run protection, overflow warnings, and live tank fill progress.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = LuminousCyan,
                                            contentColor = OledCanvas
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 44.dp)
                                            .testTag("request_notif_permission_button")
                                    ) {
                                        Text("Allow Alerts", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            }
                                            runCatching { context.startActivity(intent) }
                                        },
                                        border = BorderStroke(1.dp, GlassBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 44.dp)
                                            .testTag("open_android_notif_settings")
                                    ) {
                                        Text("System Settings", color = TextPrimary)
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "System Permission: Granted",
                                style = MaterialTheme.typography.labelMedium,
                                color = SuccessGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    }
                                    runCatching { context.startActivity(intent) }
                                },
                                border = BorderStroke(1.dp, GlassBorder),
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .testTag("manage_channels_button")
                            ) {
                                Text("Manage Channels", color = TextPrimary, fontSize = 12.sp)
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    NotificationToggleRow(
                        title = "Critical Safety & Pump Faults",
                        subtitle = "Heads-up lockscreen alerts for Dry-Run, Overflow, Blind Spot & Offline",
                        checked = notifPrefs.criticalEnabled,
                        accent = BloodRed,
                        testTagName = "notif_toggle_critical",
                        onCheckedChange = { onUpdateNotificationPrefs(notifPrefs.copy(criticalEnabled = it)) }
                    )
                    NotificationToggleRow(
                        title = "Live Fill / Drain Progress Bar",
                        subtitle = "Silent ongoing tracking bar with volume, L/min flow & ETA",
                        checked = notifPrefs.liveActivityEnabled,
                        accent = LuminousCyan,
                        testTagName = "notif_toggle_live_activity",
                        onCheckedChange = { onUpdateNotificationPrefs(notifPrefs.copy(liveActivityEnabled = it)) }
                    )
                    NotificationToggleRow(
                        title = "Water Level Milestones",
                        subtitle = "Auto-Fill start, Full completion & Low Water (±3% deadband)",
                        checked = notifPrefs.milestonesEnabled,
                        accent = LuminousCyan,
                        testTagName = "notif_toggle_milestones",
                        onCheckedChange = { onUpdateNotificationPrefs(notifPrefs.copy(milestonesEnabled = it)) }
                    )
                    NotificationToggleRow(
                        title = "System & Cloud/LAN Sync",
                        subtitle = "Failover transitions, calibration sync & ACK timeout notices",
                        checked = notifPrefs.systemSyncEnabled,
                        accent = ProPurple,
                        testTagName = "notif_toggle_system_sync",
                        onCheckedChange = { onUpdateNotificationPrefs(notifPrefs.copy(systemSyncEnabled = it)) }
                    )
                    NotificationToggleRow(
                        title = "Smart Leak & Usage Advisor",
                        subtitle = "Zero-valve unexpected flow alerts & daily usage insights",
                        checked = notifPrefs.smartAdvisorEnabled,
                        accent = WarningAmber,
                        testTagName = "notif_toggle_smart_advisor",
                        onCheckedChange = { onUpdateNotificationPrefs(notifPrefs.copy(smartAdvisorEnabled = it)) }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Always-On Background Foreground Service (OFF by default)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianGlassStrong,
                        border = BorderStroke(1.dp, if (notifPrefs.alwaysOnMonitorEnabled) ProPurple.copy(alpha = 0.6f) else GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            NotificationToggleRow(
                                title = "Always-On Real-Time Monitor",
                                subtitle = "Keeps live Firestore/LAN telemetry watcher active while app is minimized (dataSync service)",
                                checked = notifPrefs.alwaysOnMonitorEnabled,
                                accent = ProPurple,
                                testTagName = "notif_toggle_always_on_monitor",
                                onCheckedChange = onToggleAlwaysOnMonitor
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Quiet Hours Schedule
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianGlassStrong,
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            NotificationToggleRow(
                                title = "Quiet Hours Schedule",
                                subtitle = "Silence non-critical alerts between ${notifPrefs.formatMinutes(notifPrefs.quietStartMinutes)} – ${notifPrefs.formatMinutes(notifPrefs.quietEndMinutes)}",
                                checked = notifPrefs.quietHoursEnabled,
                                accent = LuminousCyan,
                                testTagName = "notif_toggle_quiet_hours",
                                onCheckedChange = { onUpdateNotificationPrefs(notifPrefs.copy(quietHoursEnabled = it)) }
                            )

                            if (notifPrefs.quietHoursEnabled) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val h = notifPrefs.quietStartMinutes / 60
                                            val m = notifPrefs.quietStartMinutes % 60
                                            TimePickerDialog(
                                                context,
                                                { _, hour, minute ->
                                                    onUpdateNotificationPrefs(
                                                        notifPrefs.copy(quietStartMinutes = hour * 60 + minute)
                                                    )
                                                },
                                                h,
                                                m,
                                                true
                                            ).show()
                                        },
                                        border = BorderStroke(1.dp, GlassBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 44.dp)
                                            .testTag("quiet_hours_start_picker")
                                    ) {
                                        Icon(Icons.Default.Schedule, contentDescription = null, tint = LuminousCyan, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Start ${notifPrefs.formatMinutes(notifPrefs.quietStartMinutes)}", color = TextPrimary)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            val h = notifPrefs.quietEndMinutes / 60
                                            val m = notifPrefs.quietEndMinutes % 60
                                            TimePickerDialog(
                                                context,
                                                { _, hour, minute ->
                                                    onUpdateNotificationPrefs(
                                                        notifPrefs.copy(quietEndMinutes = hour * 60 + minute)
                                                    )
                                                },
                                                h,
                                                m,
                                                true
                                            ).show()
                                        },
                                        border = BorderStroke(1.dp, GlassBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 44.dp)
                                            .testTag("quiet_hours_end_picker")
                                    ) {
                                        Icon(Icons.Default.Schedule, contentDescription = null, tint = ProPurple, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("End ${notifPrefs.formatMinutes(notifPrefs.quietEndMinutes)}", color = TextPrimary)
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                NotificationToggleRow(
                                    title = "Critical Safety Overrides Quiet Hours",
                                    subtitle = "Always sound Dry-Run, Overflow & Offline safety faults at night",
                                    checked = notifPrefs.criticalOverridesQuietHours,
                                    accent = BloodRed,
                                    testTagName = "notif_toggle_critical_override_quiet",
                                    onCheckedChange = { onUpdateNotificationPrefs(notifPrefs.copy(criticalOverridesQuietHours = it)) }
                                )
                            }
                        }
                    }
                }
            }

            // 6. Interactive Notification Test Lab (Viva & Bench Verification)
            item(key = "settings_notification_lab") {
                GlassmorphicCard(accentGlow = WarningAmber) {
                    SectionHeader(
                        icon = Icons.Default.NotificationsActive,
                        title = "NOTIFICATION TEST LAB",
                        subtitle = "Verify heads-up pills, live progress bar, shade actions & inbox without ESP32",
                        accent = WarningAmber
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NotificationLabButton(
                            title = "Simulate Critical Dry-Run Alert",
                            subtitle = "Sticky Blood-Red pill + heads-up notification with EMERGENCY STOP & MUTE",
                            accent = BloodRed,
                            testTagName = "lab_sim_critical_dry_run",
                            onClick = onSimCriticalDryRunNotif
                        )
                        NotificationLabButton(
                            title = "Simulate Live Fill Progress (0% → 100%)",
                            subtitle = "Animated ongoing determinate progress bar + Tank Reached Full milestone",
                            accent = LuminousCyan,
                            testTagName = "lab_sim_live_fill",
                            onClick = onSimLiveFillProgress
                        )
                        NotificationLabButton(
                            title = "Simulate Cloud → LAN Failover Toast",
                            subtitle = "Purple Obsidian Glass Floating Pill + System & Sync inbox entry",
                            accent = ProPurple,
                            testTagName = "lab_sim_failover_pill",
                            onClick = onSimFailoverPill
                        )
                        NotificationLabButton(
                            title = "Simulate Smart Leak Advisor Insight",
                            subtitle = "Zero-valve unexpected flow warning deep-linking to Analytics",
                            accent = WarningAmber,
                            testTagName = "lab_sim_smart_leak",
                            onClick = onSimSmartLeakAdvisor
                        )
                    }
                }
            }

            // 7. Bench-Test Simulator Mode
            item(key = "settings_bench_simulator") {
                GlassmorphicCard(accentGlow = ProPurple) {
                    SectionHeader(
                        icon = Icons.Default.Science,
                        title = "BENCH-TEST SIMULATOR MODE",
                        subtitle = "Verify wave physics, fault alarms, and safety locks without hardware",
                        accent = ProPurple
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BenchScenario.entries.forEach { scenario ->
                            val isDanger = scenario in listOf(
                                BenchScenario.DRY_RUN_FAULT,
                                BenchScenario.ULTRASONIC_BLIND_SPOT,
                                BenchScenario.ULTRASONIC_TIMEOUT,
                                BenchScenario.OVERFLOW_RISK,
                                BenchScenario.ESP32_OFFLINE
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ObsidianGlassStrong,
                                border = BorderStroke(
                                    1.dp,
                                    if (isDanger) BloodRed.copy(alpha = 0.35f) else GlassBorder
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onTriggerBenchScenario(scenario) }
                                    .testTag("bench_scenario_${scenario.name.lowercase()}")
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(
                                        text = scenario.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDanger) BloodRed else LuminousCyan
                                    )
                                    Text(
                                        text = scenario.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "settings_bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun SectionHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = accent,
                letterSpacing = 0.8.sp
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun NotificationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    testTagName: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OledCanvas,
                checkedTrackColor = accent
            ),
            modifier = Modifier.testTag(testTagName)
        )
    }
}

@Composable
private fun NotificationLabButton(
    title: String,
    subtitle: String,
    accent: Color,
    testTagName: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianGlassStrong,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .testTag(testTagName)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}
