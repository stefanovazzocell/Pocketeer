package com.stefanovazzoler.pocketeer.protocol

import java.nio.charset.StandardCharsets
import java.util.UUID

object ReonProtocol {
    const val MAX_FRAME_BYTES = 64
    const val MAX_DEVICE_STRING_CHARS = 32
    const val SONY_COMPANY_ID = 0x012D

    val SERVICE_CONTROL: UUID = UUID.fromString("04ca1501-fd57-404e-8459-c5ef8d765c8d")
    val SERVICE_DEVICE_INFO: UUID = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb")
    val SERVICE_TAG: UUID = UUID.fromString("16671501-e783-4330-b308-b9e1481ecfcc")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private fun controlUuid(shortId: String): UUID =
        UUID.fromString("04ca$shortId-fd57-404e-8459-c5ef8d765c8d")

    val CHAR_MODE: UUID = controlUuid("1503")
    val CHAR_AUTO_START: UUID = controlUuid("1505")
    val CHAR_AUTHENTICATION: UUID = controlUuid("1506")
    val CHAR_QUICK_LAUNCH: UUID = controlUuid("1509")
    val CHAR_OWNER: UUID = controlUuid("150a")
    val CHAR_CAPABILITY: UUID = controlUuid("1580")
    val CHAR_TEMPERATURE: UUID = controlUuid("1581")
    val CHAR_BATTERY: UUID = controlUuid("1582")

    val CHAR_MODEL_NUMBER: UUID = UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb")
    val CHAR_FIRMWARE_REVISION: UUID = UUID.fromString("00002a26-0000-1000-8000-00805f9b34fb")

    private val SMART_TARGET_COOL = intArrayOf(2900, 2700, 2500, 2300, 2100)
    private val SMART_TARGET_WARM = intArrayOf(3800, 3900, 4050, 4125, 4200)

    private val TAG_DECRYPTION_KEY = byteArrayOf(
        0xd2.toByte(),
        0x23.toByte(),
        0xec.toByte(),
        0x09.toByte(),
        0x13.toByte(),
        0x84.toByte(),
        0xf9.toByte(),
        0x96.toByte(),
        0x31.toByte(),
        0x45.toByte(),
        0xfc.toByte(),
        0xf2.toByte(),
        0xcf.toByte(),
        0xfa.toByte(),
        0x34.toByte(),
        0x41.toByte(),
    )

    private val MAC_ADDRESS_REGEX = Regex("^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$")
    private const val ZERO_MAC = "00:00:00:00:00:00"
    private const val MIN_VALID_TEMP_C = -40.0
    private const val MAX_VALID_TEMP_C = 100.0
    private const val MIN_THRESHOLD_C = 0
    private const val MAX_THRESHOLD_C = 50
    private const val INVALID_INT16_SENTINEL = -32768

    fun ownerFrame(ownerKey: ByteArray): ByteArray {
        require(ownerKey.size == 16) { "Owner key must be 16 bytes" }
        val frame = ByteArray(17)
        frame[0] = 1
        for (i in ownerKey.indices) {
            val unsigned = ownerKey[i].toInt() and 0xFF
            frame[i + 1] = if (unsigned == 255) 254.toByte() else ownerKey[i]
        }
        return frame
    }

    fun manualFrame(thermo: Thermo, level: Int, wave: Boolean = false): ByteArray {
        val clampedLevel = when (thermo) {
            Thermo.COOL, Thermo.WARM -> level.coerceIn(1, 5)
            Thermo.OFF_COOL, Thermo.OFF_WARM -> 0
        }
        return byteArrayOf(
            0,
            0,
            0,
            thermo.code.toByte(),
            (clampedLevel - 1).toByte(),
            if (wave && (thermo == Thermo.COOL || thermo == Thermo.WARM)) 4 else 0,
            0,
            0,
            0,
            0,
            0,
            0,
        )
    }

    fun stopFrame(lastThermo: Thermo): ByteArray {
        val offThermo = if (lastThermo == Thermo.WARM || lastThermo == Thermo.OFF_WARM) {
            Thermo.OFF_WARM
        } else {
            Thermo.OFF_COOL
        }
        return manualFrame(offThermo, 0, wave = false)
    }

