package com.hnesslink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class BatteryState(
    val levelPercent: Int? = null,
    val charging: Boolean = false,
    val lowPower: Boolean = false,
    /** False below 20% while not charging: OBD polling and crash detection pause. */
    val heavyTasksAllowed: Boolean = true,
)

/**
 * Phase 5: phone battery guard.
 *
 * At 20% it speaks a warning once. At 10% it turns on low-power mode:
 * ride reminders and warnings stop, navigation and calls keep running.
 */
class BatteryGuard(context: Context) {

    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(BatteryState())
    val state: StateFlow<BatteryState> = _state.asStateFlow()

    var onLowPower: (Boolean) -> Unit = {}
    var onSpeak: (String) -> Unit = {}
    var onHeavyTasksAllowed: (Boolean) -> Unit = {}

    private var warned20 = false
    private var warned10 = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            handle(intent)
        }
    }

    init {
        val sticky = try {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: Exception) {
            null
        }
        if (sticky != null) handle(sticky, announce = false)
        try {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        } catch (_: Exception) {
            // Battery info is optional.
        }
    }

    private fun handle(intent: Intent, announce: Boolean = true) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        val percent = (level * 100 / scale).coerceIn(0, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0

        if (charging || percent > 25) {
            warned20 = false
            warned10 = false
        }
        val low = !charging && percent <= 10
        val heavyAllowed = charging || percent >= 20
        val wasLow = _state.value.lowPower
        val wasHeavy = _state.value.heavyTasksAllowed
        _state.update {
            it.copy(
                levelPercent = percent,
                charging = charging,
                lowPower = low,
                heavyTasksAllowed = heavyAllowed,
            )
        }
        if (low != wasLow) onLowPower(low)
        if (heavyAllowed != wasHeavy) onHeavyTasksAllowed(heavyAllowed)

        if (!announce) return
        if (!charging && percent <= 20 && percent > 10 && !warned20) {
            warned20 = true
            onSpeak("Phone battery at $percent percent. Plug in soon.")
        }
        if (!charging && percent <= 10 && !warned10) {
            warned10 = true
            onSpeak("Battery critical. Reminders and warnings are off. Navigation and calls stay on.")
        }
    }
}
