package com.stefanovazzoler.pocketeer.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stefanovazzoler.pocketeer.ble.ReonConnectionState
import com.stefanovazzoler.pocketeer.ble.ReonTransport
import com.stefanovazzoler.pocketeer.data.PreferencesStore
import com.stefanovazzoler.pocketeer.data.RememberedDevice
import com.stefanovazzoler.pocketeer.protocol.ReonProtocol
import com.stefanovazzoler.pocketeer.protocol.ReonMode
import com.stefanovazzoler.pocketeer.protocol.SmartKind
import com.stefanovazzoler.pocketeer.protocol.TemperatureUnit
import com.stefanovazzoler.pocketeer.protocol.Thermo
import com.stefanovazzoler.pocketeer.protocol.ThermoKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

enum class ControlTab {
    MANUAL,
    SMART,
}

data class PocketeerUiState(
    val connection: ReonConnectionState = ReonConnectionState(),
    val rememberedDevice: RememberedDevice? = null,
    val selectedTab: ControlTab = ControlTab.MANUAL,
    val waveEnabled: Boolean = false,
    val smartAutoCoolPref: Int = 3,
    val smartAutoWarmPref: Int = 3,
    val smartAutoCoolThresholdC: Int = 25,
    val smartAutoWarmThresholdC: Int = 20,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    val tagSupportEnabled: Boolean = false,
)

private data class UiDraftState(
    val rememberedDevice: RememberedDevice?,
    val selectedTab: ControlTab = ControlTab.MANUAL,
    val waveEnabled: Boolean = false,
    val smartAutoCoolPref: Int = 3,
    val smartAutoWarmPref: Int = 3,
    val smartAutoCoolThresholdC: Int = 25,
    val smartAutoWarmThresholdC: Int = 20,
    val temperatureUnit: TemperatureUnit,
    val tagSupportEnabled: Boolean,
)