    fun smartFrame(kind: SmartKind, preference: Int): ByteArray {
        require(kind == SmartKind.COOL || kind == SmartKind.WARM) {
            "Use smartAutoFrame for AUTO"
        }
        val clampedPref = preference.coerceIn(1, 5)
        val isCool = kind == SmartKind.COOL
        val bytes = ByteArray(20)
        bytes[0] = 4
        bytes[3] = (1 or ((if (isCool) 1 else 2) shl 4)).toByte()
        bytes[6] = (if (isCool) clampedPref else (clampedPref shl 4)).toByte()
        setInt16BE(bytes, 7, if (isCool) SMART_TARGET_COOL[clampedPref - 1] else INVALID_INT16_SENTINEL)
        setInt16BE(bytes, 9, if (isCool) INVALID_INT16_SENTINEL else SMART_TARGET_WARM[clampedPref - 1])
        bytes[13] = 128.toByte()
        bytes[14] = 128.toByte()
        return bytes
    }

    fun smartAutoFrame(
        coolPreference: Int,
        warmPreference: Int,
        coolThreshold: Int = 25,
        warmThreshold: Int = 20,
    ): ByteArray {
        val clampedCoolPref = coolPreference.coerceIn(1, 5)
        val clampedWarmPref = warmPreference.coerceIn(1, 5)
        val clampedWarmThresh = warmThreshold.coerceIn(MIN_THRESHOLD_C, MAX_THRESHOLD_C)
        val clampedCoolThresh = coolThreshold.coerceIn(clampedWarmThresh, MAX_THRESHOLD_C)

        val bytes = ByteArray(20)
        bytes[0] = 4
        bytes[3] = 49
        bytes[6] = (clampedCoolPref or (clampedWarmPref shl 4)).toByte()
        setInt16BE(bytes, 7, SMART_TARGET_COOL[clampedCoolPref - 1])
        setInt16BE(bytes, 9, SMART_TARGET_WARM[clampedWarmPref - 1])
        bytes[13] = (clampedCoolThresh * 2).toByte()
        bytes[14] = (clampedWarmThresh * 2).toByte()
        return bytes
    }

    fun smartStopFrame(kind: SmartKind): ByteArray {
        val smartType = when (kind) {
            SmartKind.AUTO -> 3
            SmartKind.WARM -> 2
            SmartKind.COOL -> 1
        }
        val bytes = ByteArray(20)
        bytes[0] = 4
        bytes[3] = (smartType shl 4).toByte()
        setInt16BE(bytes, 7, INVALID_INT16_SENTINEL)
        setInt16BE(bytes, 9, INVALID_INT16_SENTINEL)
        bytes[13] = 128.toByte()
        bytes[14] = 128.toByte()
        return bytes
    }

    fun automationFrame(enabled: Boolean): ByteArray =
        if (enabled) byteArrayOf(1, 128.toByte()) else byteArrayOf(0)

    fun tagRegistrationFrame(address: String): ByteArray {
        require(MAC_ADDRESS_REGEX.matches(address)) { "Invalid MAC address" }
        val normalized = address.uppercase()
        require(normalized != ZERO_MAC) { "Zero MAC address is not valid" }
        val parts = normalized.split(":").map { it.toInt(16).toByte() }.reversed()
        return byteArrayOf(
            2,
            1,
            parts[0],
            parts[1],
            parts[2],
            parts[3],
            parts[4],
            parts[5],
            1,
        )
    }

    fun tagUnregistrationFrame(): ByteArray =
        byteArrayOf(2, 2, 0, 0, 0, 0, 0, 0, 1)

    fun parseTagAdvertisement(bytes: ByteArray): TagAdvertisement? {
        if (bytes.size !in 22..MAX_FRAME_BYTES) return null
        val decrypted = ByteArray(bytes.size) { index ->
            ((bytes[index].toInt() and 0xFF) xor (TAG_DECRYPTION_KEY[index % TAG_DECRYPTION_KEY.size].toInt() and 0xFF)).toByte()
        }
        val format = decrypted[1].toInt() and 0xFF
        val addressOffset = when (format) {
            5 -> 21
            7 -> 16
            else -> return null
        }
        if (decrypted.size < addressOffset + 6) return null

        val address = (addressOffset + 5 downTo addressOffset)
            .joinToString(":") { idx -> "%02X".format(decrypted[idx].toInt() and 0xFF) }
        if (address == ZERO_MAC) return null

        val batteryIndex = if (format == 5) 12 else 11
        val battery = decrypted[batteryIndex].toInt() and 0xFF
        if (battery > 100) return null

        return TagAdvertisement(
            address = address,
            firmware = decrypted[0].toInt() and 0xFF,
            format = format,
            battery = battery,
        )
    }

