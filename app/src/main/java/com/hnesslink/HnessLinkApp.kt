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
import com.hnesslink.data.FavoritesStore
import com.hnesslink.data.TripStore
import com.hnesslink.data.TripSummary
import com.hnesslink.export.FuelEconomyCalculator
import com.hnesslink.export.FuelEconomyStore
import com.hnesslink.export.GpxExporter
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
    val tripStore: TripStore by lazy { TripStore(File(filesDir, TripStore.FILE_NAME)) }
    val favorites: FavoritesStore by lazy { FavoritesStore(File(filesDir, FavoritesStore.FILE_NAME)) }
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
        val initial = settings.state.value
        obdManager.pollIntervalMs = initial.obdPollMs.toLong()
        assistant.setSpeechRate(initial.voiceSpeed)
        mediaControl.preferredPackage = initial.musicAppPackage.ifBlank { null }
        // Load trips.json and fold in any rides already stored in SQLite.
        appScope.launch { syncTripsFromRideStats() }
    }

    fun onBikeConnected() {
        rideStats.startRide(announceReminders = true)
        crashDetector.setRiding(true)
        val state = settings.state.value
        val obd = obdManager.state.value
        if (state.obdAutoScan && state.obdDeviceAddress.isNotBlank() && !obd.connected && !obd.connecting) {
            obdManager.connect(state.obdDeviceAddress)
        }
    }

    fun onBikeDisconnected() {
        rideStats.stopRide()
        crashDetector.setRiding(false)
        val economy = FuelEconomyCalculator.lifetime(rideStats.state.value.trips)
        if (economy != null) fuelEconomyStore.add(economy)
        appScope.launch { syncTripsFromRideStats() }
    }

    /** Ends the current ride from the dashboard button. */
    fun endCurrentRide() {
        rideStats.stopRide()
        crashDetector.setRiding(false)
        appScope.launch { syncTripsFromRideStats() }
    }

    /**
     * Writes trip summaries to trips.json and a GPX file per ride in
     * filesDir/gpx. Trips already in trips.json are skipped.
     */
    @Synchronized
    fun syncTripsFromRideStats() {
        val trips = rideStats.state.value.trips
        for (trip in trips.asReversed()) {
            if (tripStore.contains(trip.id)) continue
            val track = trip.track.ifEmpty { rideStats.trackFor(trip.id) }
            var gpxPath: String? = null
            if (track.isNotEmpty()) {
                try {
                    val dir = File(filesDir, "gpx").apply { mkdirs() }
                    val gpxFile = File(dir, "ride-${trip.id}.gpx")
                    gpxFile.writeText(GpxExporter.buildGpx(trip.copy(track = track)))
                    gpxPath = gpxFile.absolutePath
                } catch (_: Exception) {
                    // A missing GPX file must not stop the trip summary.
                }
            }
            tripStore.add(
                TripSummary(
                    id = trip.id,
                    startedAt = trip.startedAt,
                    endedAt = trip.endedAt,
                    distanceMeters = trip.distanceMeters,
                    durationMs = trip.durationMs,
                    avgSpeedKmh = trip.avgSpeedKmh,
                    maxSpeedKmh = trip.maxSpeedKmh,
                    fuelUsedLitres = trip.fuelLitres,
                    economyKmPerLitre = FuelEconomyCalculator.perRide(trip)?.kmPerLitre,
                    gpxFilePath = gpxPath,
                ),
            )
        }
    }

    /** Deletes one ride from the database, trips.json and the gpx folder. */
    fun deleteTrip(id: Long) {
        val summary = tripStore.state.value.firstOrNull { it.id == id }
        rideStats.deleteTrip(id)
        tripStore.remove(id)
        summary?.gpxFilePath?.let { path ->
            try {
                File(path).delete()
            } catch (_: Exception) {
                // Ignore a missing file.
            }
        }
    }

    /** Clears all trip data, gpx files and favorites (Settings > Clear All Data). */
    fun clearAllData() {
        rideStats.clearAllTrips()
        tripStore.clear()
        favorites.reset()
        try {
            File(filesDir, "gpx").deleteRecursively()
        } catch (_: Exception) {
            // Ignore cleanup errors.
        }
    }

    /** Size of app data in filesDir and databases, in bytes. */
    fun storageUsedBytes(): Long {
        var total = 0L
        for (dir in listOf(filesDir, File(filesDir.parentFile ?: filesDir, "databases"))) {
            try {
                if (dir.exists()) {
                    dir.walkTopDown().filter { it.isFile }.forEach { total += it.length() }
                }
            } catch (_: Exception) {
                // Report what could be counted.
            }
        }
        return total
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

    /** Fetch destination weather in the background after a route starts. */
    fun refreshDestinationWeather(lat: Double, lon: Double) {
        appScope.launch {
            weatherService.getDestination(lat, lon)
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
