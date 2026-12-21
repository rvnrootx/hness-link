package com.hnesslink

import java.util.UUID

/**
 * Every bike-specific value for Phase 1 lives here.
 *
 * Source: Honda RoadSync 26.12.20 (com.honda.ms.dm.sab, Drivemode) decompiled
 * with jadx, plus a GATT walk of the Hness bike ("HONDA BTU ED86").
 *
 * The bike speaks Honda's SAB protocol. The old 30-byte ASCII frame idea
 * (header + type + body + checksum + terminator) does not exist in RoadSync
 * or in this bike's GATT table. See the frame notes below.
 */
object Protocol {

    // ---------------------------------------------------------------------
    // Bike GATT identity
    // ---------------------------------------------------------------------

    /**
     * Vehicle Information service. The bike advertises this 128-bit UUID
     * (AD type 0x07), so it is used as the BLE scan filter. Its
     * characteristics are read-only.
     */
    val ADVERTISED_SERVICE_UUID: UUID? =
        UUID.fromString("4d87b1ea-528b-4798-b002-e2e1442a2e86")
    val VEHICLE_INFO_SERVICE_UUID: UUID =
        UUID.fromString("4d87b1ea-528b-4798-b002-e2e1442a2e86")

    /** Advertised bike name from the scan. Used only for logs. */
    const val ADVERTISED_NAME_PREFIX = "HONDA BTU"

    /**
     * Data Communication service. RoadSync calls this the data channel.
     * The bike has it, with both characteristics below.
     */
    val DATA_SERVICE_UUID: UUID = UUID.fromString("8536e103-6771-4d4b-9702-287cb5e1340f")

    /**
     * Data.ControlPoint: phone -> bike commands, and receipts (notify).
     * Properties on the bike: WRITE_NO_RESPONSE + NOTIFY.
     * Phase 1 uses it as the write characteristic only.
     */
    val WRITE_CHARACTERISTIC_UUID: UUID? =
        UUID.fromString("d2e23443-f1ad-4293-a70b-a9fd163f7b00")

    /**
     * Data.Buttons (function source): bike -> phone switch events.
     * Properties on the bike: NOTIFY. Each press is one byte.
     */
    val NOTIFY_CHARACTERISTIC_UUID: UUID? =
        UUID.fromString("6c060578-d1d9-460a-b86f-eb97f01b2227")

    /** Standard Client Characteristic Configuration descriptor (CCCD). */
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    /** Other Honda SAB services seen on the bike. Not used in Phase 1. */
    val ASSIGNMENT_SERVICE_UUID: UUID =
        UUID.fromString("f0746e98-61d6-4570-be7e-7635c65c21cb")
    val ASSIGNMENT_CONTROL_UUID: UUID =
        UUID.fromString("4f5fbe6b-474b-4820-833f-95bfbf525d9f")
    val SECURITY_SERVICE_UUID: UUID =
        UUID.fromString("592c1017-9c7b-4a35-aba6-f268592fb8fc")
    val SECURITY_CONTROL_UUID: UUID =
        UUID.fromString("4fa28b27-6938-48f8-980e-7c7c9acc6c1e")
    val SECURITY_DATA_SOURCE_UUID: UUID =
        UUID.fromString("ebb3656f-03a5-44ce-a22c-70cfccf5e247")
    val SECURITY_STATUS_UUID: UUID =
        UUID.fromString("a65b7152-589e-4933-a426-8f729bfad439")

    /** Firmware update service. Never write to it. */
    val DFU_SERVICE_UUID: UUID = UUID.fromString("0ea1bd92-5c48-41ad-9b8f-70da1bd08f35")

    /** Data.DrivingInfo characteristic. Not present on this bike. */
    val DRIVING_INFO_CHARACTERISTIC_UUID: UUID =
        UUID.fromString("bb1d5836-bf35-11ed-afa1-0242ac120002")

    // ---------------------------------------------------------------------
    // Frame layout (Honda SAB protocol)
    // ---------------------------------------------------------------------

