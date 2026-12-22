package com.hnesslink.nav

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Reads the ongoing Google Maps navigation notification.
 *
 * Google Maps has no public turn-by-turn API. While navigating, it posts an
 * ongoing notification that it updates on every change of distance or
 * instruction. Android exposes that notification through NotificationListenerService.
 *
 * Text can be in the notification extras or inside a custom RemoteViews layout.
 * This parser reads both and turns the lines into [NavigationInfo].
 */
object GoogleMapsNavigationParser {

    const val MAPS_PACKAGE = "com.google.android.apps.maps"
    private const val NAV_CHANNEL = "1_foreground_1"
    private const val EXTRA_PROGRESS_SEGMENTS = "android.progressSegments"

    private val ignoredLines = setOf(
        "google maps",
        "maps",
        "navigation",
        "exit navigation",
        "quitter la navigation",
        "navigatie afsluiten",
        "•",
        "·",
    )

    private val extraKeys = listOf(
        Notification.EXTRA_TITLE,
        Notification.EXTRA_TEXT,
        Notification.EXTRA_BIG_TEXT,
        Notification.EXTRA_SUB_TEXT,
        Notification.EXTRA_INFO_TEXT,
        Notification.EXTRA_SUMMARY_TEXT,
    )

    private val separator = Regex("""\s+[\p{Punct}·•‧・–—|]+\s+""")
    private val clock = Regex("""\b\d{1,2}[:.]\d{2}(\s*[AaPp][Mm])?\b""")
    private val duration = Regex(
        """\d+\s*(h|hr|hrs|hour|hours|min|mins|minute|minutes)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val etaWords = Regex("""(?i)\b(arrive|arrival|eta|by|at)\b""")
    private val nonLetter = Regex("""[^\p{L}]""")
    private val distanceToken = Regex(
        """^[0-9][0-9.,]*\s*(km|m|mi|ft|yd)$""",
        RegexOption.IGNORE_CASE,
    )
    private val inlineDistance = Regex(
        """^([0-9][0-9.,]*\s*(?:km|m|mi|ft|yd))\b\s*(?:[·•|–—-]\s*)?(.*)$""",
        RegexOption.IGNORE_CASE,
    )

    fun isFromMaps(sbn: StatusBarNotification?): Boolean =
        sbn != null && sbn.packageName == MAPS_PACKAGE

    fun isNavigation(sbn: StatusBarNotification?): Boolean {
        if (!isFromMaps(sbn)) return false
        val notification = sbn?.notification ?: return false
        if (notification.category == Notification.CATEGORY_NAVIGATION) return true
        val channel = notification.channelId.orEmpty()
        return channel == NAV_CHANNEL || channel.contains("navigation", ignoreCase = true)
    }

    fun parse(context: Context, sbn: StatusBarNotification): NavigationInfo? {
        val notification = sbn.notification ?: return null
        val lines = LinkedHashSet<String>()

        notification.extras?.let { extras ->
            for (key in extraKeys) addLine(lines, extras.getCharSequence(key))
        }

        // Google Maps mostly uses a custom notification layout. Read its TextViews too.
        try {
            val mapsContext = context.createPackageContext(
                sbn.packageName,
                Context.CONTEXT_IGNORE_SECURITY,
            )
            val builder = Notification.Builder.recoverBuilder(context, notification)
            val views = builder.createBigContentView() ?: builder.createContentView()
            if (views != null) {
                val inflater = mapsContext.getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
                val group = inflater.inflate(views.layoutId, null) as? ViewGroup
                if (group != null) {
                    @Suppress("DEPRECATION")
                    views.reapply(mapsContext, group)
                    collectText(group, lines)
                }
            }
        } catch (_: Throwable) {
            // Extras still work when the custom layout cannot be inflated.
        }

        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return null

        val progressDistance = distanceFromProgress(notification.extras)
        return parseLines(cleaned, progressDistance)
    }

    private fun collectText(view: View, lines: MutableSet<String>) {
        when (view) {
            is TextView -> addLine(lines, view.text)
            is ViewGroup -> {
                for (i in 0 until view.childCount) collectText(view.getChildAt(i), lines)
            }
        }
    }

    private fun addLine(into: MutableSet<String>, text: CharSequence?) {
        val value = text?.toString()?.replace('\n', ' ')?.trim().orEmpty()
        if (value.isNotEmpty() && value.lowercase() !in ignoredLines) into.add(value)
    }

    internal fun parseLines(lines: List<String>, progressDistance: String): NavigationInfo? {
        var distance = ""
        var instruction = ""
        var timeRemain = ""
        var distRemain = ""
        var eta = ""
        var rerouting = false

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.contains("rerout", ignoreCase = true) ||
                line.contains("recalcul", ignoreCase = true)
            ) {
                rerouting = true
            }

            val inline = inlineDistance.matchEntire(line)
            if (inline != null) {
                val rest = inline.groupValues[2].trim()
                if (rest.isNotEmpty()) {
                    if (distance.isEmpty()) distance = inline.groupValues[1].replace(" ", "")
                    if (instruction.isEmpty()) instruction = rest
                    continue
                }
            }

            val parts = line.split(separator).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size >= 2) {
                val hasClock = parts.any { clock.containsMatchIn(it) }
                val hasDuration = parts.any { duration.containsMatchIn(it) }
                val hasDistance = parts.any { isDistance(it) }
                if (hasClock || (hasDuration && hasDistance)) {
                    for (part in parts) {
                        val partClock = clock.find(part)?.value
                        when {
                            partClock != null && eta.isEmpty() -> eta = partClock
                            isDistance(part) && distRemain.isEmpty() -> distRemain = part
                            duration.containsMatchIn(part) && timeRemain.isEmpty() -> timeRemain = part
                        }
                    }
                    // The instruction can share the line with trip info.
                    if (instruction.isEmpty()) {
                        val instructionParts = parts.filter { part ->
                            clock.find(part) == null &&
                                !isDistance(part) &&
                                !duration.containsMatchIn(part)
                        }
                        if (instructionParts.isNotEmpty()) {
                            instruction = instructionParts.joinToString(" ")
                        }
                    }
                    continue
                }
                if (isDistance(parts[0]) && !isDistance(parts[1])) {
                    if (distance.isEmpty()) distance = parts[0]
                    if (instruction.isEmpty()) instruction = parts.drop(1).joinToString(" ")
                    continue
                }
            }

            val lineClock = etaOnly(line)
            when {
                isDistance(line) -> if (distance.isEmpty()) distance = line
                lineClock != null -> if (eta.isEmpty()) eta = lineClock
                isDurationOnly(line) -> if (timeRemain.isEmpty()) timeRemain = line
                else -> if (instruction.isEmpty()) instruction = line
            }
        }

        if (rerouting && instruction.isEmpty()) instruction = "Rerouting..."
        if (distance.isEmpty()) {
            distance = progressDistance.ifEmpty { distRemain }
        }
        if (instruction.isEmpty()) return null

        val summary = listOf(timeRemain, distRemain)
            .filter { it.isNotBlank() }
            .joinToString(" · ")

        return NavigationInfo(
            instruction = instruction,
            distance = distance,
            eta = eta,
            tripSummary = summary,
            voiceOnly = !GenericNavigationParser.looksLikeTurn(instruction),
        )
    }

    private fun etaOnly(text: String): String? {
        val match = clock.find(text) ?: return null
        val rest = (text.substring(0, match.range.first) + text.substring(match.range.last + 1))
            .replace(etaWords, " ")
            .replace(nonLetter, " ")
            .trim()
        return if (rest.isEmpty()) match.value else null
    }

    private fun isDurationOnly(text: String): Boolean {
        if (!duration.containsMatchIn(text)) return false
        return duration
            .replace(text, " ")
            .replace(nonLetter, " ")
            .trim()
            .isEmpty()
    }

    private fun isDistance(text: String): Boolean =
        distanceToken.matches(text.trim())

    private fun distanceFromProgress(extras: Bundle?): String {
        if (extras == null) return ""
        val progress = extras.getInt(Notification.EXTRA_PROGRESS, 0)
        val progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val legLength = firstSegmentLength(extras)
        if (legLength > 0) {
            val covered = if (progress > 0 && progress < legLength) progress else 0
            return prettyDistance(legLength - covered)
        }
        if (progressMax > 0 && progress in 1 until progressMax) {
            return prettyDistance(progressMax - progress)
        }
        return ""
    }

    @Suppress("DEPRECATION")
    private fun firstSegmentLength(extras: Bundle): Int {
        return try {
            val segments: ArrayList<*>? = extras.getParcelableArrayList<Bundle>(EXTRA_PROGRESS_SEGMENTS)
            val first = segments?.firstOrNull() as? Bundle ?: return -1
            val length = first.getInt("length", -1)
            if (length > 0 && length < 5_000_000) length else -1
        } catch (_: Throwable) {
            -1
        }
    }

    private fun prettyDistance(meters: Int): String {
        if (meters < 0) return ""
        if (meters < 1000) {
            val rounded = if (meters <= 50) meters else (meters / 10) * 10
            return "$rounded m"
        }
        if (meters >= 10_000) {
            val km = Math.round(meters / 1000.0)
            return "$km km"
        }
        return String.format(java.util.Locale.US, "%.1f km", meters / 1000.0)
    }
}
