package com.hnesslink.nav

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.hnesslink.HnessLinkApp
import com.hnesslink.MapApp

/**
 * Watches the notification stream for navigation updates and for calls and
 * messages. The user must allow notification access for HnessLink in Android
 * settings.
 *
 * Every navigation notification is logged with its raw title and text,
 * including apps HnessLink does not know. Google Maps and Organic Maps have
 * dedicated parsers. Other apps use [GenericNavigationParser]: a turn is shown
 * only when the notification text has a turn instruction; otherwise HnessLink
 * uses voice-only mode.
 */
class GoogleMapsNavigationListener : NotificationListenerService() {

    private var currentKey: String? = null
    private var lastRawLogKey: String? = null

    private val manager
        get() = HnessLinkApp.from(this).bikeBleManager
    private val assistant
        get() = HnessLinkApp.from(this).assistant
    private val settings
        get() = HnessLinkApp.from(this).settings

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            activeNotifications?.forEach { sbn ->
                if (isNavigationNotification(sbn)) {
                    handlePosted(sbn)
                } else {
                    try {
                        assistant.onNotification(this, sbn)
                    } catch (_: Throwable) {
                        // A malformed notification must not stop the listener.
                    }
                }
            }
        } catch (_: Throwable) {
            // Android may reject the active list during a listener rebind.
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        currentKey = null
        lastRawLogKey = null
        manager.updateNavigationInfo(null)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return
        if (isNavigationNotification(sbn)) {
            handlePosted(sbn)
            return
        }
        logUnknownRawIfNavLike(sbn)
        try {
            assistant.onNotification(this, sbn)
        } catch (_: Throwable) {
            // Ignore bad notifications.
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        try {
            assistant.onNotificationRemoved(sbn)
        } catch (_: Throwable) {
            // Ignore.
        }
        if (sbn.key == currentKey) {
            currentKey = null
            lastRawLogKey = null
            manager.updateNavigationInfo(null)
        }
    }

    private fun isKnownNavigationPackage(pkg: String): Boolean =
        pkg == GoogleMapsNavigationParser.MAPS_PACKAGE ||
            pkg == OrganicMapsNavigationParser.ORGANIC_PACKAGE

    private fun isNavigationNotification(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        return when (sbn.packageName) {
            GoogleMapsNavigationParser.MAPS_PACKAGE -> GoogleMapsNavigationParser.isNavigation(sbn)
            OrganicMapsNavigationParser.ORGANIC_PACKAGE -> OrganicMapsNavigationParser.isNavigation(sbn)
            else -> {
                if (notification.category == Notification.CATEGORY_NAVIGATION) return true
                val channel = notification.channelId.orEmpty()
                channel.contains("navigation", ignoreCase = true) ||
                    channel.contains("nav", ignoreCase = true) ||
                    channel.contains("guidance", ignoreCase = true) ||
                    channel.contains("route", ignoreCase = true)
            }
        }
    }

    /** Logs raw data for notifications from unknown apps that look like navigation. */
    private fun logUnknownRawIfNavLike(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (isKnownNavigationPackage(pkg)) return
        val notification = sbn.notification ?: return
        val title = rawTitle(sbn)
        val text = rawText(sbn)
        val category = notification.category.orEmpty()
        val channel = notification.channelId.orEmpty()
        val looksNav = category == Notification.CATEGORY_NAVIGATION ||
            channel.contains("nav", ignoreCase = true) ||
            GenericNavigationParser.looksLikeTurn("$title $text")
        if (!looksNav) return
        val key = "$pkg|${sbn.key}|$title|$text|$category|$channel"
        if (key == lastRawLogKey) return
        lastRawLogKey = key
        manager.logNavigation(
            "Raw notification $pkg: category=\"$category\" channel=\"$channel\" " +
                "title=\"$title\" text=\"$text\" extras=\"${rawExtraText(sbn)}\"",
        )
    }

    private fun handlePosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        val title = rawTitle(sbn)
        val text = rawText(sbn)
        val extra = rawExtraText(sbn)

        // Log the raw content of every navigation notification.
        val logKey = "$pkg|${sbn.key}|$title|$text|$extra"
        if (logKey != lastRawLogKey) {
            lastRawLogKey = logKey
            manager.logNavigation(
                "Nav notification $pkg: title=\"$title\" text=\"$text\" extras=\"$extra\"",
            )
        }

        val selected = settings.state.value.mapApp
        val allowed = when (pkg) {
            GoogleMapsNavigationParser.MAPS_PACKAGE ->
                selected == MapApp.GOOGLE_MAPS || selected == MapApp.ANY
            OrganicMapsNavigationParser.ORGANIC_PACKAGE ->
                selected == MapApp.ORGANIC_MAPS || selected == MapApp.ANY
            else -> selected == MapApp.ANY
        }
        if (!allowed) return

        val source = packageLabel(pkg)
        val info = try {
            when (pkg) {
                GoogleMapsNavigationParser.MAPS_PACKAGE -> GoogleMapsNavigationParser.parse(this, sbn)
                OrganicMapsNavigationParser.ORGANIC_PACKAGE -> OrganicMapsNavigationParser.parse(this, sbn)
                else -> GenericNavigationParser.parse(
                    title = title,
                    text = text,
                    bigText = extraText(sbn, Notification.EXTRA_BIG_TEXT),
                    subText = extraText(sbn, Notification.EXTRA_SUB_TEXT),
                    infoText = extraText(sbn, Notification.EXTRA_INFO_TEXT),
                    source = source,
                )
            }
        } catch (_: Throwable) {
            null
        }
        if (info == null) {
            manager.logNavigation("Navigation notification from $pkg ignored: unknown format.")
            return
        }
        if (info.voiceOnly) {
            manager.logNavigation("Navigation $pkg: voice only (notification has no turn).")
        }
        currentKey = sbn.key
        manager.updateNavigationInfo(info)
    }

    private fun packageLabel(pkg: String): String = try {
        val pm = packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Throwable) {
        pkg
    }

    private fun rawTitle(sbn: StatusBarNotification): String = try {
        sbn.notification?.extras?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()?.replace('\n', ' ')?.trim().orEmpty()
    } catch (_: Throwable) {
        ""
    }

    private fun rawText(sbn: StatusBarNotification): String = try {
        listOf(
            Notification.EXTRA_TEXT,
            Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_SUB_TEXT,
            Notification.EXTRA_INFO_TEXT,
        ).mapNotNull { key ->
            sbn.notification?.extras?.getCharSequence(key)
                ?.toString()?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() }
        }.joinToString(" | ")
    } catch (_: Throwable) {
        ""
    }

    private fun extraText(sbn: StatusBarNotification, key: String): String = try {
        sbn.notification?.extras?.getCharSequence(key)
            ?.toString()?.replace('\n', ' ')?.trim().orEmpty()
    } catch (_: Throwable) {
        ""
    }

    private fun rawExtraText(sbn: StatusBarNotification): String = try {
        listOf(
            Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_SUB_TEXT,
            Notification.EXTRA_INFO_TEXT,
            Notification.EXTRA_SUMMARY_TEXT,
        ).mapNotNull { key ->
            sbn.notification?.extras?.getCharSequence(key)
                ?.toString()?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() }
        }.joinToString(" | ")
    } catch (_: Throwable) {
        ""
    }
}
