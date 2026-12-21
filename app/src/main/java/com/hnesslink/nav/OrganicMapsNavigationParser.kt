package com.hnesslink.nav

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification

/**
 * Reads the ongoing Organic Maps navigation notification.
 *
 * Organic Maps builds its navigation notification in NavigationService.java:
 *   channel "NAVIGATION", category CATEGORY_NAVIGATION, ongoing
 *   title = distance to the next turn (for example "300 m")
 *   text  = next street name (may be empty)
 *   large icon = the maneuver bitmap
 *
 * The maneuver type (left, right, roundabout, ...) is only a bitmap, so the
 * notification does not carry the turn itself. HnessLink therefore puts
 * Organic Maps in voice-only mode: it shows that Organic Maps guides by voice,
 * but it never shows or sends a guessed turn.
 */
object OrganicMapsNavigationParser {

    const val ORGANIC_PACKAGE = "app.organicmaps"
    private const val NAV_CHANNEL = "NAVIGATION"

    private val distanceToken = Regex(
        """^[0-9][0-9.,]*\s*(km|m|mi|ft|yd|км|м)$""",
        RegexOption.IGNORE_CASE,
    )

    fun isFromOrganic(sbn: StatusBarNotification?): Boolean =
        sbn != null && sbn.packageName == ORGANIC_PACKAGE

    fun isNavigation(sbn: StatusBarNotification?): Boolean {
        if (!isFromOrganic(sbn)) return false
        val notification = sbn?.notification ?: return false
        if (notification.category == Notification.CATEGORY_NAVIGATION) return true
        val channel = notification.channelId.orEmpty()
        return channel.equals(NAV_CHANNEL, ignoreCase = true) ||
            channel.contains("navigation", ignoreCase = true)
    }

    fun parse(context: Context, sbn: StatusBarNotification): NavigationInfo? {
        val extras = sbn.notification?.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?.replace('\n', ' ')?.trim().orEmpty()
        val text = listOf(
            extras.getCharSequence(Notification.EXTRA_TEXT),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT),
        ).firstOrNull { !it.isNullOrBlank() }?.toString()
            ?.replace('\n', ' ')?.trim().orEmpty()
        return parseContent(title, text)
    }

    /** Returns null when the notification text does not look like Organic Maps guidance. */
    fun parseContent(title: String, text: String): NavigationInfo? {
        val distance = title.trim()
        if (!distanceToken.matches(distance)) return null
        return NavigationInfo(
            instruction = text.trim(),
            distance = distance,
            source = "Organic Maps",
            voiceOnly = true,
        )
    }
}
