package com.hnesslink

import android.app.Application
import android.content.Context
import com.hnesslink.assist.RiderAssistant
import com.hnesslink.ble.BikeBleManager
import com.hnesslink.ride.RideStatsManager

class HnessLinkApp : Application() {

    val bikeBleManager: BikeBleManager by lazy { BikeBleManager(this) }
    val settings: AppSettings by lazy { AppSettings(this) }
    val assistant: RiderAssistant by lazy { RiderAssistant(this) }
    val batteryGuard: BatteryGuard by lazy { BatteryGuard(this) }

    val rideStats: RideStatsManager by lazy {
        RideStatsManager(
            context = this,
            isLowPower = { batteryGuard.state.value.lowPower },
            speak = { assistant.speak(it) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        // Start watching phone battery early.
        batteryGuard.onLowPower = { low ->
            android.util.Log.i("HnessLink", if (low) "Low power mode on." else "Low power mode off.")
        }
        batteryGuard.onSpeak = { text -> assistant.speak(text) }
    }

    fun onBikeConnected() {
        rideStats.startRide(announceReminders = true)
    }

    fun onBikeDisconnected() {
        rideStats.stopRide()
    }

    companion object {
        fun from(context: Context): HnessLinkApp =
            context.applicationContext as HnessLinkApp
    }
}