class PocketeerViewModel(
    private val transport: ReonTransport,
    private val preferences: PreferencesStore,
    private val backgroundDisconnectGraceMs: Long = DEFAULT_GRACE_DISCONNECT_MS,
) : ViewModel() {

    private val draft = MutableStateFlow(
        UiDraftState(
            rememberedDevice = preferences.getRememberedDevice(),
            temperatureUnit = preferences.getTemperatureUnit(),
            tagSupportEnabled = preferences.isTagSupportEnabled(),
        ),
    )

    private var lastThermo: Thermo = Thermo.COOL
    private var backgroundDisconnectJob: Job? = null
    private var disconnectedByBackground: Boolean = false

    val uiState: StateFlow<PocketeerUiState> = combine(
        transport.state,
        draft,
    ) { conn, d ->
        // Sync wave and smart auto parameters from live device mode when running
        val mode = conn.mode
        val syncedWave = if (mode is ReonMode.Manual) mode.wave else d.waveEnabled
        if (mode is ReonMode.Manual) {
            lastThermo = if (mode.kind == ThermoKind.WARM) Thermo.WARM else Thermo.COOL
        }
        val syncedCoolPref = if (mode is ReonMode.Smart && mode.kind == SmartKind.AUTO && mode.running) {
            mode.coolPreference ?: d.smartAutoCoolPref
        } else {
            d.smartAutoCoolPref
        }
        val syncedWarmPref = if (mode is ReonMode.Smart && mode.kind == SmartKind.AUTO && mode.running) {
            mode.warmPreference ?: d.smartAutoWarmPref
        } else {
            d.smartAutoWarmPref
        }
        val syncedCoolThresh = if (mode is ReonMode.Smart && mode.kind == SmartKind.AUTO && mode.running) {
            mode.coolThreshold?.roundToInt() ?: d.smartAutoCoolThresholdC
        } else {
            d.smartAutoCoolThresholdC
        }
        val syncedWarmThresh = if (mode is ReonMode.Smart && mode.kind == SmartKind.AUTO && mode.running) {
            mode.warmThreshold?.roundToInt() ?: d.smartAutoWarmThresholdC
        } else {
            d.smartAutoWarmThresholdC
        }

        val tab = if (conn.capabilities?.smart == false && d.selectedTab == ControlTab.SMART) {
            ControlTab.MANUAL
        } else {
            d.selectedTab
        }

        PocketeerUiState(
            connection = conn,
            rememberedDevice = d.rememberedDevice,
            selectedTab = tab,
            waveEnabled = syncedWave,
            smartAutoCoolPref = syncedCoolPref,
            smartAutoWarmPref = syncedWarmPref,
            smartAutoCoolThresholdC = syncedCoolThresh,
            smartAutoWarmThresholdC = syncedWarmThresh,
            temperatureUnit = d.temperatureUnit,
            tagSupportEnabled = d.tagSupportEnabled,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = PocketeerUiState(
            connection = transport.state.value,
            rememberedDevice = preferences.getRememberedDevice(),
            temperatureUnit = preferences.getTemperatureUnit(),
            tagSupportEnabled = preferences.isTagSupportEnabled(),
        ),
    )

    fun onDevicePaired(device: RememberedDevice) {
        preferences.setRememberedDevice(device)
        draft.update { it.copy(rememberedDevice = device) }
        reconnect()
    }

    fun reconnect() {
        val device = draft.value.rememberedDevice ?: return
        disconnectedByBackground = false
        viewModelScope.launch {
            transport.connect(device.address, device.name)
        }
    }

    fun disconnect() {
        disconnectedByBackground = false
        backgroundDisconnectJob?.cancel()
        transport.disconnect()
    }

    fun forgetDevice() {
        disconnectedByBackground = false
        backgroundDisconnectJob?.cancel()
        backgroundDisconnectJob = null
        preferences.setRememberedDevice(null)
        preferences.setTagLinked(false)
        draft.update { it.copy(rememberedDevice = null) }
        transport.reset()
    }

    fun selectTab(tab: ControlTab) {
        draft.update { it.copy(selectedTab = tab) }
    }

    fun setManualMode(kind: ThermoKind, level: Int) {
        val caps = transport.state.value.capabilities
        val maxLevel = if (kind == ThermoKind.COOL) caps?.coolLevels ?: 5 else caps?.warmLevels ?: 4
        val clampedLevel = level.coerceIn(1, maxLevel)
        val thermo = if (kind == ThermoKind.COOL) Thermo.COOL else Thermo.WARM
        lastThermo = thermo
        val wave = if (caps?.wave == true) uiState.value.waveEnabled else false
        viewModelScope.launch {
            transport.writeMode(ReonProtocol.manualFrame(thermo, clampedLevel, wave))
        }
    }

    fun setWaveEnabled(enabled: Boolean) {
        draft.update { it.copy(waveEnabled = enabled) }
        val mode = transport.state.value.mode
        if (mode is ReonMode.Manual && mode.running && mode.level != null) {
            val thermo = if (mode.kind == ThermoKind.COOL) Thermo.COOL else Thermo.WARM
            viewModelScope.launch {
                transport.writeMode(ReonProtocol.manualFrame(thermo, mode.level, enabled))
            }
        }
    }

    fun setSmartMode(kind: SmartKind, preference: Int) {
        if (kind == SmartKind.AUTO) {
            startSmartAuto()
            return
        }
        val clamped = preference.coerceIn(1, 5)
        viewModelScope.launch {
            transport.writeMode(ReonProtocol.smartFrame(kind, clamped))
        }
    }

    fun updateSmartAutoPreferences(coolPref: Int? = null, warmPref: Int? = null) {
        draft.update {
            it.copy(
                smartAutoCoolPref = coolPref?.coerceIn(1, 5) ?: it.smartAutoCoolPref,
                smartAutoWarmPref = warmPref?.coerceIn(1, 5) ?: it.smartAutoWarmPref,
            )
        }
        val mode = transport.state.value.mode
        if (mode is ReonMode.Smart && mode.kind == SmartKind.AUTO && mode.running) {
            startSmartAuto()
        }
    }

    fun updateSmartAutoThresholds(coolThresholdC: Int, warmThresholdC: Int, commit: Boolean) {
        val clampedWarm = warmThresholdC.coerceIn(0, 50)
        val clampedCool = coolThresholdC.coerceIn(clampedWarm, 50)
        draft.update {
            it.copy(
                smartAutoCoolThresholdC = clampedCool,
                smartAutoWarmThresholdC = clampedWarm,
            )
        }
        val mode = transport.state.value.mode
        if (commit && mode is ReonMode.Smart && mode.kind == SmartKind.AUTO && mode.running) {
            startSmartAuto()
        }
    }

    fun startSmartAuto() {
        val state = draft.value
        viewModelScope.launch {
            transport.writeMode(
                ReonProtocol.smartAutoFrame(
                    coolPreference = state.smartAutoCoolPref,
                    warmPreference = state.smartAutoWarmPref,
                    coolThreshold = state.smartAutoCoolThresholdC,
                    warmThreshold = state.smartAutoWarmThresholdC,
                ),
            )
        }
    }

    fun stop() {
        val mode = transport.state.value.mode
        val frame = if (mode is ReonMode.Smart) {
            ReonProtocol.smartStopFrame(mode.kind)
        } else {
            ReonProtocol.stopFrame(lastThermo)
        }
        viewModelScope.launch {
            transport.writeMode(frame)
        }
    }

    fun setAutoStart(enabled: Boolean) {
        viewModelScope.launch {
            transport.writeAutoStart(enabled)
        }
    }

    fun setQuickLaunch(enabled: Boolean) {
        viewModelScope.launch {
            transport.writeQuickLaunch(enabled)
        }
    }

    fun setTemperatureUnit(unit: TemperatureUnit) {
        preferences.setTemperatureUnit(unit)
        draft.update { it.copy(temperatureUnit = unit) }
    }

    fun toggleTemperatureUnit() {
        val next = if (draft.value.temperatureUnit == TemperatureUnit.CELSIUS) {
            TemperatureUnit.FAHRENHEIT
        } else {
            TemperatureUnit.CELSIUS
        }
        setTemperatureUnit(next)
    }

    fun setTagSupportEnabled(enabled: Boolean) {
        preferences.setTagSupportEnabled(enabled)
        draft.update { it.copy(tagSupportEnabled = enabled) }
    }

    fun registerTag(address: String) {
        viewModelScope.launch {
            transport.registerTag(address)
        }
    }

    fun unregisterTag() {
        viewModelScope.launch {
            transport.unregisterTag()
        }
    }

    fun clearError() {
        transport.clearError()
    }

    fun reportError(message: String) {
        transport.reportError(message)
    }

    fun onAppBackgrounded() {
        backgroundDisconnectJob?.cancel()
        val conn = transport.state.value
        if (!conn.connected && !conn.connecting) return
        backgroundDisconnectJob = viewModelScope.launch {
            delay(backgroundDisconnectGraceMs)
            disconnectedByBackground = true
            transport.disconnect()
        }
    }

    fun onAppForegrounded() {
        backgroundDisconnectJob?.cancel()
        backgroundDisconnectJob = null
        if (disconnectedByBackground) {
            disconnectedByBackground = false
            val conn = transport.state.value
            if (!conn.connected && !conn.connecting && draft.value.rememberedDevice != null) {
                reconnect()
            }
        }
    }

    override fun onCleared() {
        backgroundDisconnectJob?.cancel()
        backgroundDisconnectJob = null
        transport.disconnect()
        super.onCleared()
    }

    companion object {
        const val DEFAULT_GRACE_DISCONNECT_MS = 15_000L

        fun celsiusToDisplay(celsius: Double, unit: TemperatureUnit): Double =
            if (unit == TemperatureUnit.FAHRENHEIT) (celsius * 9.0 / 5.0) + 32.0 else celsius

        fun formatTemperature(celsius: Double, unit: TemperatureUnit, decimals: Int = 1): String {
            val value = celsiusToDisplay(celsius, unit)
            val suffix = if (unit == TemperatureUnit.FAHRENHEIT) "°F" else "°C"
            return "%.${decimals}f%s".format(Locale.US, value, suffix)
        }
    }
}
