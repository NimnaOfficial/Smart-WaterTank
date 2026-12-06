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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.ProbeStates
import com.example.data.models.QaScenario
import com.example.data.preferences.AppConfig
import com.example.ui.theme.AccentBlue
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsModal(
    isOpen: Boolean,
    config: AppConfig,
    currentLevelPercent: Int,
    isSimulatedOffline: Boolean,
    onDismiss: () -> Unit,
    onSaveServerEndpoint: (ip: String, port: String) -> Unit,
    onToggleSimulation: (Boolean) -> Unit,
    onToggleFiveProbes: (Boolean) -> Unit,
    onSelectSimulatedSteppedLevel: (Int) -> Unit,
    onTriggerQaScenario: (QaScenario) -> Unit,
    onRestoreSimulatedWifi: () -> Unit,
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
                .background(CyberDarkBg.copy(alpha = 0.97f))
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("settings_modal")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "SETTINGS",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = ElectricCyan,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "AquaIntel IoT v13.0 Configuration",
                            fontSize = 12.sp,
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

                // 1. ESP32 CORE 0 WEBSOCKET ENDPOINT (Configurable Host + Port)
                SettingsSection(title = "ESP32 WEBSOCKET ENDPOINT", icon = Icons.Default.Wifi) {
                    var ipText by remember(config.serverIp) { mutableStateOf(config.serverIp) }
                    var portText by remember(config.serverPort) { mutableStateOf(config.serverPort.toString()) }

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = CyberBorder,
                        focusedLabelColor = ElectricCyan,
                        unfocusedLabelColor = TextMuted,
                        cursorColor = ElectricCyan,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = ipText,
                            onValueChange = { ipText = it },
                            label = { Text("Server IP / Host") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(2f)
                                .testTag("input_server_ip"),
                            colors = fieldColors
                        )

                        OutlinedTextField(
                            value = portText,
                            onValueChange = { input ->
                                if (input.all { it.isDigit() } && input.length <= 5) {
                                    portText = input
                                }
                            },
                            label = { Text("Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("input_server_port"),
                            colors = fieldColors
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Button(
                        onClick = { onSaveServerEndpoint(ipText, portText) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_save_endpoint"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan.copy(alpha = 0.16f),
                            contentColor = ElectricCyan
                        )
                    ) {
                        Icon(Icons.Default.Save, contentDescription = "Save Endpoint", modifier = Modifier.padding(end = 8.dp))
                        Text("Save Endpoint & Connect", fontWeight = FontWeight.Bold)
                    }
                }

                // 2. BC547 CONDUCTIVE PROBE ARRAY CONFIGURATION (4-CH vs Optional 5-CH GPIO 34)
                SettingsSection(title = "BC547 PROBE HARDWARE", icon = Icons.Default.Memory) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Optional 5th Probe (GPIO 34 · 10%)",
                                fontSize = 14.sp,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (config.useFiveProbes) {
                                    "5-channel active: P0(10%) · P1(20%) · P2(40%) · P3(75%) · P4(100%)"
                                } else {
                                    "Standard 4-channel: P1(20%) · P2(40%) · P3(75%) · P4(100%)"
                                },
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                        }
                        Switch(
                            checked = config.useFiveProbes,
                            onCheckedChange = onToggleFiveProbes,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ElectricCyan,
                                checkedTrackColor = ElectricCyan.copy(alpha = 0.3f),
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = CyberBorder
                            ),
                            modifier = Modifier.testTag("switch_five_probes")
                        )
                    }
                }

                // 3. v13.0 8-STATE FSM SIMULATOR & PRE-DEPLOYMENT QA TEST DECK
                SettingsSection(title = "v13.0 FSM SIMULATOR & QA DECK", icon = Icons.Default.Science) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Enable v13.0 Simulator",
                                fontSize = 14.sp,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Simulate Dual-Core ESP32 FSM & stepped probes locally",
                                fontSize = 11.sp,
                                color = TextMuted
                            )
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
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = CyberBorder)
                        Spacer(Modifier.height(14.dp))

                        Text(
                            text = "DISCRETE BC547 PROBE LEVEL (STEPPED)",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            letterSpacing = 0.8.sp
                        )
                        Spacer(Modifier.height(8.dp))

                        val steps = ProbeStates.steppedLevels(config.useFiveProbes)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            steps.forEach { step ->
                                val isSelected = currentLevelPercent == step
                                Button(
                                    onClick = { onSelectSimulatedSteppedLevel(step) },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("sim_step_$step"),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isSelected) ElectricCyan.copy(alpha = 0.25f) else CyberDarkBg,
                                        contentColor = if (isSelected) ElectricCyan else TextSecondary
                                    )
                                ) {
                                    Text("$step%", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        HorizontalDivider(color = CyberBorder)
                        Spacer(Modifier.height(14.dp))

                        Text(
                            text = "PRE-DEPLOYMENT QA SCENARIOS",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = WarningAmber,
                            letterSpacing = 0.8.sp
                        )
                        Spacer(Modifier.height(8.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            QaScenario.entries.forEach { scenario ->
                                val accent = when (scenario) {
                                    QaScenario.DRY_RUN_FAULT, QaScenario.PROBE_WIRING_FAULT, QaScenario.CRITICAL_LOW -> ErrorRed
                                    QaScenario.WIFI_DROP -> WarningAmber
                                    QaScenario.FULL_STABILITY -> NeonGreen
                                    QaScenario.NORMAL_FILL -> AccentBlue
                                }
                                Button(
                                    onClick = {
                                        onTriggerQaScenario(scenario)
                                        onDismiss()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("qa_${scenario.name.lowercase()}"),
                                    shape = RoundedCornerShape(10.dp),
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
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = scenario.label,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = TextPrimary
                                            )
                                            Text(
                                                text = scenario.subtitle,
                                                fontSize = 10.sp,
                                                color = TextSecondary
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "Run ${scenario.label}",
                                            tint = accent,
                                            modifier = Modifier.size(18.dp)
                                        )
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
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NeonGreen.copy(alpha = 0.2f),
                                        contentColor = NeonGreen
                                    )
                                ) {
                                    Text("Restore Simulated Wi-Fi Heartbeat", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // 4. ABOUT AQUAINTEL IoT v13.0
                SettingsSection(title = "SYSTEM SPECIFICATION", icon = Icons.Default.Info) {
                    Text(
                        text = "AquaIntel IoT v13.0 SCADA Controller",
                        fontSize = 14.sp,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Dual-Core ESP32 FreeRTOS • Pulsed BC547 Conductive Probes (GPIO 18/32/33/14/5 + optional 34) • YF-S201 Flow Meter (GPIO 15, 450 pulses/L) • Semantic Active-LOW Relay Control.",
                        fontSize = 11.sp,
                        color = TextMuted
                    )
                }

                Spacer(Modifier.height(24.dp))
            }
        }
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
            Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ElectricCyan, letterSpacing = 1.sp)
        }
        content()
    }
}
