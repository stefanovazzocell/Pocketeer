package com.stefanovazzoler.pocketeer.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReonProtocolTest {

    private fun intBytes(vararg values: Int): ByteArray =
        ByteArray(values.size) { values[it].toByte() }

    private fun ByteArray.toUnsignedIntList(): List<Int> =
        map { it.toInt() and 0xFF }

    @Test
    fun buildsManualWaveAndStopCommands() {
        assertEquals(
            listOf(0, 0, 0, 1, 4, 0, 0, 0, 0, 0, 0, 0),
            ReonProtocol.manualFrame(Thermo.COOL, 5).toUnsignedIntList(),
        )
        assertEquals(
            listOf(0, 0, 0, 2, 1, 4, 0, 0, 0, 0, 0, 0),
            ReonProtocol.manualFrame(Thermo.WARM, 2, wave = true).toUnsignedIntList(),
        )
        assertEquals(
            listOf(0, 0, 0, 4, 255, 0, 0, 0, 0, 0, 0, 0),
            ReonProtocol.stopFrame(Thermo.WARM).toUnsignedIntList(),
        )
        assertEquals(
            listOf(0, 0, 0, 3, 255, 0, 0, 0, 0, 0, 0, 0),
            ReonProtocol.stopFrame(Thermo.COOL).toUnsignedIntList(),
        )
    }

    @Test
    fun buildsSmartTemperatureCommands() {
        assertEquals(
            listOf(4, 0, 0, 17, 0, 0, 3, 9, 196, 128, 0, 0, 0, 128, 128, 0, 0, 0, 0, 0),
            ReonProtocol.smartFrame(SmartKind.COOL, 3).toUnsignedIntList(),
        )
        assertEquals(
            listOf(4, 0, 0, 33, 0, 0, 80, 128, 0, 16, 104, 0, 0, 128, 128, 0, 0, 0, 0, 0),
            ReonProtocol.smartFrame(SmartKind.WARM, 5).toUnsignedIntList(),
        )
        assertEquals(
            listOf(4, 0, 0, 49, 0, 0, 67, 9, 196, 16, 29, 0, 0, 50, 40, 0, 0, 0, 0, 0),
            ReonProtocol.smartAutoFrame(3, 4).toUnsignedIntList(),
        )
        assertEquals(
            listOf(4, 0, 0, 48, 0, 0, 0, 128, 0, 128, 0, 0, 0, 128, 128, 0, 0, 0, 0, 0),
            ReonProtocol.smartStopFrame(SmartKind.AUTO).toUnsignedIntList(),
        )
    }

    @Test
    fun parsesDeviceState() {
        val mode = ReonProtocol.parseMode(intBytes(0, 0, 0, 1, 4, 4))
        assertEquals(
            ReonMode.Manual(
                kind = ThermoKind.COOL,
                running = true,
                level = 5,
                wave = true,
            ),
            mode,
        )

        val battery = ReonProtocol.parseBattery(intBytes(100, 2, 1, 0, 90))
        assertEquals(
            ReonBattery(
                level = 100,
                chargeStatus = ChargeStatus.CHARGING,
                pluggedIn = true,
                remainMinutes = 90,
            ),
            battery,
        )

        val deviceTemp = ReonProtocol.parseTemperature(
            intBytes(1, 11, 184, 10, 240, 12, 28, 0, 0, 0, 0, 0, 0, 10, 1),
        )
        assertEquals(
            ReonSensorReading.Device(surface = 30.0, element = 28.0, exhaust = 31.0),
            deviceTemp,
        )

        val tagTemp = ReonProtocol.parseTemperature(
            intBytes(2, 5, 1, 1, 11, 184, 21, 124, 0, 0, 0, 0, 0, 88),
        )
        assertEquals(
            ReonSensorReading.Tag(
                firmware = 5,
                temperature = 30.0,
                humidity = 55.0,
                battery = 88,
            ),
            tagTemp,
        )

        assertNull(
            ReonProtocol.parseTemperature(
                intBytes(2, 0, 0, 255, 128, 0, 128, 0, 255, 255, 255, 255, 12, 255),
            ),
        )
    }

    @Test
    fun parsesCapabilitiesAndAutomationFrames() {
        val caps = ReonProtocol.parseCapabilities(intBytes(216, 0, 20, 0, 2))
        assertEquals(
            ReonCapabilities(
                raw = listOf(216, 0, 20, 0, 2),
                smart = true,
                autoStart = true,
                wave = true,
                quickLaunch = true,
                coolLevels = 5,
                warmLevels = 4,
                environmentalSensor = true,
            ),
            caps,
        )
        assertArrayEquals(intBytes(1, 128), ReonProtocol.automationFrame(true))
        assertArrayEquals(intBytes(0), ReonProtocol.automationFrame(false))
        assertEquals(true, ReonProtocol.parseAutomation(intBytes(1, 128)))
        assertEquals(false, ReonProtocol.parseAutomation(intBytes(0)))
    }

    @Test
    fun discoversAndRegistersReonPocketTag() {
        val key = intArrayOf(
            0xd2, 0x23, 0xec, 0x09, 0x13, 0x84, 0xf9, 0x96,
            0x31, 0x45, 0xfc, 0xf2, 0xcf, 0xfa, 0x34, 0x41,
        )
        val advertisement = IntArray(27)
        advertisement[0] = 5
        advertisement[1] = 5
        advertisement[12] = 91
        val macBytes = intArrayOf(0xff, 0xee, 0xdd, 0xcc, 0xbb, 0xaa)
        for (i in macBytes.indices) {
            advertisement[21 + i] = macBytes[i]
        }
        val encrypted = ByteArray(27) { idx ->
            (advertisement[idx] xor key[idx % key.size]).toByte()
        }

        val parsed = ReonProtocol.parseTagAdvertisement(encrypted)
        assertEquals(
            TagAdvertisement(
                address = "AA:BB:CC:DD:EE:FF",
                firmware = 5,
                format = 5,
                battery = 91,
            ),
            parsed,
        )

        assertEquals(
            listOf(2, 1, 255, 238, 221, 204, 187, 170, 1),
            ReonProtocol.tagRegistrationFrame("AA:BB:CC:DD:EE:FF").toUnsignedIntList(),
        )
        assertEquals(
            listOf(2, 2, 0, 0, 0, 0, 0, 0, 1),
            ReonProtocol.tagUnregistrationFrame().toUnsignedIntList(),
        )
    }

    @Test
    fun ownerFramePrefixesOneAndAvoids255() {
        val key = ByteArray(16) { 0xFF.toByte() }
        val frame = ReonProtocol.ownerFrame(key)
        assertEquals(17, frame.size)
        assertEquals(1, frame[0].toInt())
        assertTrue(frame.drop(1).all { (it.toInt() and 0xFF) == 254 })
    }
}
