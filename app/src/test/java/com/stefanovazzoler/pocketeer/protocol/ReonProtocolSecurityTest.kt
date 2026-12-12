package com.stefanovazzoler.pocketeer.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReonProtocolSecurityTest {

    @Test
    fun rejectsEmptyAndOversizedPayloads() {
        val empty = ByteArray(0)
        val oversized = ByteArray(ReonProtocol.MAX_FRAME_BYTES + 1)

        assertNull(ReonProtocol.parseCapabilities(empty))
        assertNull(ReonProtocol.parseCapabilities(oversized))
        assertNull(ReonProtocol.parseMode(empty))
        assertNull(ReonProtocol.parseMode(oversized))
        assertNull(ReonProtocol.parseBattery(empty))
        assertNull(ReonProtocol.parseBattery(oversized))
        assertNull(ReonProtocol.parseTemperature(empty))
        assertNull(ReonProtocol.parseTemperature(oversized))
        assertNull(ReonProtocol.parseAutomation(empty))
        assertNull(ReonProtocol.parseAutomation(oversized))
        assertNull(ReonProtocol.parseTagAdvertisement(empty))
        assertNull(ReonProtocol.parseTagAdvertisement(oversized))
    }

    @Test
    fun rejectsAllZeroAndAllFFPayloadsGracefully() {
        for (len in 1..64) {
            val zeros = ByteArray(len) { 0x00 }
            val ffs = ByteArray(len) { 0xFF.toByte() }

            // Must never throw
            ReonProtocol.parseCapabilities(zeros)
            ReonProtocol.parseCapabilities(ffs)
            ReonProtocol.parseMode(zeros)
            ReonProtocol.parseMode(ffs)
            ReonProtocol.parseBattery(zeros)
            ReonProtocol.parseBattery(ffs)
            ReonProtocol.parseTemperature(zeros)
            ReonProtocol.parseTemperature(ffs)
            ReonProtocol.parseAutomation(zeros)
            ReonProtocol.parseAutomation(ffs)
            ReonProtocol.parseTagAdvertisement(zeros)
            ReonProtocol.parseTagAdvertisement(ffs)
        }
    }

    @Test
    fun rejectsOutOfRangeBatteryAndTemperatures() {
        // Battery 101% -> null
        assertNull(ReonProtocol.parseBattery(byteArrayOf(101, 1, 0)))

        // Device temp Short.MIN_VALUE (-327.68 C) -> null
        assertNull(
            ReonProtocol.parseTemperature(
                ByteArray(15).apply {
                    this[0] = 1
                    this[1] = 0x80.toByte()
                    this[2] = 0x00
                },
            ),
        )

        // Device temp +150.00 C -> null
        assertNull(
            ReonProtocol.parseTemperature(
                ByteArray(15).apply {
                    this[0] = 1
                    this[1] = 0x3A
                    this[2] = 0x98.toByte()
                },
            ),
        )

        // Tag humidity > 100% -> null
        assertNull(
            ReonProtocol.parseTemperature(
                ByteArray(14).apply {
                    this[0] = 2
                    this[1] = 5
                    this[4] = 0x09
                    this[5] = 0xC4.toByte() // 25.00 C
                    this[6] = 0x2A
                    this[7] = 0xF8.toByte() // 110.00 %
                    this[13] = 50
                },
            ),
        )
    }

    @Test
    fun rejectsInvalidModeFrames() {
        // Manual thermo code 99 -> null
        assertNull(ReonProtocol.parseMode(byteArrayOf(0, 0, 0, 99, 1)))
        // Manual level 0xFE -> 255 -> null
        assertNull(ReonProtocol.parseMode(byteArrayOf(0, 0, 0, 1, 0xFE.toByte())))
        // Smart frame shorter than 15 bytes -> null
        assertNull(ReonProtocol.parseMode(byteArrayOf(4, 0, 0, 17, 0, 0, 3)))
        // Smart frame running with preference 0 -> null
        assertNull(
            ReonProtocol.parseMode(
                ByteArray(20).apply {
                    this[0] = 4
                    this[3] = 17
                    this[6] = 0
                },
            ),
        )
    }

    @Test
    fun sanitizesMaliciousDeviceStrings() {
        val bidiAttack = "REON\u202E\u0000\n\tPro\u0007\u200B".toByteArray(Charsets.UTF_8)
        val sanitized = ReonProtocol.sanitizeDeviceString(bidiAttack)
        assertEquals("REONPro", sanitized)
        assertFalse(sanitized.contains('\u202E'))
        assertFalse(sanitized.contains('\u0000'))
        assertFalse(sanitized.contains('\u200B'))

        val huge = ByteArray(500) { 'A'.code.toByte() }
        val capped = ReonProtocol.sanitizeDeviceString(huge)
        assertTrue(capped.length <= ReonProtocol.MAX_DEVICE_STRING_CHARS)
        assertEquals(ReonProtocol.MAX_DEVICE_STRING_CHARS, capped.length)
    }

    @Test
    fun clampsOutboundParametersAndRejectsBadMacs() {
        val manual = ReonProtocol.manualFrame(Thermo.COOL, level = 99)
        assertEquals(4, manual[4].toInt()) // level 5 -> index 4

        val smart = ReonProtocol.smartFrame(SmartKind.WARM, preference = -5)
        assertEquals(1, (smart[6].toInt() and 0xFF) shr 4) // preference 1

        val auto = ReonProtocol.smartAutoFrame(10, -2, coolThreshold = 10, warmThreshold = 30)
        // warm clamped to 30, cool clamped to >= warm (30)
        assertEquals(60, auto[13].toInt() and 0xFF)
        assertEquals(60, auto[14].toInt() and 0xFF)

        var threw = false
        try {
            ReonProtocol.tagRegistrationFrame("00:00:00:00:00:00")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)

        var threwMalformed = false
        try {
            ReonProtocol.tagRegistrationFrame("not-a-mac")
        } catch (_: IllegalArgumentException) {
            threwMalformed = true
        }
        assertTrue(threwMalformed)
    }
}
