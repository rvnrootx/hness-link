package com.hnesslink.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Unit conversions and date formatting shared by the redesigned UI. */
object Formatters {
    private const val KM_TO_MI = 0.621371
    private const val KMH_TO_MPH = 0.621371
    private const val KM_PER_L_TO_US_MPG = 2.35215
    private const val L_TO_US_GAL = 0.264172

    fun kmToMiles(km: Float): Float = (km * KM_TO_MI).toFloat()
    fun metersToMiles(meters: Float): Float = (meters / 1000f * KM_TO_MI).toFloat()
    fun kmhToMph(kmh: Float): Float = (kmh * KMH_TO_MPH).toFloat()
    fun cToF(c: Double): Double = c * 9.0 / 5.0 + 32.0
    fun litresToUsGallons(litres: Float): Float = (litres * L_TO_US_GAL).toFloat()
    fun kmPerLitreToMpg(kmPerLitre: Double): Double = kmPerLitre * KM_PER_L_TO_US_MPG
    fun windKmhToMph(kmh: Double): Double = kmh * KMH_TO_MPH

    fun miles(meters: Float): String = String.format(Locale.US, "%.1f", metersToMiles(meters))
    fun milesNoDecimal(meters: Float): String = String.format(Locale.US, "%.0f", metersToMiles(meters))
    fun mph(kmh: Float): String = String.format(Locale.US, "%.0f", kmhToMph(kmh))
    fun litres(litres: Float): String = String.format(Locale.US, "%.2f", litres)
    fun tempF(c: Double): String = String.format(Locale.US, "%.0f°", cToF(c))
    fun windMph(kmh: Double): String = String.format(Locale.US, "%.0f", windKmhToMph(kmh))
    fun mpg(kmPerLitre: Double?): String =
        if (kmPerLitre == null) "–" else String.format(Locale.US, "%.1f", kmPerLitreToMpg(kmPerLitre))

    fun durationHms(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    }

    /** Short ride duration, for example "18h 24m" or "42m". */
    fun durationShort(ms: Long): String {
        val totalMinutes = (ms / 60_000L).coerceAtLeast(0L)
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    fun dateTime(ms: Long): String =
        SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.US).format(Date(ms))

    fun longDate(ms: Long): String =
        SimpleDateFormat("MMMM d, yyyy", Locale.US).format(Date(ms))

    /** Ride duration as h:mm (for example "2:01"). */
    fun durationHm(ms: Long): String {
        val totalMinutes = (ms / 60_000L).coerceAtLeast(0L)
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return String.format(Locale.US, "%d:%02d", h, m)
    }

    fun shortDate(ms: Long): String =
        SimpleDateFormat("MMM d", Locale.US).format(Date(ms))

    fun shortTime(ms: Long): String =
        SimpleDateFormat("h:mm a", Locale.US).format(Date(ms))

    fun clockTime(ms: Long): String =
        SimpleDateFormat("h:mm a", Locale.US).format(Date(ms))

    fun storage(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}

/** Turn direction derived from a map app instruction string. */
enum class TurnType { LEFT, RIGHT, STRAIGHT, UTURN, ROUNDABOUT }

fun turnTypeFor(instruction: String): TurnType {
    val text = instruction.lowercase(Locale.US)
    return when {
        text.contains("u-turn") || text.contains("u turn") || text.contains("uturn") -> TurnType.UTURN
        text.contains("roundabout") || text.contains("traffic circle") -> TurnType.ROUNDABOUT
        text.contains("left") -> TurnType.LEFT
        text.contains("right") -> TurnType.RIGHT
        else -> TurnType.STRAIGHT
    }
}

/** Distance in meters parsed from a navigation distance string such as "200 m" or "1.2 km". */
fun distanceMetersFrom(text: String): Double? {
    val match = Regex("([0-9]+(?:[.,][0-9]+)?)\\s*(km|m|mi|ft)\\b", RegexOption.IGNORE_CASE)
        .find(text) ?: return null
    val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    return when (match.groupValues[2].lowercase(Locale.US)) {
        "km" -> value * 1000.0
        "mi" -> value * 1609.344
        "ft" -> value * 0.3048
        else -> value
    }
}