    fun parseCapabilities(bytes: ByteArray): ReonCapabilities? {
        if (bytes.isEmpty() || bytes.size > MAX_FRAME_BYTES) return null
        val feature = bytes.getOrNull(0)?.toInt()?.and(0xFF) ?: 0
        val levels = bytes.getOrNull(2)?.toInt()?.and(0xFF) ?: 0
        val sensors = bytes.getOrNull(4)?.toInt()?.and(0xFF) ?: 0

        val coolLevels = when {
            hasBit(levels, 2) || hasBit(levels, 3) -> 5
            hasBit(levels, 0) || hasBit(levels, 1) -> 4
            else -> 3
        }

        return ReonCapabilities(
            raw = bytes.map { it.toInt() and 0xFF },
            smart = hasBit(feature, 3),
            autoStart = hasBit(feature, 4),
            wave = hasBit(feature, 6),
            quickLaunch = hasBit(feature, 7),
            coolLevels = coolLevels,
            warmLevels = if (hasBit(levels, 4)) 4 else 3,
            environmentalSensor = hasBit(sensors, 1),
        )
    }

    fun parseMode(bytes: ByteArray): ReonMode? {
        if (bytes.size !in 5..MAX_FRAME_BYTES) return null
        val b0 = bytes[0].toInt() and 0xFF

        if (b0 == 0) {
            val thermo = bytes[3].toInt() and 0xFF
            if (thermo !in 1..4) return null
            val running = thermo == Thermo.COOL.code || thermo == Thermo.WARM.code
            val kind = if (thermo == Thermo.WARM.code || thermo == Thermo.OFF_WARM.code) {
                ThermoKind.WARM
            } else {
                ThermoKind.COOL
            }
            val level = if (running) {
                val rawLevel = (bytes[4].toInt() and 0xFF) + 1
                if (rawLevel !in 1..5) return null
                rawLevel
            } else {
                null
            }
            val b5 = bytes.getOrNull(5)?.toInt()?.and(0xFF) ?: 0
            return ReonMode.Manual(
                kind = kind,
                running = running,
                level = level,
                wave = hasBit(b5, 2),
            )
        }

        if (b0 == 4) {
            if (bytes.size < 15) return null
            val b3 = bytes[3].toInt() and 0xFF
            val running = hasBit(b3, 0)
            val smartType = (b3 shr 4) and 3
            val kind = when (smartType) {
                3 -> SmartKind.AUTO
                2 -> SmartKind.WARM
                else -> SmartKind.COOL
            }
            val b6 = bytes[6].toInt() and 0xFF
            val coolPref = b6 and 15
            val warmPref = b6 shr 4

            if (running) {
                when (kind) {
                    SmartKind.COOL -> if (coolPref !in 1..5) return null
                    SmartKind.WARM -> if (warmPref !in 1..5) return null
                    SmartKind.AUTO -> if (coolPref !in 1..5 || warmPref !in 1..5) return null
                }
            }

            val preference = when (kind) {
                SmartKind.COOL -> coolPref
                SmartKind.WARM -> warmPref
                SmartKind.AUTO -> null
            }

            val rawCoolThresh = bytes[13].toInt() and 0xFF
            val rawWarmThresh = bytes[14].toInt() and 0xFF
            val coolThreshold = if (rawCoolThresh == 128) null else rawCoolThresh / 2.0
            val warmThreshold = if (rawWarmThresh == 128) null else rawWarmThresh / 2.0
            if (coolThreshold != null && coolThreshold !in 0.0..50.0) return null
            if (warmThreshold != null && warmThreshold !in 0.0..50.0) return null

            return ReonMode.Smart(
                kind = kind,
                running = running,
                preference = if (running) preference else null,
                coolPreference = if (running) coolPref else null,
                warmPreference = if (running) warmPref else null,
                coolThreshold = coolThreshold,
                warmThreshold = warmThreshold,
            )
        }

        return ReonMode.Other(
            running = b0 != 15,
            action = b0,
        )
    }

