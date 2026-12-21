package com.hnesslink

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Honda SAB wire format helpers: CRC, RSA key exchange, AES validation,
 * assignments and result parsing.
 *
 * Source: Honda RoadSync 26.12.20 decompiled code (aa2, ane, caf, g2f, tre,
 * wdk) and ScooterLink docs/PROTOCOL.md (confirmed on a real PCX 2025).
 */
object SabProtocol {

    const val RSA_MODULUS_BYTES = 128
    const val AES_KEY_BYTES = 16
    private const val AES_KEY_OFFSET = 110
    private const val AES_CRC_OFFSET = 126

    // Button function values (cg0 ordinal + 1 in RoadSync).
    const val FUNCTION_PREVIOUS = 0x01
    const val FUNCTION_NEXT = 0x02
    const val FUNCTION_BACK = 0x03
    const val FUNCTION_SELECT = 0x04
    const val FUNCTION_VOLUME_UP = 0x05
    const val FUNCTION_VOLUME_DOWN = 0x06
    const val FUNCTION_VOLUME_MUTE = 0x07
    const val FUNCTION_MENU = 0x08
    const val FUNCTION_MODE_SAB = 0x09
    const val FUNCTION_MODE_HU = 0x0A

    data class ValidationResult(val counter: Int)

    data class AssignmentResult(
        val command: Int,
        val requestId: Int,
        val status: Int,
        val errorPosition: Int?,
    )

    data class Receipt(
        val command: Int,
        val requestId: Int,
        val status: Int,
        val errorPosition: Int?,
    )

    data class AssignmentFrame(val label: String, val requestId: Int, val bytes: ByteArray)

    private data class ColourSpec(val slot: Int, val name: String, val rgb: ByteArray)

    /** Colour slots 2..18, in the same order as RoadSync. Slots 0 and 1 are white/black. */
    private val COLOURS: List<ColourSpec> = listOf(
        ColourSpec(2, "NEGATIVE", byteArrayOf(0xD6.toByte(), 0x47, 0x47)),
        ColourSpec(3, "POSITIVE", byteArrayOf(0x38, 0xA8.toByte(), 0x43)),
        ColourSpec(4, "GREEN_LIGHT", byteArrayOf(0x30, 0x9A.toByte(), 0x87.toByte())),
        ColourSpec(5, "GREEN", byteArrayOf(0x24, 0x73, 0x65)),
        ColourSpec(6, "GREEN_DARK", byteArrayOf(0x0B, 0x27, 0x22)),
        ColourSpec(7, "PURPLE_LIGHT", byteArrayOf(0x78, 0x46, 0xA3.toByte())),
        ColourSpec(8, "PURPLE", byteArrayOf(0x57, 0x32, 0x7A)),
        ColourSpec(9, "PURPLE_DARK", byteArrayOf(0x27, 0x16, 0x37)),
        ColourSpec(10, "BLUE_LIGHT", byteArrayOf(0x45, 0x7A, 0xB1.toByte())),
        ColourSpec(11, "BLUE", byteArrayOf(0x34, 0x5C, 0x86.toByte())),
        ColourSpec(12, "BLUE_DARK", byteArrayOf(0x12, 0x1F, 0x2C)),
        ColourSpec(13, "ORANGE_LIGHT", byteArrayOf(0xD8.toByte(), 0x84.toByte(), 0x2B)),
        ColourSpec(14, "ORANGE", byteArrayOf(0xAA.toByte(), 0x69, 0x27)),
        ColourSpec(15, "ORANGE_DARK", byteArrayOf(0x4C, 0x28, 0x0A)),
        ColourSpec(16, "GREY_LIGHT", byteArrayOf(0x71, 0x71, 0x71)),
        ColourSpec(17, "GREY", byteArrayOf(0x4B, 0x4B, 0x4B)),
        ColourSpec(18, "GREY_DARK", byteArrayOf(0x27, 0x27, 0x27)),
    )

