package com.hnesslink.obd

import com.hnesslink.ble.LogDirection
import com.hnesslink.model.Dtc
import com.hnesslink.util.Logger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/**
 * Reads stored (mode 03) and pending (mode 07) trouble codes and clears them
 * (mode 04). Uses the same [Mutex] as the live poller so commands never mix.
 */
class DtcReader(
    private val link: ObdLink,
    private val mutex: Mutex,
) {

    suspend fun readStored(): List<Dtc> = readMode(ObdCommand.STORED_DTCS, "43", pending = false)

    suspend fun readPending(): List<Dtc> = readMode(ObdCommand.PENDING_DTCS, "47", pending = true)

    suspend fun clear(): Boolean {
        val response = exchange(ObdCommand.CLEAR_DTCS) ?: return false
        val ok = response.replace(" ", "").uppercase(Locale.US).contains("44")
        Logger.info("OBD clear DTCs (04): ${if (ok) "accepted by ECU" else "no positive 44 reply"}.")
        return ok
    }

    private suspend fun readMode(command: String, positiveHeader: String, pending: Boolean): List<Dtc> {
        val response = exchange(command) ?: return emptyList()
        val codes = parseDtcResponse(response, positiveHeader)
        val dtcs = codes.map { Dtc(code = it, description = DtcDescriptions.describe(it), pending = pending) }
        val kind = if (pending) "pending" else "stored"
        Logger.info("OBD DTC $kind: ${if (dtcs.isEmpty()) "none" else dtcs.joinToString { it.code }}.")
        return dtcs
    }

    private suspend fun exchange(command: String): String? {
        val response = mutex.withLock { link.exchange(command, 2_000L) }
        val clean = response?.replace("\r", " | ")?.replace("\n", " | ")?.trim()?.take(200)
        val direction = if (response == null) LogDirection.ERROR else LogDirection.INFO
        Logger.log(direction, "OBD TX $command -> ${clean ?: "(no response)"}")
        return response
    }

    companion object {
        /**
         * Parses the bytes after the positive header (43 for stored, 47 for
         * pending). Each DTC is two bytes; 00 00 pairs are padding. The reply
         * has no count byte.
         */
        fun parseDtcResponse(response: String, positiveHeader: String): List<String> {
            val codes = ArrayList<String>()
            for (raw in response.uppercase(Locale.US).replace("\r", "\n").split('\n')) {
                val line = raw.filter { !it.isWhitespace() }
                val idx = line.indexOf(positiveHeader)
                if (idx < 0) continue
                val hex = line.substring(idx + positiveHeader.length)
                    .takeWhile { it in '0'..'9' || it in 'A'..'F' }
                val bytes = hex.chunked(2).filter { it.length == 2 }.map { it.toInt(16) }
                var i = 0
                while (i + 1 < bytes.size) {
                    val a = bytes[i]
                    val b = bytes[i + 1]
                    if (a == 0 && b == 0) {
                        i += 2
                        continue
                    }
                    codes += formatDtc(a, b)
                    i += 2
                }
            }
            return codes.distinct()
        }

        /** Two DTC bytes to the standard code text, for example 01 3F -> P013F. */
        fun formatDtc(first: Int, second: Int): String {
            val system = when ((first shr 6) and 0x03) {
                0 -> 'P'
                1 -> 'C'
                2 -> 'B'
                else -> 'U'
            }
            val digit1 = (first shr 4) and 0x03
            val digit2 = first and 0x0F
            return String.format(Locale.US, "%c%d%X%02X", system, digit1, digit2, second)
        }
    }
}
