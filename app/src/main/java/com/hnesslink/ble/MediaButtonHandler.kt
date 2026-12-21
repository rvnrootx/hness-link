package com.hnesslink.ble

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.hnesslink.HnessLinkApp

/**
 * Phase 2: handlebar media control.
 *
 * Parses the button bytes the bike sends on Data.Buttons and sends standard
 * Android media key events through AudioManager.dispatchMediaKeyEvent. Any media
 * app that listens to the platform media session (Spotify, YouTube Music, ...)
 * receives them, so no media app is hardcoded.
 *
 * Handlebar mapping:
 *   up    (0x02 NEXT)     = next track      (KEYCODE_MEDIA_NEXT)
 *   down  (0x01 PREVIOUS) = previous track  (KEYCODE_MEDIA_PREVIOUS)
 *   enter (0x04 SELECT)   = play/pause      (KEYCODE_MEDIA_PLAY_PAUSE)
 *   back  (0x03 BACK)     = reserved (no action yet)
 *
 * The bike sends one byte per press. It sends no repeat bytes and no release
 * byte while a switch is held, so a long press cannot be detected on the phone.
 * Volume therefore uses a double press of up/down: two presses within
 * [TAP_DELAY_MS] change the Android media stream volume (STREAM_MUSIC).
 * A single press waits [TAP_DELAY_MS] for a possible second press, then sends
 * next/previous track. The window is 550 ms because real handlebar double
 * presses can be slower than 350 ms.
 *
 * Nothing here requires an active media app. All calls are guarded so a press
 * with no media app never crashes the connection.
 */
object MediaButtonHandler {

    /** Wait before a single press sends next/previous; also the double-press window. */
    private const val TAP_DELAY_MS = 550L

    private val handler = Handler(Looper.getMainLooper())

    private var pendingCode: Int = 0
    private var pendingName: String = ""
    private var pendingRawHex: String = ""
    private var pendingTap: Runnable? = null

    /** Vendor buttons the bike can send. */
    enum class BikeButton(val code: Int, val label: String, val handlebar: String) {
        PREVIOUS(0x01, "PREVIOUS", "down"),
        NEXT(0x02, "NEXT", "up"),
        BACK(0x03, "BACK", "back"),
        SELECT(0x04, "SELECT", "enter"),
        VOLUME_UP(0x05, "VOLUME+", "volume+"),
        VOLUME_DOWN(0x06, "VOLUME-", "volume-"),
        MUTE(0x07, "MUTE", "mute"),
        MENU(0x08, "MENU", "menu"),
        MODE_PHONE(0x09, "MODE -> PHONE", "mode"),
        MODE_SCOOTER(0x0A, "MODE -> SCOOTER", "mode"),
        ;

        companion object {
            fun fromCode(code: Int): BikeButton? = entries.find { it.code == code }
        }
    }

