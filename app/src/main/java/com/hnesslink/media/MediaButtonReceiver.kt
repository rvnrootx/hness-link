package com.hnesslink.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.KeyEvent
import com.hnesslink.HnessLinkApp
import com.hnesslink.util.Logger

/**
 * Fallback for media buttons that Android routes as ACTION_MEDIA_BUTTON
 * broadcasts instead of through the handlebar handler.
 */
class MediaButtonReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MEDIA_BUTTON) return
        val key: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }
        if (key == null || key.action != KeyEvent.ACTION_DOWN) return

        val media = HnessLinkApp.from(context).mediaControl
        val handled = when (key.keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> media.skipNext()
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> media.skipPrevious()
            KeyEvent.KEYCODE_MEDIA_PLAY -> media.play()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> media.pause()
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
            -> media.togglePlayPause()

            else -> false
        }
        val name = KeyEvent.keyCodeToString(key.keyCode)
        Logger.info("MediaButtonReceiver: $name handled=$handled.")
    }
}
