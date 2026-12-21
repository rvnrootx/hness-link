package com.hnesslink

import com.hnesslink.ble.DebugFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test
    fun reconnectBackoffMatchesPolicy() {
        val expected = listOf(
            1_000L,
            2_000L,
            4_000L,
            8_000L,
            30_000L,
            30_000L,
            30_000L,
            30_000L,
            30_000L,
            30_000L,
        )
        val actual = (1..Protocol.MAX_RECONNECT_ATTEMPTS).map { Protocol.reconnectDelayMs(it) }
        assertEquals(expected, actual)
    }

    @Test
    fun reconnectStopsAtTenAttempts() {
        assertEquals(10, Protocol.MAX_RECONNECT_ATTEMPTS)
        assertEquals(30_000L, Protocol.reconnectDelayMs(10))
    }

    @Test
    fun bikeUuidsAndReplayFrameAreConfigured() {
        assertEquals(
            "4d87b1ea-528b-4798-b002-e2e1442a2e86",
            Protocol.ADVERTISED_SERVICE_UUID.toString(),
        )
        assertEquals(
            "8536e103-6771-4d4b-9702-287cb5e1340f",
            Protocol.DATA_SERVICE_UUID.toString(),
        )
        assertEquals(
            "d2e23443-f1ad-4293-a70b-a9fd163f7b00",
            Protocol.WRITE_CHARACTERISTIC_UUID.toString(),
        )
        assertEquals(
            "6c060578-d1d9-460a-b86f-eb97f01b2227",
            Protocol.NOTIFY_CHARACTERISTIC_UUID.toString(),
        )
        assertTrue(Protocol.isBikeConfigured)
        assertTrue(Protocol.isReplayFrameReady)
        assertEquals(Protocol.COMMAND_REQUEST_PHONE_SCREEN.toByte(), Protocol.REPLAY_FRAME[0])
    }

    @Test
    fun crc16ArcMatchesStandardCheckValue() {
        assertEquals(0xBB3D, SabProtocol.crc16Arc("123456789".toByteArray()))
        assertEquals(0x0140, SabProtocol.crc16Arc(byteArrayOf(0x03)))
        assertArrayEquals(byteArrayOf(0x40, 0x01), SabProtocol.crc16Le(byteArrayOf(0x03)))
    }

    @Test
    fun validationFrameIsAesEncryptedPayloadWithCrc() {
        val key = ByteArray(16) { (it + 1).toByte() }
        val frame = SabProtocol.validationFrame(key)
        assertEquals(18, frame.size)
        assertEquals(Protocol.SECURITY_CMD_VALIDATION.toByte(), frame[0])
        assertEquals(0x00.toByte(), frame[1])

        val cipherText = frame.copyOfRange(2, frame.size)
        val plain = SabProtocol.aesEcbDecrypt(key, cipherText)
        assertNotNull(plain)
        assertEquals(3, plain!!.size)
        assertEquals(0x03.toByte(), plain[0])
        assertArrayEquals(byteArrayOf(0x40, 0x01), plain.copyOfRange(1, 3))
    }

    @Test
    fun validationResponseParsesCounter() {
        val key = ByteArray(16) { 0x11 }
        val plain = byteArrayOf(0x01, 0x34, 0x12, 0x00, 0x00)
        val response = byteArrayOf(0x00, 0x00) + SabProtocol.aesEcbEncrypt(key, plain)
        val parsed = SabProtocol.parseValidationResponse(response, key)
        assertNotNull(parsed)
        assertEquals(0x1234, parsed!!.counter)
        assertNull(SabProtocol.parseValidationResponse(response, ByteArray(16)))
    }

    @Test
    fun aesKeyExtractionChecksCrc() {
        val key = ByteArray(16) { (0xA0 + it).toByte() }
        val plain = ByteArray(128)
        key.copyInto(plain, destinationOffset = 110)
        SabProtocol.crc16Le(key).copyInto(plain, destinationOffset = 126)
        assertArrayEquals(key, SabProtocol.extractAesKey(plain))

        plain[127] = (plain[127].toInt() xor 0xFF).toByte()
        assertNull(SabProtocol.extractAesKey(plain))
    }

    @Test
    fun assignmentFramesMatchRoadSyncLayout() {
        val frames = SabProtocol.assignmentFrames(startId = 1)
        assertEquals(28, frames.size) // 10 buttons + 17 colours + end

        assertArrayEquals(
            byteArrayOf(0x01, 0x01, 0x00, 0x05, 0x01, 0x07, 0x80.toByte(), 0x00),
            frames[0].bytes,
        )
        assertArrayEquals(
            byteArrayOf(0x01, 0x02, 0x00, 0x06, 0x01, 0x07, 0x81.toByte(), 0x00),
            frames[1].bytes,
        )
        assertArrayEquals(
            byteArrayOf(0x01, 0x03, 0x00, 0x01, 0x02),
            frames[2].bytes,
        )
        // First colour is slot 2 (NEGATIVE).
        assertArrayEquals(
            byteArrayOf(0x02, 0x0B, 0x00, 0x02, 0xD6.toByte(), 0x47, 0x47),
            frames[10].bytes,
        )
        // Last colour is slot 18 (GREY_DARK).
        assertArrayEquals(
            byteArrayOf(0x02, 0x1B, 0x00, 0x12, 0x27, 0x27, 0x27),
            frames[26].bytes,
        )
        assertArrayEquals(byteArrayOf(0x03), frames[27].bytes)
    }

    @Test
    fun parseAssignmentResultAndReceipt() {
        val assignment = SabProtocol.parseAssignmentResult(
            byteArrayOf(0x01, 0x05, 0x00, 0x0D),
        )
        assertNotNull(assignment)
        assertEquals(1, assignment!!.command)
        assertEquals(5, assignment.requestId)
        assertEquals(13, assignment.status)

        val receipt = SabProtocol.parseReceipt(byteArrayOf(0x0A, 0x01, 0x01))
        assertNotNull(receipt)
        assertEquals(0x0A, receipt!!.command)
        assertEquals(1, receipt.requestId)
        assertEquals(1, receipt.status)
        assertNull(receipt.errorPosition)
    }

    @Test
    fun hexDumpHasOffsetAsciiAndLines() {
        val shortDump = DebugFormat.hexDump("HNESS".toByteArray())
        val shortLine = shortDump.lines().single()
        assertTrue(shortLine.startsWith("0000  48 4E 45 53 53"))
        assertTrue(shortLine.endsWith("HNESS"))

        val frameDump = DebugFormat.hexDump(ByteArray(30) { it.toByte() })
        val lines = frameDump.lines()
        assertEquals(4, lines.size)
        assertTrue(lines.last().startsWith("0018  "))
    }
}
