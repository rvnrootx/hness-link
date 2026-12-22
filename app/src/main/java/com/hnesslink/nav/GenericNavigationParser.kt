package com.hnesslink.nav

/**
 * Reads turn guidance from navigation notifications of other map apps.
 *
 * RoadSync works with any map app that posts navigation notifications. When a
 * notification has a turn instruction (for example "Turn right onto MG Road"),
 * HnessLink shows the turn. When an app only posts a distance or a street name
 * (the turn is only a bitmap or voice), HnessLink uses voice-only mode and
 * never shows a guessed turn arrow.
 */
object GenericNavigationParser {

    private val ignoredLines = setOf(
        "",
        "maps",
        "google maps",
        "organic maps",
        "navigation",
        "navigating",
        "waze",
        "map",
        "route",
    )

    private val turnWord = Regex(
        """(?i)\b(turn|left|right|straight|continue|head|keep|exit|merge|roundabout|rotary|u-turn|uturn|ramp|follow|toward|onto|take|arrive|destination|slight|sharp|bear|veer|north|south|east|west)\b""",
    )

    private val distanceLine = Regex(
        """^\s*[0-9][0-9.,]*\s*(km|m|mi|ft|yd)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** True when the text looks like a real turn instruction, not just a street or app name. */
    fun looksLikeTurn(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty() || clean.lowercase() in ignoredLines) return false
        return turnWord.containsMatchIn(clean)
    }

    /** Parses title and text lines from any map app notification. Never guesses a turn. */
    fun parse(
        title: String,
        text: String,
        bigText: String = "",
        subText: String = "",
        infoText: String = "",
        source: String,
    ): NavigationInfo? {
        val lines = listOf(title, text, bigText, subText, infoText)
            .map { it.replace('\n', ' ').trim() }
            .filter { it.isNotEmpty() && it.lowercase() !in ignoredLines }
            .distinct()
        if (lines.isEmpty()) return null

        val parsed = try {
            GoogleMapsNavigationParser.parseLines(lines, "")
        } catch (_: Throwable) {
            null
        }
        val candidate = parsed?.instruction?.trim().orEmpty()
        if (parsed != null && looksLikeTurn(candidate)) {
            return parsed.copy(source = source, voiceOnly = false)
        }

        val distance = parsed?.distance?.takeIf { it.isNotBlank() }
            ?: lines.firstOrNull { distanceLine.containsMatchIn(it) }
                ?.let { distanceLine.find(it)?.value?.trim() }
                .orEmpty()
        val instruction = candidate.takeIf { it.isNotBlank() } ?: lines.firstOrNull().orEmpty()
        if (distance.isBlank() && instruction.isBlank()) return null
        return NavigationInfo(
            instruction = instruction,
            distance = distance,
            eta = parsed?.eta.orEmpty(),
            tripSummary = parsed?.tripSummary.orEmpty(),
            source = source,
            voiceOnly = true,
        )
    }
}
