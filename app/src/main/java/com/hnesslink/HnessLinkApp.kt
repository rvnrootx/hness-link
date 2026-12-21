package com.hnesslink

import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import com.hnesslink.assist.RiderAssistant
import com.hnesslink.ble.BikeBleManager
import com.hnesslink.ble.BlePermissions
import com.hnesslink.ble.LogDirection
import com.hnesslink.crash.CrashDetector
import com.hnesslink.export.FuelEconomyCalculator
import com.hnesslink.export.FuelEconomyStore
import com.hnesslink.media.MediaControlManager
import com.hnesslink.obd.ObdManager
import com.hnesslink.ride.RideStatsManager
import com.hnesslink.util.Logger
import com.hnesslink.weather.WeatherService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
    val weatherService: WeatherService by lazy { WeatherService() }
    val crashDetector: CrashDetector by lazy {
        CrashDetector(
            context = this,
            settings = settings,
            bikeSpeedKmh = { rideStats.state.value.live?.currentSpeedKmh ?: 0f },
        ).also { detector ->
            detector.setHeavyTasksAllowed(batteryGuard.state.value.heavyTasksAllowed)
        }
    }
    val obdManager: ObdManager by lazy {
        ObdManager(
            context = this,
            isHeavyTasksAllowed = { batteryGuard.state.value.heavyTasksAllowed },
            log = { direction, message -> Logger.log(direction, message) },
        )
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
        batteryGuard.onHeavyTasksAllowed = { allowed ->
            obdManager.setHeavyTasksAllowed(allowed)
            crashDetector.setHeavyTasksAllowed(allowed)
        }
    }

    fun onBikeConnected() {
        rideStats.startRide(announceReminders = true)
        crashDetector.setRiding(true)
    }

    fun onBikeDisconnected() {
        rideStats.stopRide()
        crashDetector.setRiding(false)
        val economy = FuelEconomyCalculator.lifetime(rideStats.state.value.trips)
        if (economy != null) fuelEconomyStore.add(economy)
    }

    /** Called when a route starts in the map app. Fetches weather and speaks it. */
    fun onNavigationStarted() {
        refreshWeather(speakOnNavStart = true)
    }

    /** Fetch current weather at the last known location. Safe to call from the UI. */
    fun refreshWeather(speakOnNavStart: Boolean = false) {
        weatherService.markLoading()
        appScope.launch {
            val location = lastKnownLocation()
            if (location == null) {
                weatherService.setMessage(
                    "Weather needs a location fix. Allow location for ride stats and try again.",
                )
                Logger.info("Weather skipped: no last known location.")
                return@launch
            }
            val current = weatherService.getCurrent(location.latitude, location.longitude)
            if (current == null) {
                weatherService.setMessage("Weather request failed. Check internet and try again.")
                return@launch
            }
            weatherService.setCurrent(current)
            if (speakOnNavStart) {
                assistant.speak(
                    WeatherService.navStartSpeech(current, weatherService.state.value.destination),
                )
            }
        }
    }

    private fun lastKnownLocation(): Location? {
        if (!BlePermissions.hasLocation(this)) return null
        val manager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        var best: Location? = null
        for (provider in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )) {
            val location = try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            }
            if (location != null && (best == null || location.time > best.time)) {
                best = location
            }
        }
        return best
    }

    companion object {
        fun from(context: Context): HnessLinkApp =
            context.applicationContext as HnessLinkApp
    }
}
