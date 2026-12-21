package com.hnesslink.util

import android.util.Log
import com.hnesslink.ble.LogDirection

/**
 * Shared logger for the newer features (media, OBD, crash, weather, export).
 *
 * Every line goes to the logcat tag HnessLinkBle and is also passed to [sink],
 * which HnessLinkApp wires to the debug panel in BikeBleManager.
 */
object Logger {

    const val TAG = "HnessLinkBle"

    /** Debug panel sink. Set once by HnessLinkApp. Must not throw. */
    @Volatile
    var sink: ((LogDirection, String) -> Unit)? = null

    fun info(message: String) = write(LogDirection.INFO, message)

    fun error(message: String) = write(LogDirection.ERROR, message)

    fun log(direction: LogDirection, message: String) = write(direction, message)

    private fun write(direction: LogDirection, message: String) {
        try {
            if (direction == LogDirection.ERROR) {
                Log.e(TAG, message)
            } else {
                Log.i(TAG, message)
            }
        } catch (_: Throwable) {
            // Logcat can be unavailable in stripped environments.
        }
        try {
            sink?.invoke(direction, message)
        } catch (_: Throwable) {
            // The panel sink must never break the caller.
        }
    }
}
