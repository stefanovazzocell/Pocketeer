package com.stefanovazzoler.pocketeer.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.stefanovazzoler.pocketeer.ble.ReonConnectionState
import com.stefanovazzoler.pocketeer.ble.ReonTransport
import com.stefanovazzoler.pocketeer.data.PreferencesStore
import com.stefanovazzoler.pocketeer.data.RememberedDevice
import com.stefanovazzoler.pocketeer.protocol.ReonCapabilities
import com.stefanovazzoler.pocketeer.protocol.ReonProtocol
import com.stefanovazzoler.pocketeer.protocol.TemperatureUnit
import com.stefanovazzoler.pocketeer.protocol.Thermo
import com.stefanovazzoler.pocketeer.protocol.ThermoKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PocketeerViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeTransport : ReonTransport {
        private val _state = MutableStateFlow(ReonConnectionState())
        override val state: StateFlow<ReonConnectionState> = _state.asStateFlow()

        var connectCalls = 0
        var disconnectCalls = 0
        var resetCalls = 0
        val writtenModes = mutableListOf<ByteArray>()

        override suspend fun connect(address: String, deviceName: String?) {
            connectCalls++
            _state.update {
                it.copy(
                    connected = true,
                    connecting = false,
                    capabilities = ReonCapabilities(
                        raw = listOf(216, 0, 20, 0, 2),
                        smart = true,
                        autoStart = true,
                        wave = true,
                        quickLaunch = true,
                        coolLevels = 5,
                        warmLevels = 4,
                        environmentalSensor = true,
                    ),
                )
            }
        }

        override fun disconnect() {
            disconnectCalls++
            _state.update { it.copy(connected = false, connecting = false) }
        }

        override suspend fun writeMode(frame: ByteArray): Boolean {
            writtenModes.add(frame)
            return true
        }

        override suspend fun writeAutoStart(enabled: Boolean): Boolean = true
        override suspend fun writeQuickLaunch(enabled: Boolean): Boolean = true
        override suspend fun registerTag(address: String): Boolean = true
        override suspend fun unregisterTag(): Boolean = true
        override fun clearError() {
            _state.update { it.copy(error = null) }
        }

        override fun reportError(message: String) {
            _state.update { it.copy(error = message) }
        }

        override fun reset() {
            resetCalls++
            _state.value = ReonConnectionState()
        }

        fun setTagLinkedForTest(linked: Boolean) {
            _state.update { it.copy(tagLinked = linked) }
        }
    }

    private class FakePreferences : PreferencesStore {
        var remembered: RememberedDevice? = RememberedDevice("AA:BB:CC:DD:EE:FF", "RNP-P1")
        var storedTagLinked = false
        var storedTagSupport = false
        var storedUnit = TemperatureUnit.CELSIUS

        override fun getOrCreateOwnerKey(): ByteArray = ByteArray(16) { 1 }
        override fun getRememberedDevice(): RememberedDevice? = remembered
        override fun setRememberedDevice(device: RememberedDevice?) {
            remembered = device
        }
        override fun isTagLinked(): Boolean = storedTagLinked
        override fun setTagLinked(linked: Boolean) {
            storedTagLinked = linked
        }
        override fun isTagSupportEnabled(): Boolean = storedTagSupport
        override fun setTagSupportEnabled(enabled: Boolean) {
            storedTagSupport = enabled
        }
        override fun getTemperatureUnit(): TemperatureUnit = storedUnit
        override fun setTemperatureUnit(unit: TemperatureUnit?) {
            storedUnit = unit ?: TemperatureUnit.CELSIUS
        }
    }

    @Test
    fun tagSupportIsDisabledByDefaultAndCanBeToggled() = runTest(testDispatcher) {
        val transport = FakeTransport()
        val prefs = FakePreferences()
        val vm = PocketeerViewModel(transport, prefs, backgroundDisconnectGraceMs = 15_000L)
        val collectJob = launch { vm.uiState.collect() }

        assertFalse(vm.uiState.value.tagSupportEnabled)
        vm.setTagSupportEnabled(true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.tagSupportEnabled)
        assertTrue(prefs.storedTagSupport)

        collectJob.cancel()
    }

    @Test
    fun temperatureFormattingRespectsUnit() {
        assertEquals("25.0°C", PocketeerViewModel.formatTemperature(25.0, TemperatureUnit.CELSIUS))
        assertEquals("77.0°F", PocketeerViewModel.formatTemperature(25.0, TemperatureUnit.FAHRENHEIT))
    }

    @Test
    fun backgroundDisconnectsAfterGraceAndReconnectsOnForeground() = runTest(testDispatcher) {
        val transport = FakeTransport()
        val prefs = FakePreferences()
        val vm = PocketeerViewModel(transport, prefs, backgroundDisconnectGraceMs = 15_000L)
        val collectJob = launch { vm.uiState.collect() }

        vm.reconnect()
        advanceUntilIdle()
        assertTrue(transport.state.value.connected)
        assertEquals(1, transport.connectCalls)

        vm.onAppBackgrounded()
        advanceTimeBy(10_000L)
        assertTrue(transport.state.value.connected)

        advanceTimeBy(5_001L)
        assertFalse(transport.state.value.connected)
        assertEquals(1, transport.disconnectCalls)

        vm.onAppForegrounded()
        advanceUntilIdle()
        assertTrue(transport.state.value.connected)
        assertEquals(2, transport.connectCalls)

        collectJob.cancel()
    }

    @Test
    fun foregroundCancelsPendingBackgroundDisconnect() = runTest(testDispatcher) {
        val transport = FakeTransport()
        val prefs = FakePreferences()
        val vm = PocketeerViewModel(transport, prefs, backgroundDisconnectGraceMs = 15_000L)
        val collectJob = launch { vm.uiState.collect() }

        vm.reconnect()
        advanceUntilIdle()

        vm.onAppBackgrounded()
        advanceTimeBy(5_000L)
        vm.onAppForegrounded()
        advanceTimeBy(20_000L)

        assertTrue(transport.state.value.connected)
        assertEquals(0, transport.disconnectCalls)

        collectJob.cancel()
    }

    @Test
    fun manualCommandClampsToDeviceCapabilities() = runTest(testDispatcher) {
        val transport = FakeTransport()
        val prefs = FakePreferences()
        val vm = PocketeerViewModel(transport, prefs)
        val collectJob = launch { vm.uiState.collect() }

        vm.reconnect()
        advanceUntilIdle()

        vm.setManualMode(ThermoKind.WARM, level = 5) // Warm max is 4
        advanceUntilIdle()

        assertEquals(1, transport.writtenModes.size)
        assertArrayEquals(
            ReonProtocol.manualFrame(Thermo.WARM, 4, false),
            transport.writtenModes.first(),
        )

        collectJob.cancel()
    }

    @Test
    fun onClearedDisconnectsAndCancelsPendingBackgroundJob() = runTest(testDispatcher) {
        val transport = FakeTransport()
        val prefs = FakePreferences()
        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    PocketeerViewModel(transport, prefs, backgroundDisconnectGraceMs = 15_000L) as T
            },
        )[PocketeerViewModel::class.java]
        val collectJob = launch { vm.uiState.collect() }

        vm.reconnect()
        advanceUntilIdle()
        assertTrue(transport.state.value.connected)

        vm.onAppBackgrounded()
        store.clear()

        assertEquals(1, transport.disconnectCalls)
        assertFalse(transport.state.value.connected)

        collectJob.cancel()
    }

    @Test
    fun forgetDeviceResetsTransportAndClearsStaleTagState() = runTest(testDispatcher) {
        val transport = FakeTransport()
        val prefs = FakePreferences()
        prefs.storedTagLinked = true
        transport.setTagLinkedForTest(true)
        val vm = PocketeerViewModel(transport, prefs)
        val collectJob = launch { vm.uiState.collect() }

        vm.reconnect()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.connection.connected)
        assertTrue(vm.uiState.value.connection.tagLinked)

        vm.forgetDevice()
        advanceUntilIdle()

        assertEquals(1, transport.resetCalls)
        assertEquals(null, prefs.remembered)
        assertFalse(prefs.storedTagLinked)
        assertEquals(null, vm.uiState.value.rememberedDevice)
        assertFalse(vm.uiState.value.connection.connected)
        assertFalse(vm.uiState.value.connection.tagLinked)
        assertEquals(null, vm.uiState.value.connection.capabilities)

        collectJob.cancel()
    }

    @Test
    fun reportErrorSurfacesMessageAndClearErrorResetsIt() = runTest(testDispatcher) {
        val transport = FakeTransport()
        val prefs = FakePreferences()
        val vm = PocketeerViewModel(transport, prefs)
        val collectJob = launch { vm.uiState.collect() }

        vm.reportError("Pairing failed")
        advanceUntilIdle()
        assertEquals("Pairing failed", vm.uiState.value.connection.error)

        vm.clearError()
        advanceUntilIdle()
        assertEquals(null, vm.uiState.value.connection.error)

        collectJob.cancel()
    }
}
