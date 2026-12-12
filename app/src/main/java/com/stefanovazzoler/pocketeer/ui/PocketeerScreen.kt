package com.stefanovazzoler.pocketeer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stefanovazzoler.pocketeer.protocol.ChargeStatus
import com.stefanovazzoler.pocketeer.protocol.ReonBattery
import com.stefanovazzoler.pocketeer.protocol.ReonMode
import com.stefanovazzoler.pocketeer.protocol.SmartKind
import com.stefanovazzoler.pocketeer.protocol.TemperatureUnit
import com.stefanovazzoler.pocketeer.protocol.ThermoKind
import com.stefanovazzoler.pocketeer.ui.theme.LocalThermalColors
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PocketeerScreen(
    state: PocketeerUiState,
    onPairDevice: () -> Unit,
    onReconnect: () -> Unit,
    onDisconnect: () -> Unit,
    onForgetDevice: () -> Unit,
    onSelectTab: (ControlTab) -> Unit,
    onSelectManual: (ThermoKind, Int) -> Unit,
    onToggleWave: (Boolean) -> Unit,
    onSelectSmart: (SmartKind, Int) -> Unit,
    onUpdateSmartAutoPrefs: (cool: Int?, warm: Int?) -> Unit,
    onUpdateSmartAutoThresholds: (coolC: Int, warmC: Int, commit: Boolean) -> Unit,
    onStartSmartAuto: () -> Unit,
    onStop: () -> Unit,
    onSetAutoStart: (Boolean) -> Unit,
    onSetQuickLaunch: (Boolean) -> Unit,
    onSetTemperatureUnit: (TemperatureUnit) -> Unit,
    onSetTagSupportEnabled: (Boolean) -> Unit,
    onLinkTag: () -> Unit,
    onUnlinkTag: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }

    val errorMsg = state.connection.error
    LaunchedEffect(errorMsg) {
        if (errorMsg != null) {
            snackbarHostState.showSnackbar(errorMsg)
            onClearError()
        }
    }

    val conn = state.connection
    val titleText = if (conn.connected && conn.deviceInfo != null) {
        conn.deviceInfo.model
    } else {
        "Pocketeer"
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = titleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (conn.connected && conn.deviceInfo != null) {
                            Text(
                                text = "Firmware ${conn.deviceInfo.firmware}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (conn.connected && conn.battery != null) {
                        BatteryPill(battery = conn.battery)
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Settings",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!conn.connected) {
                DisconnectedSection(
                    connecting = conn.connecting,
                    rememberedDeviceName = state.rememberedDevice?.name,
                    onReconnect = onReconnect,
                    onPairDevice = onPairDevice,
                )
            } else {
                HeroThermalCard(
                    state = state,
                    onStop = onStop,
                    onDisconnect = onDisconnect,
                )

                val capabilities = conn.capabilities
                if (capabilities != null) {
                    if (capabilities.smart) {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ControlTab.entries.forEachIndexed { index, tab ->
                                SegmentedButton(
                                    selected = state.selectedTab == tab,
                                    onClick = { onSelectTab(tab) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = ControlTab.entries.size,
                                    ),
                                ) {
                                    Text(if (tab == ControlTab.MANUAL) "Manual" else "Smart")
                                }
                            }
                        }
                    }

                    if (state.selectedTab == ControlTab.MANUAL || !capabilities.smart) {
                        ManualControlsSection(
                            mode = conn.mode,
                            coolLevels = capabilities.coolLevels,
                            warmLevels = capabilities.warmLevels,
                            waveSupported = capabilities.wave,
                            waveEnabled = state.waveEnabled,
                            onSelectManual = onSelectManual,
                            onToggleWave = onToggleWave,
                        )
                    } else {
                        SmartControlsSection(
                            state = state,
                            onSelectSmart = onSelectSmart,
                            onUpdateSmartAutoPrefs = onUpdateSmartAutoPrefs,
                            onUpdateSmartAutoThresholds = onUpdateSmartAutoThresholds,
                            onStartSmartAuto = onStartSmartAuto,
                        )
                    }

                    if (capabilities.autoStart || capabilities.quickLaunch) {
                        AutomationsCard(
                            autoStartSupported = capabilities.autoStart,
                            autoStartEnabled = conn.autoStart ?: false,
                            quickLaunchSupported = capabilities.quickLaunch,
                            quickLaunchEnabled = conn.quickLaunch ?: false,
                            onSetAutoStart = onSetAutoStart,
                            onSetQuickLaunch = onSetQuickLaunch,
                        )
                    }

                    if (state.tagSupportEnabled) {
                        TagCard(
                            tagLinked = conn.tagLinked,
                            tag = conn.tag,
                            temperatureUnit = state.temperatureUnit,
                            onLinkTag = onLinkTag,
                            onUnlinkTag = onUnlinkTag,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showSettingsSheet) {
        SettingsBottomSheet(
            state = state,
            onDismiss = { showSettingsSheet = false },
            onSetTemperatureUnit = onSetTemperatureUnit,
            onSetTagSupportEnabled = onSetTagSupportEnabled,
            onPairDevice = {
                showSettingsSheet = false
                onPairDevice()
            },
            onForgetDevice = {
                showSettingsSheet = false
                onForgetDevice()
            },
        )
    }
}

@Composable
private fun BatteryPill(battery: ReonBattery) {
    val charging = battery.chargeStatus == ChargeStatus.CHARGING ||
        battery.chargeStatus == ChargeStatus.FULL
    val low = !charging && battery.level <= 20
    val containerColor = if (low) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (low) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        shape = RoundedCornerShape(50),
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.semantics {
            contentDescription = "Battery ${battery.level} percent${if (charging) ", charging" else ""}"
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryFull,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "${battery.level}%",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}

@Composable
private fun DisconnectedSection(
    connecting: Boolean,
    rememberedDeviceName: String?,
    onReconnect: () -> Unit,
    onPairDevice: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (connecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.5.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Bluetooth,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                Column {
                    Text(
                        text = if (connecting) "Connecting…" else "Ready to connect",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = rememberedDeviceName ?: "No REON Pocket Pro paired yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = "Hold the power button on your REON Pocket Pro for ~2 seconds until the blue light blinks. " +
                    "If it was previously linked to another phone, hold the SMART button for 5 seconds first.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (rememberedDeviceName != null) {
                    Button(
                        onClick = onReconnect,
                        enabled = !connecting,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BluetoothConnected,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reconnect")
                    }
                    OutlinedButton(
                        onClick = onPairDevice,
                        enabled = !connecting,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text("Pair New")
                    }
                } else {
                    Button(
                        onClick = onPairDevice,
                        enabled = !connecting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bluetooth,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Pair REON Pocket Pro")
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroThermalCard(
    state: PocketeerUiState,
    onStop: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val thermalColors = LocalThermalColors.current
    val mode = state.connection.mode
    val temp = state.connection.temperature

    val isCool = when (mode) {
        is ReonMode.Manual -> mode.running && mode.kind == ThermoKind.COOL
        is ReonMode.Smart -> mode.running && mode.kind == SmartKind.COOL
        else -> false
    }
    val isWarm = when (mode) {
        is ReonMode.Manual -> mode.running && mode.kind == ThermoKind.WARM
        is ReonMode.Smart -> mode.running && mode.kind == SmartKind.WARM
        else -> false
    }

    val targetContainer = when {
        isCool -> thermalColors.coolContainer
        isWarm -> thermalColors.warmContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val targetContent = when {
        isCool -> thermalColors.onCoolContainer
        isWarm -> thermalColors.onWarmContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val accentColor = when {
        isCool -> thermalColors.coolAccent
        isWarm -> thermalColors.warmAccent
        else -> MaterialTheme.colorScheme.primary
    }

    val containerColor by animateColorAsState(targetValue = targetContainer, label = "heroBg")
    val contentColor by animateColorAsState(targetValue = targetContent, label = "heroFg")

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = contentColor.copy(alpha = 0.12f),
                ) {
                    Text(
                        text = modeSummaryText(mode),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                TextButton(onClick = onDisconnect) {
                    Text("Disconnect", color = contentColor)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    Text(
                        text = if (temp != null) {
                            PocketeerViewModel.formatTemperature(temp.surface, state.temperatureUnit)
                        } else {
                            "--.-"
                        },
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                    )
                    Text(
                        text = "Contact surface temperature",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.78f),
                    )
                }

                AnimatedVisibility(visible = mode?.running == true) {
                    Button(
                        onClick = onStop,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = contentColor,
                            contentColor = containerColor,
                        ),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop")
                    }
                }
            }

            val progress = if (temp != null) {
                ((temp.surface - 12.0) / (42.0 - 12.0)).toFloat().coerceIn(0f, 1f)
            } else {
                0.5f
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = accentColor,
                trackColor = contentColor.copy(alpha = 0.16f),
            )
        }
    }
}

@Composable
private fun ManualControlsSection(
    mode: ReonMode?,
    coolLevels: Int,
    warmLevels: Int,
    waveSupported: Boolean,
    waveEnabled: Boolean,
    onSelectManual: (ThermoKind, Int) -> Unit,
    onToggleWave: (Boolean) -> Unit,
) {
    val thermalColors = LocalThermalColors.current
    val activeManual = mode as? ReonMode.Manual

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LevelSelectorCard(
            title = "Cool",
            icon = Icons.Rounded.AcUnit,
            accentColor = thermalColors.coolAccent,
            containerColor = thermalColors.coolContainer,
            onContainerColor = thermalColors.onCoolContainer,
            maxLevel = coolLevels,
            activeLevel = if (activeManual?.running == true && activeManual.kind == ThermoKind.COOL) {
                activeManual.level
            } else {
                null
            },
            onSelectLevel = { level -> onSelectManual(ThermoKind.COOL, level) },
        )

        LevelSelectorCard(
            title = "Warm",
            icon = Icons.Rounded.Whatshot,
            accentColor = thermalColors.warmAccent,
            containerColor = thermalColors.warmContainer,
            onContainerColor = thermalColors.onWarmContainer,
            maxLevel = warmLevels,
            activeLevel = if (activeManual?.running == true && activeManual.kind == ThermoKind.WARM) {
                activeManual.level
            } else {
                null
            },
            onSelectLevel = { level -> onSelectManual(ThermoKind.WARM, level) },
        )

        if (waveSupported) {
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
            ) {
                ListItem(
                    headlineContent = { Text("Wave Mode") },
                    supportingContent = { Text("Alternates intensity in gentle pulses") },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.Waves,
                            contentDescription = null,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = waveEnabled,
                            onCheckedChange = onToggleWave,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun LevelSelectorCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accentColor: Color,
    containerColor: Color,
    onContainerColor: Color,
    maxLevel: Int,
    activeLevel: Int?,
    onSelectLevel: (Int) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (level in 1..maxLevel) {
                    val selected = activeLevel == level
                    FilledTonalButton(
                        onClick = { onSelectLevel(level) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .semantics {
                                contentDescription = "$title level $level"
                            },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (selected) containerColor else MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = if (selected) onContainerColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(
                            text = level.toString(),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartControlsSection(
    state: PocketeerUiState,
    onSelectSmart: (SmartKind, Int) -> Unit,
    onUpdateSmartAutoPrefs: (cool: Int?, warm: Int?) -> Unit,
    onUpdateSmartAutoThresholds: (coolC: Int, warmC: Int, commit: Boolean) -> Unit,
    onStartSmartAuto: () -> Unit,
) {
    val thermalColors = LocalThermalColors.current
    val activeSmart = state.connection.mode as? ReonMode.Smart

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LevelSelectorCard(
            title = "Smart Cool",
            icon = Icons.Rounded.AcUnit,
            accentColor = thermalColors.coolAccent,
            containerColor = thermalColors.coolContainer,
            onContainerColor = thermalColors.onCoolContainer,
            maxLevel = 5,
            activeLevel = if (activeSmart?.running == true && activeSmart.kind == SmartKind.COOL) {
                activeSmart.preference
            } else {
                null
            },
            onSelectLevel = { pref -> onSelectSmart(SmartKind.COOL, pref) },
        )

        LevelSelectorCard(
            title = "Smart Warm",
            icon = Icons.Rounded.Whatshot,
            accentColor = thermalColors.warmAccent,
            containerColor = thermalColors.warmContainer,
            onContainerColor = thermalColors.onWarmContainer,
            maxLevel = 5,
            activeLevel = if (activeSmart?.running == true && activeSmart.kind == SmartKind.WARM) {
                activeSmart.preference
            } else {
                null
            },
            onSelectLevel = { pref -> onSelectSmart(SmartKind.WARM, pref) },
        )

        if (state.tagSupportEnabled && state.connection.tagLinked) {
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Smart Auto (Cool ⇄ Warm)",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        FilledTonalButton(
                            onClick = onStartSmartAuto,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                if (activeSmart?.running == true && activeSmart.kind == SmartKind.AUTO) {
                                    "Active"
                                } else {
                                    "Start"
                                },
                            )
                        }
                    }

                    Text(
                        text = "Cool Preference: ${state.smartAutoCoolPref}/5 · Warm Preference: ${state.smartAutoWarmPref}/5",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (pref in 1..5) {
                            val selected = state.smartAutoCoolPref == pref
                            FilledTonalButton(
                                onClick = { onUpdateSmartAutoPrefs(pref, null) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .semantics { contentDescription = "Smart Auto cool preference $pref of 5" },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (selected) thermalColors.coolContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                                    contentColor = if (selected) thermalColors.onCoolContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            ) {
                                Text("C$pref")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (pref in 1..5) {
                            val selected = state.smartAutoWarmPref == pref
                            FilledTonalButton(
                                onClick = { onUpdateSmartAutoPrefs(null, pref) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .semantics { contentDescription = "Smart Auto warm preference $pref of 5" },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (selected) thermalColors.warmContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                                    contentColor = if (selected) thermalColors.onWarmContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            ) {
                                Text("W$pref")
                            }
                        }
                    }

                    val warmText = PocketeerViewModel.formatTemperature(
                        state.smartAutoWarmThresholdC.toDouble(),
                        state.temperatureUnit,
                        decimals = 0,
                    )
                    val coolText = PocketeerViewModel.formatTemperature(
                        state.smartAutoCoolThresholdC.toDouble(),
                        state.temperatureUnit,
                        decimals = 0,
                    )
                    Text(
                        text = "Switch to Warm below $warmText · Cool above $coolText",
                        style = MaterialTheme.typography.bodySmall,
                    )

                    RangeSlider(
                        value = state.smartAutoWarmThresholdC.toFloat()..state.smartAutoCoolThresholdC.toFloat(),
                        onValueChange = { range ->
                            onUpdateSmartAutoThresholds(
                                range.endInclusive.roundToInt(),
                                range.start.roundToInt(),
                                false,
                            )
                        },
                        onValueChangeFinished = {
                            onUpdateSmartAutoThresholds(
                                state.smartAutoCoolThresholdC,
                                state.smartAutoWarmThresholdC,
                                true,
                            )
                        },
                        valueRange = 5f..40f,
                    )
                }
            }
        }
    }
}

@Composable
private fun AutomationsCard(
    autoStartSupported: Boolean,
    autoStartEnabled: Boolean,
    quickLaunchSupported: Boolean,
    quickLaunchEnabled: Boolean,
    onSetAutoStart: (Boolean) -> Unit,
    onSetQuickLaunch: (Boolean) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column {
            if (autoStartSupported) {
                ListItem(
                    headlineContent = { Text("Auto Start / Stop") },
                    supportingContent = { Text("Runs when worn on your neck, pauses when removed") },
                    trailingContent = {
                        Switch(
                            checked = autoStartEnabled,
                            onCheckedChange = onSetAutoStart,
                        )
                    },
                )
            }
            if (autoStartSupported && quickLaunchSupported) {
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            }
            if (quickLaunchSupported) {
                ListItem(
                    headlineContent = { Text("Quick Launch") },
                    supportingContent = { Text("Start cooling/warming from the device button alone") },
                    trailingContent = {
                        Switch(
                            checked = quickLaunchEnabled,
                            onCheckedChange = onSetQuickLaunch,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun TagCard(
    tagLinked: Boolean,
    tag: com.stefanovazzoler.pocketeer.protocol.ReonSensorReading.Tag?,
    temperatureUnit: TemperatureUnit,
    onLinkTag: () -> Unit,
    onUnlinkTag: () -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        ListItem(
            headlineContent = { Text("REON Pocket Tag") },
            supportingContent = {
                val text = when {
                    !tagLinked -> "Required for Smart Auto Cool ⇄ Warm"
                    tag != null -> "${PocketeerViewModel.formatTemperature(tag.temperature, temperatureUnit)} · ${tag.humidity.roundToInt()}% humidity · ${tag.battery}%"
                    else -> "Linked · waiting for reading"
                }
                Text(text)
            },
            leadingContent = {
                Icon(
                    imageVector = Icons.Rounded.Sensors,
                    contentDescription = null,
                )
            },
            trailingContent = {
                if (tagLinked) {
                    OutlinedButton(onClick = onUnlinkTag) {
                        Text("Unlink")
                    }
                } else {
                    FilledTonalButton(onClick = onLinkTag) {
                        Text("Link")
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsBottomSheet(
    state: PocketeerUiState,
    onDismiss: () -> Unit,
    onSetTemperatureUnit: (TemperatureUnit) -> Unit,
    onSetTagSupportEnabled: (Boolean) -> Unit,
    onPairDevice: () -> Unit,
    onForgetDevice: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close settings")
                }
            }

            Text(
                text = "Temperature Unit",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                TemperatureUnit.entries.forEachIndexed { index, unit ->
                    SegmentedButton(
                        selected = state.temperatureUnit == unit,
                        onClick = { onSetTemperatureUnit(unit) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = TemperatureUnit.entries.size,
                        ),
                    ) {
                        Text(if (unit == TemperatureUnit.CELSIUS) "Celsius (°C)" else "Fahrenheit (°F)")
                    }
                }
            }

            ListItem(
                headlineContent = { Text("REON Pocket Tag Support") },
                supportingContent = { Text("Optional external climate sensor (off by default)") },
                trailingContent = {
                    Switch(
                        checked = state.tagSupportEnabled,
                        onCheckedChange = onSetTagSupportEnabled,
                    )
                },
            )

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onPairDevice,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Switch Device")
                }
                if (state.rememberedDevice != null) {
                    TextButton(onClick = onForgetDevice) {
                        Text("Forget", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

private fun modeSummaryText(mode: ReonMode?): String {
    if (mode == null || !mode.running) return "Stopped"
    return when (mode) {
        is ReonMode.Manual -> {
            val kind = if (mode.kind == ThermoKind.COOL) "Cooling" else "Warming"
            val wave = if (mode.wave) " · Wave" else ""
            "$kind · Level ${mode.level ?: "-"}$wave"
        }
        is ReonMode.Smart -> when (mode.kind) {
            SmartKind.AUTO -> "Smart Auto · C${mode.coolPreference ?: "-"} / W${mode.warmPreference ?: "-"}"
            SmartKind.COOL -> "Smart Cool · ${mode.preference ?: "-"}/5"
            SmartKind.WARM -> "Smart Warm · ${mode.preference ?: "-"}/5"
        }
        is ReonMode.Other -> "Running"
    }
}