    /**
     * Handle one Data.Buttons notification. Must run on the main thread.
     *
     * @param rawBytes the complete notification payload (raw bytes from the bike).
     * @param log debug log sink: (direction, message).
     */
    fun handleButtonEvent(
        context: Context,
        log: (LogDirection, String) -> Unit,
        rawBytes: ByteArray,
    ) {
        if (rawBytes.isEmpty()) {
            log(LogDirection.INFO, "Button <- Data.Buttons: empty payload, ignored.")
            return
        }
        val code = rawBytes[0].toInt() and 0xFF
        val rawHex = rawBytes.joinToString(" ") {
            String.format(java.util.Locale.US, "%02X", it.toInt() and 0xFF)
        }
        val button = BikeButton.fromCode(code)
        val name = button?.label ?: String.format(java.util.Locale.US, "UNKNOWN_0x%02X", code)

        // Calls and messages take enter/back first; media keys still work for other buttons.
        if (button != null &&
            HnessLinkApp.from(context).assistant.handleButton(context, button.code, log)
        ) return

        when (button) {
            BikeButton.NEXT, BikeButton.PREVIOUS -> {
                handleTrackButton(context, code, name, rawHex, log)
            }

            BikeButton.SELECT -> {
                flushPendingTap(context, log)
                val handled = HnessLinkApp.from(context).mediaControl.togglePlayPause()
                if (handled) {
                    log(
                        LogDirection.INFO,
                        "Button raw=[$rawHex] ($name / enter). Action: PLAY_PAUSE via media session.",
                    )
                } else {
                    log(
                        LogDirection.INFO,
                        "Button raw=[$rawHex] ($name / enter). Action: PLAY_PAUSE (KEYCODE_MEDIA_PLAY_PAUSE, no active media session).",
                    )
                    dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, log)
                }
            }

            BikeButton.BACK -> {
                flushPendingTap(context, log)
                log(
                    LogDirection.INFO,
                    "Button raw=[$rawHex] ($name / back). Action: reserved (no action).",
                )
            }

            BikeButton.VOLUME_UP -> {
                flushPendingTap(context, log)
                log(LogDirection.INFO, "Button raw=[$rawHex] ($name). Action: media stream volume UP.")
                adjustMediaVolume(context, AudioManager.ADJUST_RAISE, log)
            }

            BikeButton.VOLUME_DOWN -> {
                flushPendingTap(context, log)
                log(LogDirection.INFO, "Button raw=[$rawHex] ($name). Action: media stream volume DOWN.")
                adjustMediaVolume(context, AudioManager.ADJUST_LOWER, log)
            }

            else -> {
                flushPendingTap(context, log)
                log(
                    LogDirection.INFO,
                    "Button raw=[$rawHex] ($name). Action: none (not mapped to media).",
                )
            }
        }
    }

    /** Drop the pending tap when the bike link stops. */
    fun cancelPending() {
        cancelPendingTap()
        pendingCode = 0
    }

    // -------------------------------------------------------------------------
    // Up/down: single press = track change, double press = media stream volume
    // -------------------------------------------------------------------------

    private fun handleTrackButton(
        context: Context,
        code: Int,
        name: String,
        rawHex: String,
        log: (LogDirection, String) -> Unit,
    ) {
        // Second press of the same switch within TAP_DELAY_MS: volume, not a track change.
        if (pendingTap != null && pendingCode == code) {
            cancelPendingTap()
            pendingCode = 0
            val direction = if (code == BikeButton.NEXT.code) "UP" else "DOWN"
            val adjust = if (code == BikeButton.NEXT.code) {
                AudioManager.ADJUST_RAISE
            } else {
                AudioManager.ADJUST_LOWER
            }
            log(
                LogDirection.INFO,
                "Button raw=[$rawHex] ($name) double press. Action: media stream volume $direction.",
            )
            adjustMediaVolume(context, adjust, log)
            return
        }

        // A pending press of the other switch must not be lost or mixed with this press.
        flushPendingTap(context, log)

        pendingCode = code
        pendingName = name
        pendingRawHex = rawHex

        log(
            LogDirection.INFO,
            "Button raw=[$rawHex] ($name) pressed. Wait ${TAP_DELAY_MS} ms for a second press (volume).",
        )

        val tap = Runnable {
            pendingTap = null
            if (pendingCode == code) {
                val keyCode = if (code == BikeButton.NEXT.code) {
                    KeyEvent.KEYCODE_MEDIA_NEXT
                } else {
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS
                }
                val actionName = if (code == BikeButton.NEXT.code) "NEXT_TRACK" else "PREVIOUS_TRACK"
                val keyName = if (code == BikeButton.NEXT.code) {
                    "KEYCODE_MEDIA_NEXT"
                } else {
                    "KEYCODE_MEDIA_PREVIOUS"
                }
                val handled = if (code == BikeButton.NEXT.code) {
                    HnessLinkApp.from(context).mediaControl.skipNext()
                } else {
                    HnessLinkApp.from(context).mediaControl.skipPrevious()
                }
                if (handled) {
                    log(
                        LogDirection.INFO,
                        "Button raw=[$pendingRawHex] ($pendingName) short press. Action: $actionName via media session.",
                    )
                } else {
                    log(
                        LogDirection.INFO,
                        "Button raw=[$pendingRawHex] ($pendingName) short press. Action: $actionName ($keyName, no active media session).",
                    )
                    dispatchMediaKey(context, keyCode, log)
                }
                pendingCode = 0
            }
        }
        pendingTap = tap
        handler.postDelayed(tap, TAP_DELAY_MS)
    }

    /** Send a waiting single press now, before handling a different button. */
    private fun flushPendingTap(context: Context, log: (LogDirection, String) -> Unit) {
        val tap = pendingTap ?: return
        handler.removeCallbacks(tap)
        pendingTap = null
        tap.run()
    }

    private fun cancelPendingTap() {
        pendingTap?.let { handler.removeCallbacks(it) }
        pendingTap = null
    }

    // -------------------------------------------------------------------------
    // Standard Android media keys and stream volume
    // -------------------------------------------------------------------------

    private fun dispatchMediaKey(context: Context, keyCode: Int, log: (LogDirection, String) -> Unit) {
        val audioManager = try {
            context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        } catch (e: Exception) {
            log(LogDirection.ERROR, "Media key ($keyCode) failed: AudioManager unavailable (${e.message}).")
            return
        }
        if (audioManager == null) {
            log(LogDirection.ERROR, "Media key ($keyCode) not sent: AudioManager is missing.")
            return
        }
        try {
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
            audioManager.dispatchMediaKeyEvent(down)
            audioManager.dispatchMediaKeyEvent(up)
            log(
                LogDirection.INFO,
                "Media key $keyCode sent to the active media session (no media app is OK).",
            )
        } catch (e: SecurityException) {
            log(LogDirection.ERROR, "Media key ($keyCode) blocked: ${e.message}.")
        } catch (e: Exception) {
            log(LogDirection.ERROR, "Media key ($keyCode) failed: ${e.message}.")
        }
    }

    private fun adjustMediaVolume(context: Context, direction: Int, log: (LogDirection, String) -> Unit) {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager == null) {
                log(LogDirection.ERROR, "Volume not changed: AudioManager is missing.")
                return
            }
            audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                direction,
                AudioManager.FLAG_SHOW_UI,
            )
            val label = if (direction == AudioManager.ADJUST_RAISE) "UP" else "DOWN"
            log(LogDirection.INFO, "Media stream volume $label step sent (no media app is OK).")
        } catch (e: SecurityException) {
            log(LogDirection.ERROR, "Volume adjust blocked: ${e.message}.")
        } catch (e: Exception) {
            log(LogDirection.ERROR, "Volume adjust failed: ${e.message}.")
        }
    }
}
