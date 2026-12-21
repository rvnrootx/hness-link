package com.hnesslink

import com.hnesslink.nav.NavigationInfo
import java.text.Normalizer

/**
 * Builds the experimental Honda SAB live-screen frame for navigation text.
 *
 * Layout (from RoadSync's live screen, unverified on this bike):
 *   01 | requestId | headerBg | text(header)
 *   02 | bodyBg | leftAction | rightAction | contentBg | contentIcon
 *   text(line1) | text(line2)
 *
 * text(s) is 00 when empty, else len | UTF-8 bytes | colour.
 * An action is 00 for none. Colours use the registered slots 13/14/15 (orange
 * family) and 0 (white). No colour above 18 is used.
 */
object NavigationScreen {

    const val MAX_TEXT_CHARS = 30
    private const val WHITE = 0
    private const val ORANGE_LIGHT = 13
    private const val ORANGE = 14
    private const val ORANGE_DARK = 15
    private const val CMD_SCREEN = 0x01
    private const val SCREEN_LIVE_BODY = 0x02

    data class Screen(
        val header: String,
        val line1: String,
        val line2: String,
    ) {
        val key: String get() = "$header|$line1|$line2"
    }

    fun from(info: NavigationInfo): Screen {
        val instruction = sanitize(info.instruction)
        val split = splitInstruction(instruction)
        val distance = sanitize(info.distance)
        val eta = sanitize(info.eta)
        val summary = sanitize(info.tripSummary)
        val secondary = eta.ifEmpty { summary }

        val header = split.first
        val rest = split.second
        val line1: String
        val line2: String
        if (rest.isNotEmpty()) {
            line1 = rest.take(MAX_TEXT_CHARS)
            line2 = listOf(distance, secondary)
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
                .take(MAX_TEXT_CHARS)
        } else {
            line1 = distance.ifEmpty { secondary }.take(MAX_TEXT_CHARS)
            line2 = if (distance.isNotEmpty()) secondary.take(MAX_TEXT_CHARS) else ""
        }
        return Screen(header.take(MAX_TEXT_CHARS), line1, line2)
    }

    fun ended(): Screen = Screen(
        header = "HNESSLINK",
        line1 = "Navigation ended",
        line2 = "",
    )

    fun encode(screen: Screen, requestId: Int): ByteArray {
        val out = ArrayList<Byte>()

        fun put(value: Int) {
            out.add((value and 0xFF).toByte())
        }

        fun putText(text: String, colour: Int) {
            val bytes = sanitize(text).take(MAX_TEXT_CHARS).toByteArray(Charsets.US_ASCII)
            if (bytes.isEmpty()) {
                put(0)
                return
            }
            put(bytes.size)
            for (byte in bytes) put(byte.toInt())
            put(colour)
        }

        put(CMD_SCREEN)
        put(requestId)
        put(ORANGE)
        putText(screen.header, WHITE)
        put(SCREEN_LIVE_BODY)
        put(ORANGE)
        put(0) // left action: none
        put(0) // right action: none
        put(ORANGE_DARK) // content background
        put(0) // content icon: none
        putText(screen.line1, WHITE)
        putText(screen.line2, WHITE)
        return out.toByteArray()
    }

    /** Keep printable ASCII so the dash font can show every character. */
    private fun sanitize(raw: String): String {
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val out = StringBuilder()
        for (ch in normalized) {
            if (Character.getType(ch) == Character.NON_SPACING_MARK.toInt()) continue
            val mapped = when (ch) {
                '·', '•', '–', '—', '|' -> '-'
                '’', '‘' -> '\''
                '“', '”' -> '"'
                '\n', '\r', '\t' -> ' '
                else -> ch
            }
            when {
                mapped.code in 0x20..0x7E -> out.append(mapped)
                mapped.isWhitespace() -> out.append(' ')
            }
        }
        return out.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun splitInstruction(instruction: String): Pair<String, String> {
        if (instruction.length <= MAX_TEXT_CHARS) return instruction to ""
        val window = instruction.substring(0, MAX_TEXT_CHARS)
        val cut = window.lastIndexOf(' ').takeIf { it > 0 } ?: MAX_TEXT_CHARS
        val header = window.substring(0, cut).trim()
        val rest = instruction.substring(cut).trim()
        return header to rest
    }
}
