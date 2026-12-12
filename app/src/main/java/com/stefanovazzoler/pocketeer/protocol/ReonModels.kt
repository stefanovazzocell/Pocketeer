package com.stefanovazzoler.pocketeer.protocol

enum class Thermo(val code: Int) {
    COOL(1),
    WARM(2),
    OFF_COOL(3),
    OFF_WARM(4),
}

enum class ThermoKind {
    COOL,
    WARM,
}

enum class SmartKind {
    COOL,
    WARM,
    AUTO,
}

enum class ChargeStatus {
    DISCHARGING,
    CHARGING,
    FULL,
    TOO_COLD,
    TOO_HOT,
    UNKNOWN,
}

enum class TemperatureUnit {
    CELSIUS,
    FAHRENHEIT,
}

data class ReonDeviceInfo(
    val name: String,
    val model: String,
    val firmware: String,
)

data class ReonCapabilities(
    val raw: List<Int>,
    val smart: Boolean,
    val autoStart: Boolean,
    val wave: Boolean,
    val quickLaunch: Boolean,
    val coolLevels: Int,
    val warmLevels: Int,
    val environmentalSensor: Boolean,
)

sealed interface ReonMode {
    val running: Boolean

    data class Manual(
        val kind: ThermoKind,
        override val running: Boolean,
        val level: Int?,
        val wave: Boolean,
    ) : ReonMode

    data class Smart(
        val kind: SmartKind,
        override val running: Boolean,
        val preference: Int?,
        val coolPreference: Int?,
        val warmPreference: Int?,
        val coolThreshold: Double?,
        val warmThreshold: Double?,
    ) : ReonMode

    data class Other(
        override val running: Boolean,
        val action: Int,
    ) : ReonMode
}

data class ReonBattery(
    val level: Int,
    val chargeStatus: ChargeStatus,
    val pluggedIn: Boolean,
    val remainMinutes: Int?,
)

sealed interface ReonSensorReading {
    data class Device(
        val surface: Double,
        val element: Double,
        val exhaust: Double,
    ) : ReonSensorReading

    data class Tag(
        val firmware: Int,
        val temperature: Double,
        val humidity: Double,
        val battery: Int,
    ) : ReonSensorReading
}

data class TagAdvertisement(
    val address: String,
    val firmware: Int,
    val format: Int,
    val battery: Int,
)
