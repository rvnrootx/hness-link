package com.hnesslink.obd

/**
 * OBD-II request strings and decoding maths (SAE J1979).
 *
 * The ELM327 runs with spaces off (ATS0), so a typical reply is "410C1AF8":
 * 41 = positive reply to mode 01, 0C = PID, then the data bytes.
 *
 * Note on the PIDs: the live values use the standard SAE PIDs
 *   010C RPM, 010D speed, 0105 coolant temperature, 012F fuel level,
 *   0142 control module voltage.
 * (PID 0111 is throttle position, not voltage, so it is not used here.)
 */
object ObdCommand {

    const val RPM = "010C"
    const val SPEED = "010D"
    const val COOLANT = "0105"
    const val FUEL_LEVEL = "012F"
    const val VOLTAGE = "0142"

    val LIVE_PIDS = listOf(RPM, SPEED, COOLANT, FUEL_LEVEL, VOLTAGE)

    const val STORED_DTCS = "03"
    const val PENDING_DTCS = "07"
    const val CLEAR_DTCS = "04"

    /**
     * Returns the data bytes after the positive response header (41 + PID),
     * or null when the reply has no such header (no answer / error).
     */
    fun parsePidData(response: String, pid: String): IntArray? {
        // Accept both the request form ("010C") and the bare PID ("0C").
        val upper = pid.uppercase()
        val barePid = if (upper.length == 4 && upper.startsWith("01")) upper.substring(2) else upper
        val header = "41" + barePid
        for (rawLine in response.uppercase().replace("\r", "\n").split('\n')) {
            val line = rawLine.filter { !it.isWhitespace() }
            val idx = line.indexOf(header)
            if (idx < 0) continue
            val data = line.substring(idx + header.length)
            val hex = data.takeWhile { it in '0'..'9' || it in 'A'..'F' }
            return hex.chunked(2)
                .filter { it.length == 2 }
                .map { it.toInt(16) }
                .toIntArray()
        }
        return null
    }

    /** Decodes one live PID from a raw ELM327 reply. Returns null when it cannot be read. */
    fun decodePid(response: String, pid: String): Float? {
        val data = parsePidData(response, pid) ?: return null
        return when (pid.uppercase()) {
            RPM -> decodeRpm(data)
            SPEED -> decodeSpeed(data)
            COOLANT -> decodeCoolant(data)
            FUEL_LEVEL -> decodeFuelLevel(data)
            VOLTAGE -> decodeVoltage(data)
            else -> null
        }
    }

    /** RPM = ((A * 256) + B) / 4. Data bytes are A, B. */
    fun decodeRpm(data: IntArray): Float? =
        if (data.size >= 2) ((data[0] * 256) + data[1]) / 4f else null

    /** Vehicle speed = A km/h. */
    fun decodeSpeed(data: IntArray): Float? =
        if (data.isNotEmpty()) data[0].toFloat() else null

    /** Coolant temperature = A - 40 degrees C. */
    fun decodeCoolant(data: IntArray): Float? =
        if (data.isNotEmpty()) (data[0] - 40).toFloat() else null

    /** Fuel level = A * 100 / 255 percent. */
    fun decodeFuelLevel(data: IntArray): Float? =
        if (data.isNotEmpty()) data[0] * 100f / 255f else null

    /** Control module voltage = ((A * 256) + B) / 1000 volts. */
    fun decodeVoltage(data: IntArray): Float? =
        if (data.size >= 2) ((data[0] * 256) + data[1]) / 1000f else null
}