    /** CRC-16/ARC: reflected polynomial 0xA001, initial value 0. */
    fun crc16Arc(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 1) != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }

    /** CRC-16/ARC written little-endian (low byte first). */
    fun crc16Le(data: ByteArray): ByteArray {
        val crc = crc16Arc(data)
        return byteArrayOf((crc and 0xFF).toByte(), ((crc ushr 8) and 0xFF).toByte())
    }

    fun generateRsaKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(RSAKeyGenParameterSpec(1024, RSAKeyGenParameterSpec.F4))
        return generator.generateKeyPair()
    }

    /** Unsigned big-endian modulus, exactly 128 bytes. */
    fun rsaModulusBytes(publicKey: RSAPublicKey): ByteArray {
        val raw = publicKey.modulus.toByteArray()
        val unsigned = if (raw.size > 1 && raw[0] == 0.toByte()) {
            raw.copyOfRange(1, raw.size)
        } else {
            raw
        }
        require(unsigned.size <= RSA_MODULUS_BYTES) {
            "RSA modulus is ${unsigned.size} bytes, expected at most $RSA_MODULUS_BYTES"
        }
        if (unsigned.size == RSA_MODULUS_BYTES) return unsigned
        return ByteArray(RSA_MODULUS_BYTES - unsigned.size) + unsigned
    }

    /** Security.ControlPoint key exchange frame: 0x02 || RSA-1024 modulus (129 bytes). */
    fun keyExchangeFrame(publicKey: RSAPublicKey): ByteArray =
        byteArrayOf(Protocol.SECURITY_CMD_KEY_EXCHANGE.toByte()) + rsaModulusBytes(publicKey)

    /** Raw RSA decrypt (no padding). Returns null if the ciphertext is not 128 bytes or fails. */
    fun rsaRawDecrypt(privateKey: RSAPrivateKey, cipherText: ByteArray): ByteArray? {
        if (cipherText.size != RSA_MODULUS_BYTES) return null
        return try {
            val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, privateKey)
            cipher.doFinal(cipherText)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * From the 128-byte RSA plaintext: [110..126) = AES-128 key,
     * [126..128) = CRC-16/ARC of the key, little-endian.
     */
    fun extractAesKey(plain: ByteArray): ByteArray? {
        if (plain.size < AES_CRC_OFFSET + 2) return null
        val key = plain.copyOfRange(AES_KEY_OFFSET, AES_KEY_OFFSET + AES_KEY_BYTES)
        val crc = plain.copyOfRange(AES_CRC_OFFSET, AES_CRC_OFFSET + 2)
        return if (crc.contentEquals(crc16Le(key))) key else null
    }

    fun aesEcbEncrypt(key: ByteArray, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(plain)
    }

    fun aesEcbDecrypt(key: ByteArray, data: ByteArray): ByteArray? {
        return try {
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
            cipher.doFinal(data)
        } catch (_: Exception) {
            try {
                val cipher = Cipher.getInstance("AES/ECB/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
                cipher.doFinal(data)
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Validation frame written to Security.ControlPoint:
     * 0x01 0x00 || AES-128-ECB-PKCS7(key, 0x03 || CRC16(0x03)).
     */
    fun validationFrame(key: ByteArray): ByteArray {
        require(key.size == AES_KEY_BYTES) { "AES key must be $AES_KEY_BYTES bytes" }
        val payloadByte = byteArrayOf(Protocol.VALIDATION_PAYLOAD.toByte())
        val plain = payloadByte + crc16Le(payloadByte)
        val encrypted = aesEcbEncrypt(key, plain)
        return byteArrayOf(Protocol.SECURITY_CMD_VALIDATION.toByte(), 0x00) + encrypted
    }

    /**
     * Response from Security.DataSource: drop the first 2 bytes, AES-decrypt,
     * expect 0x01 followed by a 4-byte little-endian counter.
     */
    fun parseValidationResponse(response: ByteArray, key: ByteArray): ValidationResult? {
        if (response.size <= 2) return null
        val body = response.copyOfRange(2, response.size)
        val plain = aesEcbDecrypt(key, body) ?: return null
        if (plain.size < 5 || plain[0] != Protocol.VALIDATION_STATUS_OK.toByte()) return null
        val counter = (plain[1].toInt() and 0xFF) or
            ((plain[2].toInt() and 0xFF) shl 8) or
            ((plain[3].toInt() and 0xFF) shl 16) or
            ((plain[4].toInt() and 0xFF) shl 24)
        return ValidationResult(counter)
    }

    /**
     * All Assignment.Control frames RoadSync sends on every connection:
     * volume up/down, 8 buttons, 17 colour slots (2..18), then the end frame 0x03.
     * Request ids start at [startId] and use little-endian byte order.
     */
    fun assignmentFrames(startId: Int = 1): List<AssignmentFrame> {
        val frames = ArrayList<AssignmentFrame>()
        var nextId = startId

        fun add(command: Int, body: ByteArray, label: String) {
            val id = nextId++
            val idLe = byteArrayOf((id and 0xFF).toByte(), ((id ushr 8) and 0xFF).toByte())
            frames += AssignmentFrame(label, id, byteArrayOf(command.toByte(), idLe[0], idLe[1]) + body)
        }

        add(
            Protocol.ASSIGNMENT_CMD_FUNCTION,
            byteArrayOf(
                FUNCTION_VOLUME_UP.toByte(),
                0x01,
                0x07,
                0x80.toByte(),
                0x00,
            ),
            "VOLUME_UP",
        )
        add(
            Protocol.ASSIGNMENT_CMD_FUNCTION,
            byteArrayOf(
                FUNCTION_VOLUME_DOWN.toByte(),
                0x01,
                0x07,
                0x81.toByte(),
                0x00,
            ),
            "VOLUME_DOWN",
        )

        val buttons = listOf(
            FUNCTION_PREVIOUS to "PREVIOUS",
            FUNCTION_NEXT to "NEXT",
            FUNCTION_BACK to "BACK",
            FUNCTION_SELECT to "SELECT",
            FUNCTION_VOLUME_MUTE to "VOLUME_MUTE",
            FUNCTION_MENU to "MENU",
            FUNCTION_MODE_SAB to "MODE_SAB",
            FUNCTION_MODE_HU to "MODE_HU",
        )
        for ((function, label) in buttons) {
            add(
                Protocol.ASSIGNMENT_CMD_FUNCTION,
                byteArrayOf(function.toByte(), Protocol.ASSIGNMENT_FUNCTION_TYPE.toByte()),
                label,
            )
        }

        for (colour in COLOURS) {
            add(
                Protocol.ASSIGNMENT_CMD_COLOUR,
                byteArrayOf(colour.slot.toByte()) + colour.rgb,
                "COLOUR_${colour.name}",
            )
        }

        frames += AssignmentFrame("END", 0, byteArrayOf(Protocol.ASSIGNMENT_CMD_END.toByte()))
        return frames
    }

    fun parseAssignmentResult(bytes: ByteArray): AssignmentResult? {
        if (bytes.size < 4) return null
        val command = bytes[0].toInt() and 0xFF
        val requestId = (bytes[1].toInt() and 0xFF) or ((bytes[2].toInt() and 0xFF) shl 8)
        val status = bytes[3].toInt() and 0xFF
        val errorPosition = if (bytes.size > 4) bytes[4].toInt() and 0xFF else null
        return AssignmentResult(command, requestId, status, errorPosition)
    }

    /** Data.ControlPoint receipt: command | requestId | status [| errorPosition]. */
    fun parseReceipt(bytes: ByteArray): Receipt? {
        if (bytes.size < 3) return null
        val command = bytes[0].toInt() and 0xFF
        val requestId = bytes[1].toInt() and 0xFF
        val status = bytes[2].toInt() and 0xFF
        val errorPosition = if (bytes.size > 3) bytes[3].toInt() and 0xFF else null
        return Receipt(command, requestId, status, errorPosition)
    }

    fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString(separator = "") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }

    fun hexToBytes(hex: String): ByteArray? {
        if (hex.isEmpty() || hex.length % 2 != 0) return null
        return try {
            ByteArray(hex.length / 2) { index ->
                hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
        } catch (_: NumberFormatException) {
            null
        }
    }
}
