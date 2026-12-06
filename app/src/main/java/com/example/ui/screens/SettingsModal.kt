package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.ProbeStates
import com.example.data.models.QaScenario
import com.example.data.preferences.AppConfig
import com.example.network.ConnectionState
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledHairline
import com.example.ui.theme.OledHairlineStrong
import com.example.ui.theme.OledSurfaceL1
import com.example.ui.theme.OledTileActive
import com.example.ui.theme.OledTileLocked
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber

/**
 * Material 3 ModalBottomSheet for Settings & v13.0 QA Test Deck:
 * - Segmented OLED cards: Connection (+ live latency pill), Hardware Profile (4- vs 5-probe),
 *   and compact 2-column v13.0 QA Test Deck (all 10 scenarios) + discrete stepped level selector.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsModal(
    isOpen: Boolean,
    config: AppConfig,
    connectionState: ConnectionState,
    latencyMs: Long,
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
    if (!isOpen) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OledSurfaceL1,
        contentColor = TextPrimary,
        scrimColor = Color.Black.copy(alpha = 0.72f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = OledHairlineStrong)
        },
        modifier = modifier.testTag("settings_modal")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "SCADA SETTINGS",
                        style = MaterialTheme.typography.headlineMedium,
                        color = ElectricCyan
                    )
                    Text(
                        text = "AquaIntel IoT v13.0 · Dual-Core ESP32",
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

            // 1. CONNECTION CARD (+ Live Latency Pill)
            SegmentedSheetCard(
                title = "CONNECTION · ESP32 WEBSOCKET",
                icon = Icons.Default.Wifi,
                trailingBadge = {
                    val (pillText, pillColor) = when {
                        config.simulationMode -> "SIM · ${latencyMs}ms" to ElectricCyan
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
                            .border(1.dp, pillColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("settings_latency_pill")
                    )
                }
            ) {
                var ipText by remember(config.serverIp) { mutableStateOf(config.serverIp) }
                var portText by remember(config.serverPort) { mutableStateOf(config.serverPort.toString()) }
                val saveInteraction = remember { MutableInteractionSource() }

                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ElectricCyan,
                    unfocusedBorderColor = OledHairlineStrong,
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
                        shape = RoundedCornerShape(12.dp),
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
                        shape = RoundedCornerShape(12.dp),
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
                    interactionSource = saveInteraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .tactilePressScale(saveInteraction)
                        .testTag("btn_save_endpoint"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan.copy(alpha = 0.18f),
                        contentColor = ElectricCyan
                    )
                ) {
                    Icon(Icons.Default.Save, contentDescription = "Save Endpoint", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save Endpoint & Connect", style = MaterialTheme.typography.labelLarge)
                }
            }

            // 2. HARDWARE PROFILE CARD (4-Probe vs 5-Probe P0)
            SegmentedSheetCard(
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
                        verticalArrangement = Arrangement.spacedBy(2.dp)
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
                            checkedTrackColor = ElectricCyan.copy(alpha = 0.3f),
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = OledHairlineStrong
                        ),
                        modifier = Modifier.testTag("switch_five_probes")
                    )
                }
            }

            // 3. v13.0 QA TEST DECK & SIMULATOR CARD
            SegmentedSheetCard(
                title = "v13.0 QA TEST DECK & SIMULATOR",
                icon = Icons.Default.Science
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Enable v13.0 FSM Simulator",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Run Dual-Core FreeRTOS 8-State FSM locally without hardware",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = config.simulationMode,
                        onCheckedChange = onToggleSimulation,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SuccessGreen,
                            checkedTrackColor = SuccessGreen.copy(alpha = 0.3f),
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = OledHairlineStrong
                        ),
                        modifier = Modifier.testTag("switch_simulation")
                    )
                }

                if (config.simulationMode) {
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = OledHairline)
                    Spacer(Modifier.height(14.dp))

                    Text(
                        text = "DISCRETE BC547 STEPPED LEVEL",
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 10.sp,
                        color = TextSecondary
                    )
                    Text(
                        text = "During Probe Fault, select any valid stepped level to repair probes, then tap RESET on Dashboard.",
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 10.sp,
                        color = TextMuted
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
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelected) ElectricCyan else OledHairline,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .testTag("sim_step_$step"),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSelected) ElectricCyan.copy(alpha = 0.22f) else OledTileLocked,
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

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = OledHairline)
                    Spacer(Modifier.height(14.dp))

                    Text(
                        text = "10 QA SCENARIOS (ALL 8 FSM STATES)",
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 10.sp,
                        color = WarningAmber
                    )
                    Spacer(Modifier.height(8.dp))

                    // Compact 2-column grid of all 10 QA scenarios
                    val scenarioRows = remember { QaScenario.entries.chunked(2) }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        scenarioRows.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SuccessGreen.copy(alpha = 0.2f),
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

            // 4. SYSTEM SPECIFICATION FOOTER CARD
            SegmentedSheetCard(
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
                    text = "Dual-Core ESP32 FreeRTOS · Pulsed BC547 Conductive Probes (GPIO 18/32/33/14/5 + optional 34) · YF-S201 Flow Meter (GPIO 15, 450 P/L) · Active-LOW Semantic Relays.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }

            Spacer(Modifier.height(20.dp))
        }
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
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .testTag("qa_${scenario.name.lowercase()}"),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = accent.copy(alpha = 0.1f),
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

@Composable
private fun SegmentedSheetCard(
    title: String,
    icon: ImageVector,
    trailingBadge: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(OledTileActive, RoundedCornerShape(16.dp))
            .border(1.dp, OledHairline, RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(icon, contentDescription = title, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
            }
            trailingBadge?.invoke()
        }
        content()
    }
}
