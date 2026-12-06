package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.auth.CloudAuthUser
import com.example.data.models.ProbeStates
import com.example.data.models.QaScenario
import com.example.data.models.TelemetryData
import com.example.data.models.TransportMode
import com.example.data.preferences.AppConfig
import com.example.network.ConnectionState
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.OledPillFill
import com.example.ui.theme.OledSoftFill
import com.example.ui.theme.OledTileLocked
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber

/**
 * 3.0 Pure-Black Borderless Settings Sheet:
 * - True #000000 sheet background with open whitespace section separation
 * - Zero card boxes, zero outlines, zero dividers
 * - Soft borderless filled text fields and full-pill interactive controls
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsModal(
    isOpen: Boolean,
    config: AppConfig,
    connectionState: ConnectionState,
    latencyMs: Long,
    telemetry: TelemetryData,
    authUser: CloudAuthUser,
    isAuthLoading: Boolean,
    isLoopbackRunning: Boolean,
    isSimulatedOffline: Boolean,
    onDismiss: () -> Unit,
    onToggleProMode: (Boolean) -> Unit = {},
    onSelectTransportMode: (TransportMode) -> Unit,
    onSaveDeviceId: (String) -> Unit,
    onSaveEsp32AuthUid: (String) -> Unit,
    onRunCloudLoopback: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onSaveServerEndpoint: (ip: String, port: String) -> Unit,
    onToggleFiveProbes: (Boolean) -> Unit,
    onSelectSimulatedSteppedLevel: (Int) -> Unit,
    onTriggerQaScenario: (QaScenario) -> Unit,
    onRestoreSimulatedWifi: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isOpen) return

    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val fieldColors = TextFieldDefaults.colors(
        focusedContainerColor = OledPillFill,
        unfocusedContainerColor = OledSoftFill,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        focusedLabelColor = ElectricCyan,
        unfocusedLabelColor = TextMuted,
        cursorColor = ElectricCyan,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OledCanvas,
        contentColor = TextPrimary,
        scrimColor = Color.Black.copy(alpha = 0.80f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.22f))
        },
        modifier = modifier.testTag("settings_modal")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "AquaIntel IoT v13.0 · Cloud, LAN & Simulator",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn_close_settings")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close Settings", tint = TextSecondary)
                }
            }

            // 0. INTERFACE MODE SECTION (Simple Home vs. Engineer Pro)
            BorderlessSettingsSection(
                title = "INTERFACE VIEW",
                icon = Icons.Default.AccountCircle
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = if (config.isProMode) "Engineer Pro View Active" else "Simple Home View Active",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = if (config.isProMode) {
                                "Shows BC547 probes, GPIO relays, Hall pulses & SSD1306 OLED mirror"
                            } else {
                                "Plain-English status, Smart Advisor & guided 1-tap controls"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = config.isProMode,
                        onCheckedChange = onToggleProMode,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = WarningAmber,
                            checkedTrackColor = WarningAmber.copy(alpha = 0.30f),
                            uncheckedThumbColor = ElectricCyan,
                            uncheckedTrackColor = ElectricCyan.copy(alpha = 0.28f),
                            uncheckedBorderColor = Color.Transparent,
                            checkedBorderColor = Color.Transparent
                        ),
                        modifier = Modifier.testTag("switch_pro_mode")
                    )
                }
            }

            // 1. 3-WAY TRANSPORT & CONNECTION SECTION
            val headerTitle = when (config.transportMode) {
                TransportMode.FIREBASE_CLOUD -> "TRANSPORT · CLOUD FIRESTORE"
                TransportMode.LOCAL_WEBSOCKET -> "TRANSPORT · LOCAL WEBSOCKET"
                TransportMode.SIMULATOR -> "TRANSPORT · v13.0 SIMULATOR"
            }
            val headerIcon = when (config.transportMode) {
                TransportMode.FIREBASE_CLOUD -> Icons.Default.Cloud
                TransportMode.LOCAL_WEBSOCKET -> Icons.Default.Wifi
                TransportMode.SIMULATOR -> Icons.Default.Science
            }

            BorderlessSettingsSection(
                title = headerTitle,
                icon = headerIcon,
                trailingBadge = {
                    val (pillText, pillColor) = when {
                        config.transportMode == TransportMode.SIMULATOR -> "SIM · ${latencyMs}ms" to ElectricCyan
                        connectionState == ConnectionState.AUTH_REQUIRED -> "AUTH REQ" to WarningAmber
                        connectionState == ConnectionState.WAITING_HEARTBEAT -> "WAIT ESP32" to WarningAmber
                        connectionState == ConnectionState.CONNECTED -> "LIVE · ${latencyMs}ms" to SuccessGreen
                        connectionState == ConnectionState.CONNECTING -> "SYNCING" to WarningAmber
                        else -> "OFFLINE" to ErrorRed
                    }
                    Text(
                        text = pillText,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = pillColor,
                        modifier = Modifier
                            .background(pillColor.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                            .testTag("settings_latency_pill")
                    )
                }
            ) {
                // 3-Way Borderless Segmented Transport Pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(OledSoftFill, RoundedCornerShape(999.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TransportMode.entries.forEach { mode ->
                        val selected = config.transportMode == mode
                        val accent = when (mode) {
                            TransportMode.FIREBASE_CLOUD -> AccentBlue
                            TransportMode.LOCAL_WEBSOCKET -> SuccessGreen
                            TransportMode.SIMULATOR -> ElectricCyan
                        }
                        Button(
                            onClick = { onSelectTransportMode(mode) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .testTag("transport_mode_${mode.name.lowercase()}"),
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selected) accent.copy(alpha = 0.22f) else Color.Transparent,
                                contentColor = if (selected) accent else TextSecondary
                            )
                        ) {
                            Text(
                                text = mode.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                when (config.transportMode) {
                    TransportMode.FIREBASE_CLOUD -> {
                        // Borderless Google Auth Status Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(OledSoftFill, RoundedCornerShape(18.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = "Google Account",
                                tint = if (authUser.isSignedIn) SuccessGreen else WarningAmber,
                                modifier = Modifier.size(28.dp)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (authUser.isSignedIn) {
                                        authUser.email.ifBlank { "Google Operator Signed In" }
                                    } else {
                                        "Not Signed In (Required for Cloud)"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontSize = 12.sp,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (authUser.isSignedIn) {
                                        "UID: ${authUser.uid.take(14)}... · Owner"
                                    } else {
                                        "Local LAN & Simulator work without login"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = TextMuted
                                )
                            }
                            if (authUser.isSignedIn) {
                                Button(
                                    onClick = onGoogleSignOut,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("btn_google_signout"),
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ErrorRed.copy(alpha = 0.18f),
                                        contentColor = ErrorRed
                                    )
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Out", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                Button(
                                    onClick = onGoogleSignIn,
                                    enabled = !isAuthLoading,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("btn_settings_google_signin"),
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentBlue,
                                        contentColor = Color.White
                                    )
                                ) {
                                    if (isAuthLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                    } else {
                                        Icon(Icons.AutoMirrored.Filled.Login, contentDescription = "Sign In", modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Sign In", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        var deviceIdText by remember(config.deviceId) { mutableStateOf(config.deviceId) }
                        var esp32UidText by remember(config.esp32AuthUid) { mutableStateOf(config.esp32AuthUid) }
                        val loopbackInteraction = remember { MutableInteractionSource() }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextField(
                                value = deviceIdText,
                                onValueChange = { deviceIdText = it },
                                label = { Text("Device ID") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("input_device_id"),
                                colors = fieldColors
                            )
                            Button(
                                onClick = { onSaveDeviceId(deviceIdText) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag("btn_save_device_id"),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricCyan.copy(alpha = 0.18f),
                                    contentColor = ElectricCyan
                                )
                            ) {
                                Icon(Icons.Default.Save, contentDescription = "Save Device ID", modifier = Modifier.size(18.dp))
                            }
                            Button(
                                onClick = {
                                    val path = "devices/${deviceIdText.trim().ifEmpty { "aquaintel_01" }}/live/telemetry"
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cb?.setPrimaryClip(ClipData.newPlainText("AquaIntel Firestore Path", path))
                                    Toast.makeText(context, "Copied: $path", Toast.LENGTH_SHORT).show()
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag("btn_copy_device_path"),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OledSoftFill,
                                    contentColor = TextPrimary
                                )
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy Firestore Path", modifier = Modifier.size(18.dp))
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextField(
                                value = esp32UidText,
                                onValueChange = { esp32UidText = it },
                                label = { Text("ESP32 Auth UID (Optional)") },
                                placeholder = { Text("Paste ESP32 Firebase Auth UID", fontSize = 11.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("input_esp32_uid"),
                                colors = fieldColors
                            )
                            Button(
                                onClick = { onSaveEsp32AuthUid(esp32UidText) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag("btn_save_esp32_uid"),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SuccessGreen.copy(alpha = 0.18f),
                                    contentColor = SuccessGreen
                                )
                            ) {
                                Icon(Icons.Default.Save, contentDescription = "Authorize ESP32 UID", modifier = Modifier.size(18.dp))
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        // Open Live Cloud Telemetry Diagnostics Row (no boxes)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            CloudDiagnosticCell(
                                label = "SESSION",
                                value = telemetry.bootSessionId.ifBlank { "--" }
                            )
                            CloudDiagnosticCell(
                                label = "ESP32 IP",
                                value = telemetry.deviceIp.ifBlank { "--" }
                            )
                            CloudDiagnosticCell(
                                label = "SEQ #",
                                value = if (telemetry.heartbeatSeq > 0L) "#${telemetry.heartbeatSeq}" else "--"
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Button(
                            onClick = onRunCloudLoopback,
                            enabled = authUser.isSignedIn && !isLoopbackRunning,
                            interactionSource = loopbackInteraction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .tactilePressScale(loopbackInteraction)
                                .testTag("btn_cloud_loopback_test"),
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentBlue.copy(alpha = 0.22f),
                                contentColor = ElectricCyan,
                                disabledContainerColor = OledTileLocked,
                                disabledContentColor = TextMuted
                            )
                        ) {
                            if (isLoopbackRunning) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ElectricCyan)
                                Spacer(Modifier.width(8.dp))
                                Text("Writing Cloud Loopback...", style = MaterialTheme.typography.labelLarge)
                            } else {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Cloud Loopback Test", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Write Test Telemetry (Cloud Loopback)", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    TransportMode.LOCAL_WEBSOCKET -> {
                        var ipText by remember(config.serverIp) { mutableStateOf(config.serverIp) }
                        var portText by remember(config.serverPort) { mutableStateOf(config.serverPort.toString()) }
                        val saveInteraction = remember { MutableInteractionSource() }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TextField(
                                value = ipText,
                                onValueChange = { ipText = it },
                                label = { Text("Server IP / Host") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(2f)
                                    .testTag("input_server_ip"),
                                colors = fieldColors
                            )

                            TextField(
                                value = portText,
                                onValueChange = { input ->
                                    if (input.all { it.isDigit() } && input.length <= 5) {
                                        portText = input
                                    }
                                },
                                label = { Text("Port") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("input_server_port"),
                                colors = fieldColors
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Button(
                            onClick = { onSaveServerEndpoint(ipText, portText) },
                            interactionSource = saveInteraction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .tactilePressScale(saveInteraction)
                                .testTag("btn_save_endpoint"),
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SuccessGreen.copy(alpha = 0.20f),
                                contentColor = SuccessGreen
                            )
                        ) {
                            Icon(Icons.Default.Save, contentDescription = "Save Endpoint", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Save LAN Endpoint & Connect", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    TransportMode.SIMULATOR -> {
                        Text(
                            text = "Offline Dual-Core FreeRTOS 8-State FSM Simulator active (no login or Wi-Fi required). Use the QA Test Deck below to exercise every state and interlock.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            // 2. HARDWARE PROFILE SECTION (4-Probe vs 5-Probe P0)
            BorderlessSettingsSection(
                title = "HARDWARE PROFILE · BC547 ARRAY",
                icon = Icons.Default.Memory
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Optional 5th Probe (P0 · GPIO 34 · 10%)",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = if (config.useFiveProbes) {
                                "5-CH active: P0(10%) · P1(20%) · P2(40%) · P3(75%) · P4(100%)"
                            } else {
                                "Standard 4-CH: P1(20%) · P2(40%) · P3(75%) · P4(100%)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = config.useFiveProbes,
                        onCheckedChange = onToggleFiveProbes,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ElectricCyan,
                            checkedTrackColor = ElectricCyan.copy(alpha = 0.30f),
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = OledPillFill,
                            uncheckedBorderColor = Color.Transparent,
                            checkedBorderColor = Color.Transparent
                        ),
                        modifier = Modifier.testTag("switch_five_probes")
                    )
                }
            }

            // 3. v13.0 QA TEST DECK & SIMULATOR SECTION
            BorderlessSettingsSection(
                title = "v13.0 QA TEST DECK & SIMULATOR",
                icon = Icons.Default.Science
            ) {
                if (config.transportMode != TransportMode.SIMULATOR) {
                    Button(
                        onClick = { onSelectTransportMode(TransportMode.SIMULATOR) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_enter_simulator_deck"),
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan.copy(alpha = 0.18f),
                            contentColor = ElectricCyan
                        )
                    ) {
                        Icon(Icons.Default.Science, contentDescription = "Open Simulator", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Switch to v13.0 Simulator (10 QA Scenarios)", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Text(
                        text = "DISCRETE BC547 STEPPED LEVEL",
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 10.sp,
                        letterSpacing = 1.sp,
                        color = TextSecondary
                    )
                    Text(
                        text = "During Probe Fault, select any valid stepped level to repair probes, then tap RESET on Dashboard.",
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(10.dp))

                    val steps = ProbeStates.steppedLevels(config.useFiveProbes)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        steps.forEach { step ->
                            val isSelected = telemetry.levelPercent == step
                            Button(
                                onClick = { onSelectSimulatedSteppedLevel(step) },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("sim_step_$step"),
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSelected) ElectricCyan.copy(alpha = 0.22f) else OledSoftFill,
                                    contentColor = if (isSelected) ElectricCyan else TextSecondary
                                )
                            ) {
                                Text(
                                    text = "$step%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    Text(
                        text = "10 QA SCENARIOS (ALL 8 FSM STATES)",
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 10.sp,
                        letterSpacing = 1.sp,
                        color = WarningAmber
                    )
                    Spacer(Modifier.height(10.dp))

                    val scenarioRows = remember { QaScenario.entries.chunked(2) }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        scenarioRows.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { scenario ->
                                    QaScenarioChip(
                                        scenario = scenario,
                                        onClick = {
                                            onTriggerQaScenario(scenario)
                                            onDismiss()
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }

                        if (isSimulatedOffline) {
                            Button(
                                onClick = {
                                    onRestoreSimulatedWifi()
                                    onDismiss()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_restore_sim_wifi"),
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SuccessGreen.copy(alpha = 0.20f),
                                    contentColor = SuccessGreen
                                )
                            ) {
                                Text(
                                    text = "Restore Simulated Wi-Fi Heartbeat",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }

            // 4. SYSTEM SPECIFICATION FOOTER
            BorderlessSettingsSection(
                title = "SYSTEM SPECIFICATION",
                icon = Icons.Default.Info
            ) {
                Text(
                    text = "AquaIntel IoT v13.0 SCADA Controller",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Cloud Firestore IoT Bridge (5s Heartbeat / 12s Watchdog) · Local WebSocket LAN Backup · Dual-Core ESP32 FreeRTOS · Pulsed BC547 Conductive Probes (GPIO 18/32/33/14/5 + optional 34) · YF-S201 Flow Meter (450 P/L).",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CloudDiagnosticCell(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            color = TextMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun QaScenarioChip(
    scenario: QaScenario,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val accent = when (scenario) {
        QaScenario.DRY_RUN_FAULT,
        QaScenario.PROBE_WIRING_FAULT,
        QaScenario.CRITICAL_LOW -> ErrorRed
        QaScenario.WIFI_DROP,
        QaScenario.THROTTLING_APPROACH,
        QaScenario.DRY_RUN_COUNTDOWN,
        QaScenario.MANUAL_DEAD_HEAD_TEST -> WarningAmber
        QaScenario.FULL_STABILITY -> SuccessGreen
        QaScenario.NORMAL_FILL -> AccentBlue
        QaScenario.BOOT_INIT -> ElectricCyan
    }

    Button(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 56.dp)
            .tactilePressScale(interactionSource)
            .testTag("qa_${scenario.name.lowercase()}"),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = accent.copy(alpha = 0.12f),
            contentColor = accent
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = scenario.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 11.sp,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = scenario.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 9.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Run ${scenario.label}",
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * 3.0 Pure-Black Borderless Settings Section:
 * Zero card frame, zero outline, zero divider — crisp eyebrow header + open content directly on #000000.
 */
@Composable
private fun BorderlessSettingsSection(
    title: String,
    icon: ImageVector,
    trailingBadge: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = ElectricCyan,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 11.sp,
                    letterSpacing = 1.2.sp,
                    color = TextMuted
                )
            }
            trailingBadge?.invoke()
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}
