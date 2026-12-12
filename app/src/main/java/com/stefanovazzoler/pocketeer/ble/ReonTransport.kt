package com.stefanovazzoler.pocketeer.ble

import com.stefanovazzoler.pocketeer.protocol.ReonBattery
import com.stefanovazzoler.pocketeer.protocol.ReonCapabilities
import com.stefanovazzoler.pocketeer.protocol.ReonDeviceInfo
import com.stefanovazzoler.pocketeer.protocol.ReonMode
import com.stefanovazzoler.pocketeer.protocol.ReonSensorReading
import kotlinx.coroutines.flow.StateFlow

data class ReonConnectionState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val deviceInfo: ReonDeviceInfo? = null,
    val capabilities: ReonCapabilities? = null,
    val mode: ReonMode? = null,
    val battery: ReonBattery? = null,
    val temperature: ReonSensorReading.Device? = null,
    val tag: ReonSensorReading.Tag? = null,
    val autoStart: Boolean? = null,
    val quickLaunch: Boolean? = null,
    val tagLinked: Boolean = false,
    val error: String? = null,
)

interface ReonTransport {
    val state: StateFlow<ReonConnectionState>
    suspend fun connect(address: String, deviceName: String?)
    fun disconnect()
    suspend fun writeMode(frame: ByteArray): Boolean
    suspend fun writeAutoStart(enabled: Boolean): Boolean
    suspend fun writeQuickLaunch(enabled: Boolean): Boolean
    suspend fun registerTag(address: String): Boolean
    suspend fun unregisterTag(): Boolean
    fun clearError()
    fun reportError(message: String)
    fun reset()
}