    fun parseBattery(bytes: ByteArray): ReonBattery? {
        if (bytes.size !in 3..MAX_FRAME_BYTES) return null
        val level = bytes[0].toInt() and 0xFF
        if (level > 100) return null
        val chargeStatus = when (bytes[1].toInt() and 0xFF) {
            1 -> ChargeStatus.DISCHARGING
            2 -> ChargeStatus.CHARGING
            3 -> ChargeStatus.FULL
            253 -> ChargeStatus.TOO_COLD
            254 -> ChargeStatus.TOO_HOT
            else -> ChargeStatus.UNKNOWN
        }
        val pluggedIn = (bytes[2].toInt() and 0xFF) == 1
        val remainTime = if (bytes.size >= 5) getUInt16BE(bytes, 3) else 65535
        return ReonBattery(
            level = level,
            chargeStatus = chargeStatus,
            pluggedIn = pluggedIn,
            remainMinutes = if (remainTime == 65535) null else remainTime,
        )
    }

    fun parseTemperature(bytes: ByteArray): ReonSensorReading? {
        if (bytes.size !in 14..MAX_FRAME_BYTES) return null
        val source = bytes[0].toInt() and 0xFF
        if (source == 2) {
            val firmware = bytes[1].toInt() and 0xFF
            val temperature = getInt16BE(bytes, 4) / 100.0
            val humidity = getInt16BE(bytes, 6) / 100.0
            val battery = bytes[13].toInt() and 0xFF
            if (
                firmware == 0 ||
                temperature !in MIN_VALID_TEMP_C..MAX_VALID_TEMP_C ||
                humidity !in 0.0..100.0 ||
                battery > 100
            ) {
                return null
            }
            return ReonSensorReading.Tag(
                firmware = firmware,
                temperature = temperature,
                humidity = humidity,
                battery = battery,
            )
        }

        if (source == 1) {
            if (bytes.size < 15) return null
            val surface = getInt16BE(bytes, 1) / 100.0
            val element = getInt16BE(bytes, 3) / 100.0
            val exhaust = getInt16BE(bytes, 5) / 100.0
            if (
                surface !in MIN_VALID_TEMP_C..MAX_VALID_TEMP_C ||
                element !in MIN_VALID_TEMP_C..MAX_VALID_TEMP_C ||
                exhaust !in MIN_VALID_TEMP_C..MAX_VALID_TEMP_C
            ) {
                return null
            }
            return ReonSensorReading.Device(
                surface = surface,
                element = element,
                exhaust = exhaust,
            )
        }

        return null
    }

    fun parseAutomation(bytes: ByteArray): Boolean? {
        if (bytes.isEmpty() || bytes.size > MAX_FRAME_BYTES) return null
        return (bytes[0].toInt() and 0xFF) == 1
    }

    fun sanitizeDeviceString(bytes: ByteArray, maxChars: Int = MAX_DEVICE_STRING_CHARS): String {
        if (bytes.isEmpty() || maxChars <= 0) return ""
        val capped = if (bytes.size > MAX_FRAME_BYTES) bytes.copyOf(MAX_FRAME_BYTES) else bytes
        val decoded = String(capped, StandardCharsets.UTF_8)
        return sanitizeText(decoded, maxChars)
    }

    fun sanitizeText(input: String, maxChars: Int = MAX_DEVICE_STRING_CHARS): String {
        if (input.isEmpty() || maxChars <= 0) return ""
        val sb = StringBuilder()
        var lastWasSpace = true
        for (ch in input) {
            if (sb.length >= maxChars) break
            if (ch == '\u0000' || ch == '\uFFFD' || ch.isISOControl() || Character.getType(ch) == Character.FORMAT.toInt()) {
                continue
            }
            if (ch.isWhitespace()) {
                if (!lastWasSpace) {
                    sb.append(' ')
                    lastWasSpace = true
                }
            } else {
                sb.append(ch)
                lastWasSpace = false
            }
        }
        return sb.toString().trim()
    }

    private fun hasBit(value: Int, bit: Int): Boolean = (value and (1 shl bit)) != 0

    private fun setInt16BE(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = ((value shr 8) and 0xFF).toByte()
        bytes[offset + 1] = (value and 0xFF).toByte()
    }

    private fun getInt16BE(bytes: ByteArray, offset: Int): Int {
        val raw = ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
        return if (raw >= 0x8000) raw - 0x10000 else raw
    }

    private fun getUInt16BE(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
}
