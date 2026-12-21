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
 * Every navigation notification is logged with its raw title and text. Only the
 * map app selected in settings is parsed. Notifications with a format the app
 * does not know are logged and ignored.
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

    private fun isNavigationNotification(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        return when (sbn.packageName) {
            GoogleMapsNavigationParser.MAPS_PACKAGE -> GoogleMapsNavigationParser.isNavigation(sbn)
            OrganicMapsNavigationParser.ORGANIC_PACKAGE -> OrganicMapsNavigationParser.isNavigation(sbn)
            else -> {
                if (notification.category == Notification.CATEGORY_NAVIGATION) return true
                val channel = notification.channelId.orEmpty()
                channel.equals("navigation", ignoreCase = true) ||
                    channel.contains("navigation", ignoreCase = true)
            }
        }
    }

    private fun handlePosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        val title = rawTitle(sbn)
        val text = rawText(sbn)

        // Log the raw title and text of any navigation notification while a route is active.
        val logKey = "$pkg|${sbn.key}|$title|$text"
        if (logKey != lastRawLogKey) {
            lastRawLogKey = logKey
            manager.logNavigation("Nav notification $pkg: title=\"$title\" text=\"$text\"")
        }

        val selected = settings.state.value.mapApp
        val allowed = when (pkg) {
            GoogleMapsNavigationParser.MAPS_PACKAGE ->
                selected == MapApp.GOOGLE_MAPS || selected == MapApp.ANY
            OrganicMapsNavigationParser.ORGANIC_PACKAGE ->
                selected == MapApp.ORGANIC_MAPS || selected == MapApp.ANY
            else -> false
        }
        if (!allowed) return

        val info = try {
            when (pkg) {
                GoogleMapsNavigationParser.MAPS_PACKAGE -> GoogleMapsNavigationParser.parse(this, sbn)
                OrganicMapsNavigationParser.ORGANIC_PACKAGE -> OrganicMapsNavigationParser.parse(this, sbn)
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
        if (info == null) {
            manager.logNavigation("Navigation notification from $pkg ignored: unknown format.")
            return
        }
        currentKey = sbn.key
        manager.updateNavigationInfo(info)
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
        ).mapNotNull { key ->
            sbn.notification?.extras?.getCharSequence(key)
                ?.toString()?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() }
        }.joinToString(" | ")
    } catch (_: Throwable) {
        ""
    }
}
