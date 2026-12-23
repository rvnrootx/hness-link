package com.hnesslink

import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import com.hnesslink.assist.RiderAssistant
import com.hnesslink.ble.BikeBleManager
import com.hnesslink.ble.BikeKeyHandler
import com.hnesslink.ble.BlePermissions
import com.hnesslink.ble.LogDirection
import com.hnesslink.data.FavoritesStore
import com.hnesslink.media.MediaControlManager
import com.hnesslink.ride.RideStatsManager
import com.hnesslink.ride.TripRecordingService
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
    val favorites: FavoritesStore by lazy { FavoritesStore(File(filesDir, FavoritesStore.FILE_NAME)) }
    val mediaControl: MediaControlManager by lazy {
        MediaControlManager(this) { direction, message -> Logger.log(direction, message) }
    }
    val weatherService: WeatherService by lazy { WeatherService() }
    val rideStats: RideStatsManager by lazy { RideStatsManager(this) }

    /** Current UI key handler. Set by the ViewModel and cleared in onCleared. */
    @Volatile
    var bikeKeyHandler: BikeKeyHandler? = null

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Newer components log through Logger; mirror those lines into the debug panel.
        Logger.sink = { direction: LogDirection, message: String ->
            bikeBleManager.logExternal(direction, message)
        }
        mediaControl.preferredPackage = settings.state.value.musicAppPackage.ifBlank { null }
    }

    /** Starts automatic trip recording when the bike connects. */
    fun onBikeConnected() {
        rideStats.startRide()
        TripRecordingService.start(this)
    }

    /** Stops automatic trip recording when the bike turns off or disconnects. */
    fun onBikeDisconnected(endedOnPowerOff: Boolean = false) {
        rideStats.stopRide(endedOnPowerOff)
        TripRecordingService.stop(this)
    }

    /** Deletes one trip and its GPS track from the local database. */
    fun deleteTrip(id: Long) {
        rideStats.deleteTrip(id)
    }

    /** Fetch current weather at the last known location. Safe to call from the UI. */
    fun refreshWeather() {
        if (!settings.state.value.networkEnabled) {
            weatherService.setMessage("Network use is off in Settings.")
            Logger.info("Weather skipped: network use is off.")
            return
        }
        weatherService.markLoading()
        appScope.launch {
            val location = lastKnownLocation()
            if (location == null) {
                weatherService.setMessage(
                    "Weather needs a location fix. Allow location for ride history and try again.",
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
