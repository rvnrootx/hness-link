package com.hnesslink.ble

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.hnesslink.HnessLinkApp

/**
 * Handlebar bike keys on Data.Buttons.
 *
 * Raw byte mapping (confirmed on a real CB350 H'ness):
 *   0x01 = Up    (Honda PREVIOUS)  single = previous item / previous track
 *                                   double = media volume UP
 *   0x02 = Down  (Honda NEXT)      single = next item / next track
 *                                   double = media volume DOWN
 *   0x03 = Back                    reject call / dismiss message / return to menu
 *   0x04 = Enter                   answer call / reply / open tile / play-pause
 *   0x09/0x0A = dash mode buttons  (not UI keys)
 *
 * Up/Down double press is the volume shortcut. A single press waits
 * [TAP_DELAY_MS] so a second press can be detected. On the Volume screen a
 * single press changes the volume immediately.
 *
 * The UI ViewModel handles screen navigation first through [BikeKeyHandler].
 * Calls and messages take Enter/Back globally before the screen handler.
 */
object MediaButtonHandler {

    /** Wait before a single press is sent; also the double-press window. */
    private const val TAP_DELAY_MS = 550L

    private val handler = Handler(Looper.getMainLooper())

    private var pendingCode: Int = 0
    private var pendingName: String = ""
    private var pendingRawHex: String = ""
    private var pendingTap: Runnable? = null

    /** Bike buttons the bike can send. */
    enum class BikeButton(val code: Int, val label: String) {
        UP(0x01, "UP"),
        DOWN(0x02, "DOWN"),
        BACK(0x03, "BACK"),
        ENTER(0x04, "ENTER"),
        VOLUME_UP(0x05, "VOLUME+"),
        VOLUME_DOWN(0x06, "VOLUME-"),
        MUTE(0x07, "MUTE"),
        MENU(0x08, "MENU"),
        MODE_PHONE(0x09, "MODE -> PHONE"),
        MODE_SCOOTER(0x0A, "MODE -> SCOOTER"),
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
        val app = HnessLinkApp.from(context)
        val ui = app.bikeKeyHandler

        // Calls and messages take Enter/Back first, on every screen.
        if (button == BikeButton.ENTER || button == BikeButton.BACK) {
            flushPendingTap(context, log)
            if (app.assistant.handleButton(context, code, log)) {
                log(LogDirection.INFO, "Button raw=[$rawHex] ($name). Action: call/message handled.")
                return
            }
        }

        when (button) {
            BikeButton.UP, BikeButton.DOWN -> {
                if (ui != null && ui.wantsImmediateUpDown() && ui.onUpDownImmediate(code)) {
                    val dir = if (button == BikeButton.UP) "UP" else "DOWN"
                    log(
                        LogDirection.INFO,
                        "Button raw=[$rawHex] ($name). Action: volume $dir (Volume screen).",
                    )
                    return
                }
                handleTrackButton(context, code, name, rawHex, log)
            }

            BikeButton.ENTER -> {
                flushPendingTap(context, log)
                val handled = ui?.onKey(code) ?: false
                if (handled) {
                    log(LogDirection.INFO, "Button raw=[$rawHex] ($name). Action: handled by current screen.")
                    return
                }
                val mediaHandled = app.mediaControl.togglePlayPause()
                if (mediaHandled) {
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
                val handled = ui?.onKey(code) ?: false
                log(
                    LogDirection.INFO,
                    "Button raw=[$rawHex] ($name). Action: ${if (handled) "screen handled" else "no action"}.",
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
                    "Button raw=[$rawHex] ($name). Action: none (not a UI key).",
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
    // Up/down: single press = screen action / track, double press = volume
    // -------------------------------------------------------------------------

    private fun handleTrackButton(
        context: Context,
        code: Int,
        name: String,
        rawHex: String,
        log: (LogDirection, String) -> Unit,
    ) {
        val app = HnessLinkApp.from(context)

        // Second press of the same switch within TAP_DELAY_MS: volume, not a single action.
        if (pendingTap != null && pendingCode == code) {
            cancelPendingTap()
            pendingCode = 0
            val isUp = code == BikeButton.UP.code
            val adjust = if (isUp) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            log(
                LogDirection.INFO,
                "Button raw=[$rawHex] ($name) double press. Action: media stream volume ${if (isUp) "UP" else "DOWN"}.",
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
                val handledByUi = app.bikeKeyHandler?.onUpDownSingle(code) ?: false
                if (handledByUi) {
                    log(
                        LogDirection.INFO,
                        "Button raw=[$pendingRawHex] ($pendingName) single press. Action: handled by current screen.",
                    )
                } else {
                    val isUp = code == BikeButton.UP.code
                    val keyCode = if (isUp) KeyEvent.KEYCODE_MEDIA_PREVIOUS else KeyEvent.KEYCODE_MEDIA_NEXT
                    val actionName = if (isUp) "PREVIOUS_TRACK" else "NEXT_TRACK"
                    val keyName = if (isUp) "KEYCODE_MEDIA_PREVIOUS" else "KEYCODE_MEDIA_NEXT"
                    val handled = if (isUp) {
                        app.mediaControl.skipPrevious()
                    } else {
                        app.mediaControl.skipNext()
                    }
                    if (handled) {
                        log(
                            LogDirection.INFO,
                            "Button raw=[$pendingRawHex] ($pendingName) single press. Action: $actionName via media session.",
                        )
                    } else {
                        log(
                            LogDirection.INFO,
                            "Button raw=[$pendingRawHex] ($pendingName) single press. Action: $actionName ($keyName, no active media session).",
                        )
                        dispatchMediaKey(context, keyCode, log)
                    }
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
