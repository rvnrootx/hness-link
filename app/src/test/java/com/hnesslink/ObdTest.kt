package com.hnesslink

import com.hnesslink.obd.DtcDescriptions
import com.hnesslink.obd.DtcReader
import com.hnesslink.obd.Elm327Transport
import com.hnesslink.obd.ObdCommand
import com.hnesslink.obd.ObdLink
import com.hnesslink.obd.ObdPoller
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdTest {

    private class FakeLink(
        private val responses: Map<String, String>,
        override var isConnected: Boolean = true,
    ) : ObdLink {
        val sent = mutableListOf<String>()

        override fun exchange(command: String, timeoutMs: Long): String? {
            sent += command
            return responses[command]
        }

        override fun close() {
            isConnected = false
        }
    }

    @Test
    fun pidDecodingMath() {
        // 410C 1AF8 -> (0x1A * 256 + 0xF8) / 4 = 1726 rpm
        assertEquals(1726f, ObdCommand.decodePid("410C1AF8", ObdCommand.RPM)!!, 1e-3f)
        // 410D 3C -> 60 km/h
        assertEquals(60f, ObdCommand.decodePid("410D3C", ObdCommand.SPEED)!!, 1e-3f)
        // 4105 7B -> 123 - 40 = 83 C
        assertEquals(83f, ObdCommand.decodePid("41057B", ObdCommand.COOLANT)!!, 1e-3f)
        // 412F 80 -> 128 * 100 / 255 = 50.196 %
        assertEquals(50.196f, ObdCommand.decodePid("412F80", ObdCommand.FUEL_LEVEL)!!, 1e-2f)
        // 4142 0DDE -> (0x0D * 256 + 0xDE) / 1000 = 3.55 V
        assertEquals(3.55f, ObdCommand.decodePid("41420DDE", ObdCommand.VOLTAGE)!!, 1e-4f)
    }

    @Test
    fun pidDecodingAcceptsSpacesAndLowercase() {
        assertEquals(1726f, ObdCommand.decodePid("41 0c 1a f8", ObdCommand.RPM)!!, 1e-3f)
        assertEquals(60f, ObdCommand.decodePid("41 0D 3C\r\r>", ObdCommand.SPEED)!!, 1e-3f)
    }

    @Test
    fun missingOrUnsupportedPidReturnsNull() {
        assertNull(ObdCommand.decodePid("NO DATA", ObdCommand.RPM))
        assertNull(ObdCommand.decodePid("7F0112", ObdCommand.RPM))
        assertNull(ObdCommand.decodePid("410C1A", ObdCommand.RPM)) // only one data byte
    }

    @Test
    fun pollerBuildsSnapshotFromCannedReplies() = runBlocking {
        val link = FakeLink(
            mapOf(
                ObdCommand.RPM to "410C1AF8",
                ObdCommand.SPEED to "410D3C",
                ObdCommand.COOLANT to "41057B",
                ObdCommand.FUEL_LEVEL to "412F80",
                ObdCommand.VOLTAGE to "41420DDE",
            ),
        )
        val poller = ObdPoller(link, intervalMs = 500L, mutex = Mutex())
        val snapshot = poller.pollOnce()

        assertEquals(1726f, snapshot.rpm!!, 1e-3f)
        assertEquals(60f, snapshot.speedKmh!!, 1e-3f)
        assertEquals(83f, snapshot.coolantC!!, 1e-3f)
        assertEquals(50.196f, snapshot.fuelPercent!!, 1e-2f)
        assertEquals(3.55f, snapshot.voltage!!, 1e-4f)
        assertTrue(snapshot.updatedAtMs > 0L)
        assertEquals(ObdCommand.LIVE_PIDS, link.sent)
    }

    @Test
    fun dtcResponseParsesStoredCodesAndSkipsPadding() {
        val stored = DtcReader.parseDtcResponse("43013F04200000", "43")
        assertEquals(listOf("P013F", "P0420"), stored)

        val pending = DtcReader.parseDtcResponse("47 03 00 00 00", "47")
        assertEquals(listOf("P0300"), pending)

        assertEquals(emptyList<String>(), DtcReader.parseDtcResponse("430000", "43"))
        assertEquals(emptyList<String>(), DtcReader.parseDtcResponse("NO DATA", "43"))
    }

    @Test
    fun dtcFormatCoversAllSystems() {
        assertEquals("P013F", DtcReader.formatDtc(0x01, 0x3F))
        assertEquals("P0420", DtcReader.formatDtc(0x04, 0x20))
        assertEquals("C0001", DtcReader.formatDtc(0x40, 0x01))
        assertEquals("B0002", DtcReader.formatDtc(0x80, 0x02))
        assertEquals("U0100", DtcReader.formatDtc(0xC1, 0x00))
    }

    @Test
    fun dtcReaderReadsStoredPendingAndClears() = runBlocking {
        val link = FakeLink(
            mapOf(
                "03" to "43013F04200000",
                "07" to "470300",
                "04" to "44",
            ),
        )
        val reader = DtcReader(link, Mutex())
        val stored = reader.readStored()
        assertEquals(2, stored.size)
        assertEquals("P013F", stored[0].code)
        assertEquals("P0420", stored[1].code)
        assertEquals(DtcDescriptions.describe("P0420"), stored[1].description)
        assertTrue(!stored[0].pending)

        val pending = reader.readPending()
        assertEquals(1, pending.size)
        assertEquals("P0300", pending[0].code)
        assertTrue(pending[0].pending)

        assertTrue(reader.clear())
    }

    @Test
    fun dtcDescriptionsCoverCommonHondaCodes() {
        assertEquals("Catalyst system efficiency below threshold (bank 1)", DtcDescriptions.describe("P0420"))
        assertEquals("Cylinder 1 misfire detected", DtcDescriptions.describe("p0301"))
        assertEquals("Crankshaft/camshaft position correlation (bank 1)", DtcDescriptions.describe("P0016"))
        assertTrue(DtcDescriptions.describe("P0999").contains("P0999"))
    }

    @Test
    fun protocolDescriptionConfirmsCan() {
        assertTrue(Elm327Transport.protocolDescription("A6", "ISO 15765-4 (CAN 11/500)").startsWith("CAN:"))
        assertTrue(Elm327Transport.protocolDescription("6", null).contains("ISO 15765-4"))
        assertTrue(Elm327Transport.protocolDescription("A7", null).contains("29-bit"))
        assertTrue(!Elm327Transport.protocolDescription("A3", null).startsWith("CAN:"))
        assertNotNull(Elm327Transport.SPP_UUID)
    }
}
