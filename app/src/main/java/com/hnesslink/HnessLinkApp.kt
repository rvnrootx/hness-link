package com.hnesslink

import android.app.Application
import android.content.Context
import com.hnesslink.assist.RiderAssistant
import com.hnesslink.ble.BikeBleManager
import com.hnesslink.ble.LogDirection
import com.hnesslink.export.FuelEconomyCalculator
import com.hnesslink.export.FuelEconomyStore
import com.hnesslink.media.MediaControlManager
import com.hnesslink.ride.RideStatsManager
import com.hnesslink.util.Logger
import java.io.File

class HnessLinkApp : Application() {

    val bikeBleManager: BikeBleManager by lazy { BikeBleManager(this) }
    val settings: AppSettings by lazy { AppSettings(this) }
    val assistant: RiderAssistant by lazy { RiderAssistant(this) }
    val batteryGuard: BatteryGuard by lazy { BatteryGuard(this) }
    val fuelEconomyStore: FuelEconomyStore by lazy {
        FuelEconomyStore(File(filesDir, FuelEconomyStore.FILE_NAME))
    }
    val mediaControl: MediaControlManager by lazy {
        MediaControlManager(this) { direction, message -> Logger.log(direction, message) }
    }

    val rideStats: RideStatsManager by lazy {
        RideStatsManager(
            context = this,
            isLowPower = { batteryGuard.state.value.lowPower },
            speak = { assistant.speak(it) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        // Newer components log through Logger; mirror those lines into the debug panel.
        Logger.sink = { direction: LogDirection, message: String ->
            bikeBleManager.logExternal(direction, message)
        }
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
        val economy = FuelEconomyCalculator.lifetime(rideStats.state.value.trips)
        if (economy != null) fuelEconomyStore.add(economy)
    }

    companion object {
        fun from(context: Context): HnessLinkApp =
            context.applicationContext as HnessLinkApp
    }
}
