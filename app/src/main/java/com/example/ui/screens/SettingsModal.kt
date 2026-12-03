package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.firebase.CloudSyncState
import com.example.data.preferences.AppConfig
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberCardBg
import com.example.ui.theme.CyberDarkBg
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber

@Composable
fun SettingsModal(
    isOpen: Boolean,
    config: AppConfig,
    isSimulatedLeak: Boolean,
    userDisplayName: String? = null,
    userEmail: String? = null,
    cloudSyncState: CloudSyncState = CloudSyncState.Synced,
    isSigningOut: Boolean = false,
    onDismiss: () -> Unit,
    onSaveServerIp: (String) -> Unit,
    onToggleSimulation: (Boolean) -> Unit,
    onToggleSimulatedLeak: (Boolean) -> Unit,
    onSimulateWaterLevel: (Float) -> Unit,
    onSignOut: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = isOpen,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 }
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(CyberDarkBg.copy(alpha = 0.96f))
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("settings_modal")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SETTINGS",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = ElectricCyan,
                        letterSpacing = 1.sp
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_settings")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                Spacer(Modifier.height(20.dp))

                // Account & Firebase Cloud Sync Section
                SettingsSection(
                    title = stringResource(R.string.settings_account_section),
                    icon = Icons.Default.AccountCircle
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = userDisplayName?.takeIf { it.isNotBlank() } ?: "AquaIntel Operator",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!userEmail.isNullOrBlank()) {
                                Text(
                                    text = userEmail,
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        CloudSyncStatusChip(cloudSyncState = cloudSyncState)
                    }

                    if (cloudSyncState is CloudSyncState.Error) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = cloudSyncState.message,
                            fontSize = 12.sp,
                            color = WarningAmber
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Button(
                        onClick = onSignOut,
                        enabled = !isSigningOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_sign_out"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ErrorRed.copy(alpha = 0.14f),
                            contentColor = ErrorRed,
                            disabledContainerColor = ErrorRed.copy(alpha = 0.06f),
                            disabledContentColor = ErrorRed.copy(alpha = 0.5f)
                        )
                    ) {
                        if (isSigningOut) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = ErrorRed,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.settings_signing_out),
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = stringResource(R.string.settings_sign_out),
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            Text(
                                text = stringResource(R.string.settings_sign_out),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                SettingsSection(title = "SERVER CONNECTION", icon = Icons.Default.Wifi) {
                    var ipText by remember(config.serverIp) { mutableStateOf(config.serverIp) }
                    OutlinedTextField(
                        value = ipText,
                        onValueChange = { ipText = it },
                        label = { Text("Server IP Address") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_server_ip"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = CyberBorder,
                            focusedLabelColor = ElectricCyan,
                            unfocusedLabelColor = TextMuted,
                            cursorColor = ElectricCyan,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { onSaveServerIp(ipText) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_save_ip"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan.copy(alpha = 0.15f),
                            contentColor = ElectricCyan
                        )
                    ) {
                        Icon(Icons.Default.Save, contentDescription = "Save", modifier = Modifier.padding(end = 8.dp))
                        Text("Save & Sync IP", fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(20.dp))

                SettingsSection(title = "SIMULATION MODE", icon = Icons.Default.Science) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Simulation", fontSize = 15.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text("Use mock data without hardware", fontSize = 12.sp, color = TextMuted)
                        }
                        Switch(
                            checked = config.simulationMode,
                            onCheckedChange = onToggleSimulation,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = NeonGreen,
                                checkedTrackColor = NeonGreen.copy(alpha = 0.3f),
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = CyberBorder
                            ),
                            modifier = Modifier.testTag("switch_simulation")
                        )
                    }

                    if (config.simulationMode) {
                        Spacer(Modifier.height(16.dp))
                        HorizontalDivider(color = CyberBorder)
                        Spacer(Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Simulate Leak", fontSize = 15.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                Text("Trigger emergency leak overlay", fontSize = 12.sp, color = TextMuted)
                            }
                            Switch(
                                checked = isSimulatedLeak,
                                onCheckedChange = onToggleSimulatedLeak,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ErrorRed,
                                    checkedTrackColor = ErrorRed.copy(alpha = 0.3f),
                                    uncheckedThumbColor = TextMuted,
                                    uncheckedTrackColor = CyberBorder
                                ),
                                modifier = Modifier.testTag("switch_leak")
                            )
                        }

                        Spacer(Modifier.height(16.dp))

                        var sliderValue by remember { mutableFloatStateOf(50f) }
                        Column {
                            Text("Simulate Water Level: ${sliderValue.toInt()}%", fontSize = 15.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Slider(
                                value = sliderValue,
                                onValueChange = { sliderValue = it },
                                onValueChangeFinished = { onSimulateWaterLevel(sliderValue) },
                                valueRange = 0f..100f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("slider_water_level"),
                                colors = SliderDefaults.colors(
                                    thumbColor = ElectricCyan,
                                    activeTrackColor = ElectricCyan,
                                    inactiveTrackColor = CyberBorder
                                )
                            )
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                SettingsSection(title = "ABOUT", icon = Icons.Default.Warning) {
                    Text(text = "AquaIntel v1.0", fontSize = 15.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text(text = "Smart Water Infrastructure Control Center", fontSize = 13.sp, color = TextMuted)
                    Text(
                        text = "Real-time WebSocket telemetry backed by Cloud Firestore sync and offline Room caching.",
                        fontSize = 12.sp,
                        color = TextMuted,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
fun CloudSyncStatusChip(
    cloudSyncState: CloudSyncState,
    modifier: Modifier = Modifier
) {
    val (icon, label, color) = when (cloudSyncState) {
        is CloudSyncState.Synced -> Triple(
            Icons.Default.CloudDone,
            stringResource(R.string.cloud_status_synced),
            NeonGreen
        )
        is CloudSyncState.Loading -> Triple(
            Icons.Default.CloudSync,
            stringResource(R.string.cloud_status_syncing),
            ElectricCyan
        )
        is CloudSyncState.Error -> Triple(
            Icons.Default.CloudOff,
            stringResource(R.string.cloud_status_offline),
            WarningAmber
        )
    }

    Row(
        modifier = modifier
            .background(color.copy(alpha = 0.12f), CircleShape)
            .border(1.dp, color.copy(alpha = 0.4f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = color,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

@Composable
private fun SettingsSection(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CyberCardBg, RoundedCornerShape(16.dp))
            .border(1.dp, CyberBorder, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            Icon(icon, contentDescription = title, tint = ElectricCyan, modifier = Modifier.padding(end = 8.dp))
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = ElectricCyan, letterSpacing = 1.sp)
        }
        content()
    }
}