    /**
     * There is no fixed 30-byte frame and there is no checksum on SAB data
     * frames. Each message starts with a command byte and a request id:
     *
     *   Data.ControlPoint request: command | requestId | payload...
     *   Data.ControlPoint receipt: command | requestId | status [| errorPosition]
     *
     * status 0x01 = OK. Command bytes found in RoadSync:
     *   0x01 = screen, 0x02 = pop-up, 0x03 = active indicators,
     *   0x0A = request phone screen (SAB mode), 0x0B = firmware update (never send).
     *
     * Assignment.Control frames use 16-bit little-endian ids:
     *   0x01 | idLo | idHi | function | 0x02           (button function)
     *   0x01 | idLo | idHi | 0x05|0x06 | 01 07 80|81 00 (volume up/down)
     *   0x02 | idLo | idHi | slot | R G B              (colour slot)
     *   0x03                                            (end of assignments)
     *
     * Security handshake uses AES-128-ECB and CRC-16/ARC (poly 0xA001,
     * init 0, little-endian) only for key setup and validation:
     *   Key exchange (Security.ControlPoint): 0x02 | RSA-1024 modulus (128 B BE)
     *   Key response (Security.DataSource, 128 B): raw-RSA decrypt; [110..126) = AES key,
     *       [126..128) = CRC16(AES key) little-endian
     *   Validation (Security.ControlPoint): 0x01 0x00 | AES-ECB-PKCS7(key, 0x03 | CRC16(0x03))
     *   Validation response (Security.DataSource): [2 prefix bytes] | AES-ECB-PKCS7(text)
     *       where text = 0x01 | 4-byte little-endian counter
     *
     * Screen text fields: len | UTF-8 bytes | colour, up to 30 characters.
     */
    const val MAX_SCREEN_TEXT_CHARS = 30

    // Security handshake commands (Security.ControlPoint).
    const val SECURITY_CMD_KEY_EXCHANGE = 0x02
    const val SECURITY_CMD_VALIDATION = 0x01
    const val VALIDATION_PAYLOAD = 0x03
    const val VALIDATION_STATUS_OK = 0x01
    const val SECURITY_STATUS_KEY_PRESENT = 0x01

    // Assignment.Control frame commands and statuses.
    const val ASSIGNMENT_CMD_FUNCTION = 0x01
    const val ASSIGNMENT_CMD_COLOUR = 0x02
    const val ASSIGNMENT_CMD_END = 0x03
    const val ASSIGNMENT_FUNCTION_TYPE = 0x02
    const val ASSIGNMENT_STATUS_OK = 0x01
    const val ASSIGNMENT_STATUS_ALREADY_REGISTERED = 0x0D
    const val ASSIGNMENT_RESULT_TIMEOUT_MS = 3_000L

    /** Data.ControlPoint command: ask the dash to switch to the phone screen. */
    const val COMMAND_REQUEST_PHONE_SCREEN = 0x0A

    /** Data.ControlPoint command: firmware update. Never send. */
    const val COMMAND_FIRMWARE_UPDATE = 0x0B

    /**
     * One real RoadSync request used by the "Replay frame" debug button:
     * REQUEST_SAB_MODE (0x0A) with requestId 0x01, sent to Data.ControlPoint.
     * Source: RoadSync w29.i(), "new byte[]{10, (byte) (i & 255)}".
     */
    val REPLAY_FRAME: ByteArray = byteArrayOf(0x0A, 0x01)

    // ---------------------------------------------------------------------
    // MTU, timeouts and scan window
    // ---------------------------------------------------------------------

    /**
     * Minimum MTU for setup: a 128-byte Security.DataSource read needs
     * MTU >= 131, and the 129-byte key exchange write needs MTU >= 132.
     */
    const val MINIMUM_MTU = 132

    /** MTU requested after connect. RoadSync requests 247; the bike accepted 64 before. */
    const val REQUESTED_MTU = 247

    const val SCAN_TIMEOUT_MS = 12_000L
    const val RECONNECT_SCAN_TIMEOUT_MS = 8_000L
    const val CONNECT_TIMEOUT_MS = 10_000L
    const val GATT_OPERATION_TIMEOUT_MS = 8_000L

    // ---------------------------------------------------------------------
    // Auto-reconnect policy
    // ---------------------------------------------------------------------

    const val MAX_RECONNECT_ATTEMPTS = 10

    /** Delays before attempts 1, 2, 3 and 4. Later attempts use [RECONNECT_POLL_MS]. */
    val RECONNECT_BACKOFF_MS: LongArray = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L)
    const val RECONNECT_POLL_MS = 30_000L

    /** Delay before [attempt], where attempt is 1-based. */
    fun reconnectDelayMs(attempt: Int): Long {
        require(attempt >= 1) { "attempt must be >= 1" }
        return RECONNECT_BACKOFF_MS.getOrElse(attempt - 1) { RECONNECT_POLL_MS }
    }

    // ---------------------------------------------------------------------
    // Debug log
    // ---------------------------------------------------------------------

    const val MAX_DEBUG_ENTRIES = 300

    val isBikeConfigured: Boolean
        get() = ADVERTISED_SERVICE_UUID != null &&
            WRITE_CHARACTERISTIC_UUID != null &&
            NOTIFY_CHARACTERISTIC_UUID != null

    val isReplayFrameReady: Boolean
        get() = REPLAY_FRAME.isNotEmpty()
}
