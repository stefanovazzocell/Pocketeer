package com.stefanovazzoler.pocketeer.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.stefanovazzoler.pocketeer.data.PreferencesStore
import com.stefanovazzoler.pocketeer.protocol.ReonDeviceInfo
import com.stefanovazzoler.pocketeer.protocol.ReonProtocol
import com.stefanovazzoler.pocketeer.protocol.ReonSensorReading
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class ReonBleClient(
    context: Context,
    private val preferences: PreferencesStore,
) : ReonTransport {

    private val appContext = context.applicationContext
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(
        ReonConnectionState(tagLinked = preferences.isTagLinked()),
    )
    override val state: StateFlow<ReonConnectionState> = _state.asStateFlow()

    private val gattMutex = Mutex()
    private val opLock = Any()

    @Volatile
    private var activeGatt: BluetoothGatt? = null

    private var connectDeferred: CompletableDeferred<Unit>? = null
    private var discoverDeferred: CompletableDeferred<Unit>? = null
    private var readDeferred: CompletableDeferred<Pair<UUID, ByteArray>>? = null
    private var writeDeferred: CompletableDeferred<UUID>? = null
    private var descriptorDeferred: CompletableDeferred<UUID>? = null

    private val characteristics = ConcurrentHashMap<UUID, BluetoothGattCharacteristic>()
    private val lastNotifyAtMs = ConcurrentHashMap<NotifyThrottleKey, Long>()

    private data class NotifyThrottleKey(val uuid: UUID, val source: Int = 0)

    override suspend fun connect(address: String, deviceName: String?) {
        if (!hasConnectPermission()) {
            _state.update {
                it.copy(
                    connected = false,
                    connecting = false,
                    error = "Bluetooth permission is required to connect.",
                )
            }
            return
        }

        val adapter = bluetoothManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _state.update {
                it.copy(
                    connected = false,
                    connecting = false,
                    error = "Bluetooth is turned off.",
                )
            }
            return
        }

        val normalizedAddress = address.uppercase()
        if (!MAC_REGEX.matches(normalizedAddress)) {
            _state.update {
                it.copy(
                    connected = false,
                    connecting = false,
                    error = "Invalid device address.",
                )
            }
            return
        }

        gattMutex.withLock {
            closeActiveGattInternal()
            _state.update {
                it.copy(
                    connected = false,
                    connecting = true,
                    error = null,
                )
            }

            try {
                val device = adapter.getRemoteDevice(normalizedAddress)
                val connDeferred = CompletableDeferred<Unit>()
                synchronized(opLock) {
                    connectDeferred = connDeferred
                }

                @SuppressLint("MissingPermission")
                val gatt = device.connectGatt(
                    appContext,
                    false,
                    gattCallback,
                    BluetoothDevice.TRANSPORT_LE,
                )
                if (gatt == null) {
                    throw IllegalStateException("connectGatt returned null")
                }
                activeGatt = gatt

                withTimeout(CONNECT_TIMEOUT_MS) {
                    connDeferred.await()
                }

                val discDeferred = CompletableDeferred<Unit>()
                synchronized(opLock) {
                    discoverDeferred = discDeferred
                }
                @SuppressLint("MissingPermission")
                val startedDiscovery = gatt.discoverServices()
                if (!startedDiscovery) {
                    throw IllegalStateException("discoverServices failed")
                }
                withTimeout(CONNECT_TIMEOUT_MS) {
                    discDeferred.await()
                }

                val controlService = gatt.getService(ReonProtocol.SERVICE_CONTROL)
                    ?: throw IllegalStateException("Control service not found")
                val ownerChar = controlService.getCharacteristic(ReonProtocol.CHAR_OWNER)
                    ?: throw IllegalStateException("Owner characteristic not found")
                val capabilityChar = controlService.getCharacteristic(ReonProtocol.CHAR_CAPABILITY)
                    ?: throw IllegalStateException("Capability characteristic not found")

                // Write 16-byte owner key
                val ownerFrame = ReonProtocol.ownerFrame(preferences.getOrCreateOwnerKey())
                writeCharacteristicInternal(gatt, ownerChar, ownerFrame)

                // Read capability & device info
                val capBytes = readCharacteristicInternal(gatt, capabilityChar)
                val capabilities = ReonProtocol.parseCapabilities(capBytes)
                    ?: throw IllegalStateException("Invalid capability payload")

                val deviceInfo = readDeviceInfoInternal(gatt, deviceName)

                // Cache validated characteristics
                val requiredUuids = mutableListOf(
                    ReonProtocol.CHAR_MODE,
                    ReonProtocol.CHAR_BATTERY,
                    ReonProtocol.CHAR_TEMPERATURE,
                    ReonProtocol.CHAR_AUTHENTICATION,
                )
                if (capabilities.autoStart) requiredUuids += ReonProtocol.CHAR_AUTO_START
                if (capabilities.quickLaunch) requiredUuids += ReonProtocol.CHAR_QUICK_LAUNCH

                characteristics.clear()
                for (uuid in requiredUuids) {
                    val ch = controlService.getCharacteristic(uuid) ?: continue
                    characteristics[uuid] = ch
                }

                // Subscribe to notifications
                listOf(
                    ReonProtocol.CHAR_MODE,
                    ReonProtocol.CHAR_BATTERY,
                    ReonProtocol.CHAR_TEMPERATURE,
                ).forEach { uuid ->
                    characteristics[uuid]?.let { ch ->
                        if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                            enableNotificationInternal(gatt, ch)
                        }
                    }
                }

                // Initial refresh
                listOf(
                    ReonProtocol.CHAR_MODE,
                    ReonProtocol.CHAR_BATTERY,
                    ReonProtocol.CHAR_TEMPERATURE,
                    ReonProtocol.CHAR_AUTO_START,
                    ReonProtocol.CHAR_QUICK_LAUNCH,
                ).forEach { uuid ->
                    characteristics[uuid]?.let { ch ->
                        if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                            val value = readCharacteristicInternal(gatt, ch)
                            applyCharacteristicValue(uuid, value)
                        }
                    }
                }

                @SuppressLint("MissingPermission")
                run {
                    gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
                }

                _state.update {
                    it.copy(
                        connected = true,
                        connecting = false,
                        deviceInfo = deviceInfo,
                        capabilities = capabilities,
                        error = null,
                    )
                }
            } catch (e: Exception) {
                closeActiveGattInternal()
                _state.update {
                    it.copy(
                        connected = false,
                        connecting = false,
                        error = "Connection failed. Hold the device button for 2 seconds, then try again.",
                    )
                }
            }
        }
    }

    override fun disconnect() {
        scope.launch {
            gattMutex.withLock {
                closeActiveGattInternal()
                _state.update {
                    it.copy(
                        connected = false,
                        connecting = false,
                    )
                }
            }
        }
    }

    override suspend fun writeMode(frame: ByteArray): Boolean =
        writeAndReadBack(ReonProtocol.CHAR_MODE, frame, readBack = true)

    override suspend fun writeAutoStart(enabled: Boolean): Boolean =
        writeAndReadBack(
            ReonProtocol.CHAR_AUTO_START,
            ReonProtocol.automationFrame(enabled),
            readBack = true,
        )

    override suspend fun writeQuickLaunch(enabled: Boolean): Boolean =
        writeAndReadBack(
            ReonProtocol.CHAR_QUICK_LAUNCH,
            ReonProtocol.automationFrame(enabled),
            readBack = true,
        )

    override suspend fun registerTag(address: String): Boolean {
        val frame = try {
            ReonProtocol.tagRegistrationFrame(address)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val ok = writeAndReadBack(ReonProtocol.CHAR_AUTHENTICATION, frame, readBack = false)
        if (ok) {
            preferences.setTagLinked(true)
            _state.update { it.copy(tagLinked = true) }
        }
        return ok
    }

    override suspend fun unregisterTag(): Boolean {
        val ok = writeAndReadBack(
            ReonProtocol.CHAR_AUTHENTICATION,
            ReonProtocol.tagUnregistrationFrame(),
            readBack = false,
        )
        if (ok) {
            preferences.setTagLinked(false)
            _state.update { it.copy(tag = null, tagLinked = false) }
        }
        return ok
    }

    override fun clearError() {
        _state.update { it.copy(error = null) }
    }

    override fun reportError(message: String) {
        val sanitized = ReonProtocol.sanitizeText(message)
        if (sanitized.isNotEmpty()) {
            _state.update { it.copy(error = sanitized) }
        }
    }

    override fun reset() {
        lastNotifyAtMs.clear()
        _state.value = ReonConnectionState(tagLinked = preferences.isTagLinked())
        scope.launch {
            gattMutex.withLock {
                closeActiveGattInternal()
                _state.value = ReonConnectionState(tagLinked = preferences.isTagLinked())
            }
        }
    }

    private suspend fun writeAndReadBack(
        uuid: UUID,
        frame: ByteArray,
        readBack: Boolean,
    ): Boolean {
        if (!hasConnectPermission()) return false
        return gattMutex.withLock {
            val gatt = activeGatt ?: return@withLock false
            val ch = characteristics[uuid] ?: return@withLock false
            try {
                writeCharacteristicInternal(gatt, ch, frame)
                if (readBack && (ch.properties and BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                    val value = readCharacteristicInternal(gatt, ch)
                    applyCharacteristicValue(uuid, value)
                }
                true
            } catch (_: Exception) {
                _state.update {
                    it.copy(error = "The device rejected that change. Reconnect and try again.")
                }
                false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeActiveGattInternal() {
        val gatt = activeGatt
        activeGatt = null
        characteristics.clear()
        lastNotifyAtMs.clear()
        synchronized(opLock) {
            connectDeferred?.cancel()
            connectDeferred = null
            discoverDeferred?.cancel()
            discoverDeferred = null
            readDeferred?.cancel()
            readDeferred = null
            writeDeferred?.cancel()
            writeDeferred = null
            descriptorDeferred?.cancel()
            descriptorDeferred = null
        }
        if (gatt != null) {
            try {
                gatt.disconnect()
            } catch (_: Exception) {
            }
            try {
                gatt.close()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun readDeviceInfoInternal(
        gatt: BluetoothGatt,
        fallbackName: String?,
    ): ReonDeviceInfo {
        val service = gatt.getService(ReonProtocol.SERVICE_DEVICE_INFO)
        val modelBytes = service?.getCharacteristic(ReonProtocol.CHAR_MODEL_NUMBER)
            ?.let { runCatching { readCharacteristicInternal(gatt, it) }.getOrNull() }
            ?: ByteArray(0)
        val fwBytes = service?.getCharacteristic(ReonProtocol.CHAR_FIRMWARE_REVISION)
            ?.let { runCatching { readCharacteristicInternal(gatt, it) }.getOrNull() }
            ?: ByteArray(0)

        val sanitizedName = ReonProtocol.sanitizeText(fallbackName.orEmpty()).ifEmpty { "REON Pocket Pro" }
        val model = ReonProtocol.sanitizeDeviceString(modelBytes).ifEmpty { sanitizedName }
        val firmware = ReonProtocol.sanitizeDeviceString(fwBytes).ifEmpty { "Unknown" }
        return ReonDeviceInfo(name = sanitizedName, model = model, firmware = firmware)
    }

    @SuppressLint("MissingPermission")
    private suspend fun readCharacteristicInternal(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
    ): ByteArray {
        if ((characteristic.properties and BluetoothGattCharacteristic.PROPERTY_READ) == 0) {
            throw IllegalStateException("Characteristic is not readable")
        }
        val deferred = CompletableDeferred<Pair<UUID, ByteArray>>()
        synchronized(opLock) {
            readDeferred = deferred
        }
        if (!gatt.readCharacteristic(characteristic)) {
            synchronized(opLock) { readDeferred = null }
            throw IllegalStateException("readCharacteristic failed")
        }
        val (uuid, value) = withTimeout(GATT_OP_TIMEOUT_MS) {
            deferred.await()
        }
        if (uuid != characteristic.uuid) {
            throw IllegalStateException("Unexpected characteristic UUID in read response")
        }
        return value
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun writeCharacteristicInternal(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        val supportsWrite = (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
        val supportsWriteNoResp =
            (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        if (!supportsWrite && !supportsWriteNoResp) {
            throw IllegalStateException("Characteristic is not writable")
        }
        val writeType = if (supportsWrite) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }

        val deferred = CompletableDeferred<UUID>()
        synchronized(opLock) {
            writeDeferred = deferred
        }

        val initiated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(characteristic, value, writeType) == BluetoothStatusCodes.SUCCESS
        } else {
            characteristic.writeType = writeType
            characteristic.value = value
            gatt.writeCharacteristic(characteristic)
        }
        if (!initiated) {
            synchronized(opLock) { writeDeferred = null }
            throw IllegalStateException("writeCharacteristic failed")
        }

        val uuid = withTimeout(GATT_OP_TIMEOUT_MS) {
            deferred.await()
        }
        if (uuid != characteristic.uuid) {
            throw IllegalStateException("Unexpected characteristic UUID in write response")
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun enableNotificationInternal(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
    ) {
        if (!gatt.setCharacteristicNotification(characteristic, true)) {
            return
        }
        val cccd = characteristic.getDescriptor(ReonProtocol.CCCD_UUID) ?: return
        val deferred = CompletableDeferred<UUID>()
        synchronized(opLock) {
            descriptorDeferred = deferred
        }
        val initiated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(
                cccd,
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE,
            ) == BluetoothStatusCodes.SUCCESS
        } else {
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            gatt.writeDescriptor(cccd)
        }
        if (!initiated) {
            synchronized(opLock) { descriptorDeferred = null }
            return
        }
        withTimeout(GATT_OP_TIMEOUT_MS) {
            deferred.await()
        }
    }

    private fun applyCharacteristicValue(uuid: UUID, raw: ByteArray) {
        if (raw.size > ReonProtocol.MAX_FRAME_BYTES) return
        when (uuid) {
            ReonProtocol.CHAR_MODE -> {
                val parsed = ReonProtocol.parseMode(raw) ?: return
                _state.update { it.copy(mode = parsed) }
            }
            ReonProtocol.CHAR_BATTERY -> {
                val parsed = ReonProtocol.parseBattery(raw) ?: return
                _state.update { it.copy(battery = parsed) }
            }
            ReonProtocol.CHAR_TEMPERATURE -> {
                when (val reading = ReonProtocol.parseTemperature(raw)) {
                    is ReonSensorReading.Device -> _state.update { it.copy(temperature = reading) }
                    is ReonSensorReading.Tag -> {
                        preferences.setTagLinked(true)
                        _state.update { it.copy(tag = reading, tagLinked = true) }
                    }
                    null -> Unit
                }
            }
            ReonProtocol.CHAR_AUTO_START -> {
                val enabled = ReonProtocol.parseAutomation(raw) ?: return
                _state.update { it.copy(autoStart = enabled) }
            }
            ReonProtocol.CHAR_QUICK_LAUNCH -> {
                val enabled = ReonProtocol.parseAutomation(raw) ?: return
                _state.update { it.copy(quickLaunch = enabled) }
            }
        }
    }

    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== activeGatt) return
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                synchronized(opLock) {
                    connectDeferred?.complete(Unit)
                    connectDeferred = null
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                synchronized(opLock) {
                    val exc = IllegalStateException("GATT disconnected (status=$status)")
                    connectDeferred?.completeExceptionally(exc)
                    connectDeferred = null
                    discoverDeferred?.completeExceptionally(exc)
                    discoverDeferred = null
                    readDeferred?.completeExceptionally(exc)
                    readDeferred = null
                    writeDeferred?.completeExceptionally(exc)
                    writeDeferred = null
                    descriptorDeferred?.completeExceptionally(exc)
                    descriptorDeferred = null
                }
                scope.launch {
                    gattMutex.withLock {
                        if (gatt === activeGatt) {
                            closeActiveGattInternal()
                            _state.update {
                                it.copy(connected = false, connecting = false)
                            }
                        }
                    }
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== activeGatt) return
            synchronized(opLock) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    discoverDeferred?.complete(Unit)
                } else {
                    discoverDeferred?.completeExceptionally(IllegalStateException("Discovery failed: $status"))
                }
                discoverDeferred = null
            }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            handleCharacteristicRead(gatt, characteristic.uuid, value, status)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            @Suppress("DEPRECATION")
            handleCharacteristicRead(gatt, characteristic.uuid, characteristic.value ?: ByteArray(0), status)
        }

        private fun handleCharacteristicRead(
            gatt: BluetoothGatt,
            uuid: UUID,
            value: ByteArray,
            status: Int,
        ) {
            if (gatt !== activeGatt) return
            synchronized(opLock) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    if (value.size > ReonProtocol.MAX_FRAME_BYTES) {
                        readDeferred?.completeExceptionally(IllegalStateException("Oversized frame"))
                    } else {
                        readDeferred?.complete(uuid to value.copyOf())
                    }
                } else {
                    readDeferred?.completeExceptionally(IllegalStateException("Read failed: $status"))
                }
                readDeferred = null
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (gatt !== activeGatt) return
            synchronized(opLock) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    writeDeferred?.complete(characteristic.uuid)
                } else {
                    writeDeferred?.completeExceptionally(IllegalStateException("Write failed: $status"))
                }
                writeDeferred = null
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (gatt !== activeGatt) return
            synchronized(opLock) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    descriptorDeferred?.complete(descriptor.characteristic.uuid)
                } else {
                    descriptorDeferred?.completeExceptionally(IllegalStateException("Descriptor write failed: $status"))
                }
                descriptorDeferred = null
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleCharacteristicChanged(gatt, characteristic.uuid, value)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            @Suppress("DEPRECATION")
            handleCharacteristicChanged(gatt, characteristic.uuid, characteristic.value ?: ByteArray(0))
        }

        private fun handleCharacteristicChanged(
            gatt: BluetoothGatt,
            uuid: UUID,
            value: ByteArray,
        ) {
            if (gatt !== activeGatt) return
            if (value.size > ReonProtocol.MAX_FRAME_BYTES) return
            if (uuid !in ALLOWED_NOTIFY_UUIDS) return

            val source = if (uuid == ReonProtocol.CHAR_TEMPERATURE) {
                value.firstOrNull()?.toInt()?.and(0xFF) ?: -1
            } else {
                0
            }
            val key = NotifyThrottleKey(uuid, source)
            val throttleMs = when (uuid) {
                ReonProtocol.CHAR_TEMPERATURE -> TEMP_NOTIFY_THROTTLE_MS
                ReonProtocol.CHAR_BATTERY -> BATTERY_NOTIFY_THROTTLE_MS
                ReonProtocol.CHAR_MODE -> MODE_NOTIFY_THROTTLE_MS
                else -> 0L
            }
            val now = SystemClock.elapsedRealtime()
            val last = lastNotifyAtMs[key] ?: 0L
            if (throttleMs > 0L && now - last < throttleMs) {
                return
            }
            lastNotifyAtMs[key] = now
            val copy = value.copyOf()
            applyCharacteristicValue(uuid, copy)
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val GATT_OP_TIMEOUT_MS = 5_000L
        private const val TEMP_NOTIFY_THROTTLE_MS = 150L
        private const val BATTERY_NOTIFY_THROTTLE_MS = 150L
        private const val MODE_NOTIFY_THROTTLE_MS = 50L
        private val MAC_REGEX = Regex("^[0-9A-F]{2}(:[0-9A-F]{2}){5}$")
        private val ALLOWED_NOTIFY_UUIDS = setOf(
            ReonProtocol.CHAR_MODE,
            ReonProtocol.CHAR_BATTERY,
            ReonProtocol.CHAR_TEMPERATURE,
        )
    }
}
