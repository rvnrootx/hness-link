package com.hnesslink.ble

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class LogDirection { TX, RX, INFO, ERROR }

data class DebugLogEntry(
    val id: Long,
    val timestampMs: Long,
    val direction: LogDirection,
    val label: String,
    val payload: ByteArray? = null,
)

object DebugFormat {
    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US).withZone(ZoneId.systemDefault())

    fun timestamp(timestampMs: Long): String =
        timeFormatter.format(Instant.ofEpochMilli(timestampMs))

    /** 8 bytes per line with offset and printable ASCII. */
    fun hexDump(bytes: ByteArray): String {
        if (bytes.isEmpty()) return "(no bytes)"

        val out = StringBuilder()
        var offset = 0
        while (offset < bytes.size) {
            val end = minOf(offset + 8, bytes.size)
            if (offset > 0) out.append('\n')

            out.append(String.format(Locale.US, "%04X  ", offset))
            for (i in offset until offset + 8) {
                if (i < end) {
                    out.append(String.format(Locale.US, "%02X ", bytes[i].toInt() and 0xFF))
                } else {
                    out.append("   ")
                }
            }

            out.append(' ')
            for (i in offset until end) {
                val value = bytes[i].toInt() and 0xFF
                out.append(if (value in 0x20..0x7E) value.toChar() else '.')
            }
            offset = end
        }
        return out.toString()
    }

    fun delay(delayMs: Long): String = when {
        delayMs < 1_000L -> "$delayMs ms"
        delayMs % 1_000L == 0L -> "${delayMs / 1_000L} s"
        else -> String.format(Locale.US, "%.1f s", delayMs / 1_000.0)
    }
}
