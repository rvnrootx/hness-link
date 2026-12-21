package com.hnesslink.ride

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

fun formatDurationUi(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return String.format(Locale.US, "%d:%02d:%02d", h, m, s)
}

fun formatTripDate(timestampMs: Long): String =
    SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(timestampMs))

fun formatTripTime(durationMs: Long): String = formatDurationUi(durationMs)

data class TrackPoint(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double,
    val timeMs: Long,
    val speedMps: Float,
)

data class Trip(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long,
    val durationMs: Long,
    val distanceMeters: Float,
    val avgSpeedKmh: Float,
    val maxSpeedKmh: Float,
    val fuelLitres: Float,
    val track: List<TrackPoint> = emptyList(),
)

data class ReminderSettings(
    val kmPerLitre: Float = 45f,
    val oilIntervalKm: Int = 10_000,
    val chainIntervalKm: Int = 5_000,
    val brakesIntervalKm: Int = 15_000,
    val oilDoneKm: Float = 0f,
    val chainDoneKm: Float = 0f,
    val brakesDoneKm: Float = 0f,
)

data class ServiceReminder(
    val id: String,
    val label: String,
    val intervalKm: Int,
    val overdueKm: Float,
)

data class LiveRide(
    val durationMs: Long,
    val distanceMeters: Float,
    val avgSpeedKmh: Float,
    val maxSpeedKmh: Float,
    val fuelLitres: Float,
    val currentSpeedKmh: Float = 0f,
)

data class RideStatsState(
    val live: LiveRide? = null,
    val gpsActive: Boolean = false,
    val trips: List<Trip> = emptyList(),
    val totalKm: Float = 0f,
    val settings: ReminderSettings = ReminderSettings(),
    val dueReminders: List<ServiceReminder> = emptyList(),
)

/**
 * Phase 5: GPS trip logger and service reminders.
 *
 * A ride starts when the bike connects and stops when it disconnects. Trips go
 * to a small local SQLite database. Fuel is estimated from the km/l setting.
 */
class RideStatsManager(
    context: Context,
    private val isLowPower: () -> Boolean,
    private val speak: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val db = RideDb(appContext)
    private val handler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(RideStatsState())
    val state: StateFlow<RideStatsState> = _state.asStateFlow()

    private var liveStartMs: Long? = null
    private var liveDistanceMeters = 0f
    private var liveMaxSpeedMps = 0f
    private var lastSpeedMps = 0f
    private var lastLocation: Location? = null
    private var listening = false
    private val liveTrack = ArrayList<TrackPoint>()
    private val announcedDue = mutableSetOf<String>()

    private val tick = object : Runnable {
        override fun run() {
            if (liveStartMs == null) return
            publishLive()
            handler.postDelayed(this, 1_000L)
        }
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            onNewLocation(location)
        }
    }

    init {
        val trips = loadTrips()
        val totalMeters = trips.sumOf { it.distanceMeters.toDouble() }.toFloat()
        val settings = loadSettings()
        val due = computeDue(settings, totalMeters)
        _state.value = RideStatsState(
            trips = trips,
            totalKm = totalMeters / 1000f,
            settings = settings,
            dueReminders = due,
        )
        due.forEach { announcedDue.add(it.id) }
    }

    // ---------------------------------------------------------------------
    // Ride lifecycle
    // ---------------------------------------------------------------------

    fun startRide(announceReminders: Boolean) {
        if (liveStartMs != null) return
        liveStartMs = System.currentTimeMillis()
        liveDistanceMeters = 0f
        liveMaxSpeedMps = 0f
        lastSpeedMps = 0f
        lastLocation = null
        liveTrack.clear()
        startLocationUpdates()
        handler.removeCallbacks(tick)
        handler.post(tick)
        publishLive()
        if (announceReminders) checkReminders(announce = true)
    }

    fun stopRide() {
        val start = liveStartMs ?: return
        stopLocationUpdates()
        handler.removeCallbacks(tick)
        val end = System.currentTimeMillis()
        val durationMs = (end - start).coerceAtLeast(0L)
        val distance = liveDistanceMeters
        val settings = _state.value.settings
        if (durationMs >= 10_000L && distance >= 10f) {
            val distanceKm = distance / 1000f
            val avgKmh = (distance / (durationMs / 1000.0) * 3.6).toFloat()
            val trip = Trip(
                id = 0,
                startedAt = start,
                endedAt = end,
                durationMs = durationMs,
                distanceMeters = distance,
                avgSpeedKmh = avgKmh,
                maxSpeedKmh = liveMaxSpeedMps * 3.6f,
                fuelLitres = distanceKm / settings.kmPerLitre.coerceAtLeast(1f),
                track = liveTrack.toList(),
            )
            val tripId = insertTrip(trip)
            insertTrackPoints(tripId, trip.track)
        }
        liveTrack.clear()
        val trips = loadTrips()
        val totalMeters = trips.sumOf { it.distanceMeters.toDouble() }.toFloat()
        liveStartMs = null
        liveDistanceMeters = 0f
        liveMaxSpeedMps = 0f
        lastLocation = null
        _state.update {
            it.copy(
                live = null,
                gpsActive = false,
                trips = trips,
                totalKm = totalMeters / 1000f,
            )
        }
        checkReminders(announce = true)
    }

    // ---------------------------------------------------------------------
    // Settings and reminders
    // ---------------------------------------------------------------------

    /** Loads the GPS track for one trip from the database. */
    fun trackFor(tripId: Long): List<TrackPoint> = loadTrack(tripId)

    /** Deletes one trip and its track points. */
    fun deleteTrip(tripId: Long) {
        try {
            val dbw = db.writableDatabase
            dbw.delete("track_points", "trip_id = ?", arrayOf(tripId.toString()))
            dbw.delete("trips", "id = ?", arrayOf(tripId.toString()))
        } catch (_: Exception) {
            // Keep the in-memory list if the delete fails.
        }
        val trips = loadTrips()
        val totalMeters = trips.sumOf { it.distanceMeters.toDouble() }.toFloat()
        _state.update {
            it.copy(trips = trips, totalKm = totalMeters / 1000f)
        }
        checkReminders(announce = false)
    }

    /** Removes every stored trip and track point. */
    fun clearAllTrips() {
        try {
            val dbw = db.writableDatabase
            dbw.delete("track_points", null, null)
            dbw.delete("trips", null, null)
        } catch (_: Exception) {
            // Keep the in-memory list if the delete fails.
        }
        _state.update { it.copy(trips = emptyList(), totalKm = 0f) }
        checkReminders(announce = false)
    }

    fun updateSettings(kmPerLitre: Float, oilKm: Int, chainKm: Int, brakesKm: Int) {
        val current = _state.value.settings
        val updated = current.copy(
            kmPerLitre = if (kmPerLitre > 0f) kmPerLitre else current.kmPerLitre,
            oilIntervalKm = if (oilKm > 0) oilKm else current.oilIntervalKm,
            chainIntervalKm = if (chainKm > 0) chainKm else current.chainIntervalKm,
            brakesIntervalKm = if (brakesKm > 0) brakesKm else current.brakesIntervalKm,
        )
        prefs.edit()
            .putFloat(KEY_KM_PER_LITRE, updated.kmPerLitre)
            .putInt(KEY_OIL_INTERVAL, updated.oilIntervalKm)
            .putInt(KEY_CHAIN_INTERVAL, updated.chainIntervalKm)
            .putInt(KEY_BRAKES_INTERVAL, updated.brakesIntervalKm)
            .apply()
        _state.update { it.copy(settings = updated) }
        checkReminders(announce = true)
        publishLive()
    }

    fun markReminderDone(id: String) {
        val settings = _state.value.settings
        val totalKm = _state.value.totalKm
        val updated = when (id) {
            REMINDER_OIL -> settings.copy(oilDoneKm = totalKm)
            REMINDER_CHAIN -> settings.copy(chainDoneKm = totalKm)
            REMINDER_BRAKES -> settings.copy(brakesDoneKm = totalKm)
            else -> return
        }
        prefs.edit()
            .putFloat(KEY_OIL_DONE, updated.oilDoneKm)
            .putFloat(KEY_CHAIN_DONE, updated.chainDoneKm)
            .putFloat(KEY_BRAKES_DONE, updated.brakesDoneKm)
            .apply()
        announcedDue.remove(id)
        _state.update { it.copy(settings = updated) }
        checkReminders(announce = false)
    }

    private fun checkReminders(announce: Boolean) {
        val current = _state.value
        val due = computeDue(current.settings, current.totalKm * 1000f)
        _state.update { it.copy(dueReminders = due) }
        if (!announce || isLowPower()) return
        for (reminder in due) {
            if (announcedDue.add(reminder.id)) {
                val over = reminder.overdueKm.roundToInt()
                val tail = if (over > 0) " $over kilometers over." else " due now."
                speak("${reminder.label} due.$tail")
            }
        }
    }

    private fun computeDue(settings: ReminderSettings, totalMeters: Float): List<ServiceReminder> {
        val totalKm = totalMeters / 1000f
        val items = listOf(
            Triple(REMINDER_OIL, "Oil change", settings.oilIntervalKm to settings.oilDoneKm),
            Triple(REMINDER_CHAIN, "Chain service", settings.chainIntervalKm to settings.chainDoneKm),
            Triple(REMINDER_BRAKES, "Brake service", settings.brakesIntervalKm to settings.brakesDoneKm),
        )
        return items.mapNotNull { (id, label, pair) ->
            val (interval, done) = pair
            val remaining = done + interval - totalKm
            if (remaining <= 0f) {
                ServiceReminder(id, label, interval, -remaining)
            } else {
                null
            }
        }
    }

    private fun loadSettings(): ReminderSettings = ReminderSettings(
        kmPerLitre = prefs.getFloat(KEY_KM_PER_LITRE, 45f).coerceAtLeast(1f),
        oilIntervalKm = prefs.getInt(KEY_OIL_INTERVAL, 10_000),
        chainIntervalKm = prefs.getInt(KEY_CHAIN_INTERVAL, 5_000),
        brakesIntervalKm = prefs.getInt(KEY_BRAKES_INTERVAL, 15_000),
        oilDoneKm = prefs.getFloat(KEY_OIL_DONE, 0f),
        chainDoneKm = prefs.getFloat(KEY_CHAIN_DONE, 0f),
        brakesDoneKm = prefs.getFloat(KEY_BRAKES_DONE, 0f),
    )

    // ---------------------------------------------------------------------
    // GPS
    // ---------------------------------------------------------------------

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        if (!hasLocationPermission()) {
            _state.update { it.copy(gpsActive = false) }
            return
        }
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        var started = false
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (manager.isProviderEnabled(provider)) {
                    manager.requestLocationUpdates(provider, 1_000L, 1f, locationListener, Looper.getMainLooper())
                    started = true
                }
            } catch (_: SecurityException) {
                // Permission was revoked.
            } catch (_: IllegalArgumentException) {
                // Provider does not exist on this phone.
            }
        }
        listening = started
        _state.update { it.copy(gpsActive = started) }
    }

    private fun stopLocationUpdates() {
        if (!listening) return
        listening = false
        try {
            val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            manager?.removeUpdates(locationListener)
        } catch (_: Exception) {
            // Updates may already be gone.
        }
    }

    private fun onNewLocation(location: Location) {
        if (liveStartMs == null) return
        val previous = lastLocation
        var derivedMps = 0f
        if (previous != null) {
            val results = FloatArray(1)
            Location.distanceBetween(previous.latitude, previous.longitude, location.latitude, location.longitude, results)
            val distance = results[0]
            val seconds = ((location.time - previous.time) / 1000.0).coerceAtLeast(0.0)
            val maxPlausible = 60.0 * seconds + 100.0
            if (distance >= 0.5f && distance <= maxPlausible) {
                liveDistanceMeters += distance
            }
            derivedMps = if (seconds > 0.0) (distance / seconds).toFloat() else 0f
            val speed = if (location.hasSpeed() && location.speed >= 0f) location.speed else derivedMps
            if (speed > liveMaxSpeedMps && speed < 60f) liveMaxSpeedMps = speed
        }
        val speedMps = if (location.hasSpeed() && location.speed >= 0f) location.speed else derivedMps
        if (speedMps.isFinite() && speedMps in 0f..60f) lastSpeedMps = speedMps
        liveTrack.add(
            TrackPoint(
                latitude = location.latitude,
                longitude = location.longitude,
                altitudeMeters = if (location.hasAltitude()) location.altitude else 0.0,
                timeMs = location.time,
                speedMps = if (speedMps.isFinite() && speedMps >= 0f) speedMps else 0f,
            ),
        )
        lastLocation = location
        publishLive()
    }

    private fun publishLive() {
        val start = liveStartMs ?: return
        val durationMs = (System.currentTimeMillis() - start).coerceAtLeast(0L)
        val settings = _state.value.settings
        val seconds = durationMs / 1000.0
        val avgKmh = if (seconds > 0.0) (liveDistanceMeters / seconds * 3.6).toFloat() else 0f
        val fuel = (liveDistanceMeters / 1000f) / settings.kmPerLitre.coerceAtLeast(1f)
        _state.update {
            it.copy(
                live = LiveRide(
                    durationMs = durationMs,
                    distanceMeters = liveDistanceMeters,
                    avgSpeedKmh = avgKmh,
                    maxSpeedKmh = liveMaxSpeedMps * 3.6f,
                    fuelLitres = fuel,
                    currentSpeedKmh = lastSpeedMps * 3.6f,
                ),
            )
        }
    }

    // ---------------------------------------------------------------------
    // Database
    // ---------------------------------------------------------------------

    private fun insertTrip(trip: Trip): Long {
        var rowId = -1L
        try {
            val values = ContentValues().apply {
                put("started_at", trip.startedAt)
                put("ended_at", trip.endedAt)
                put("duration_ms", trip.durationMs)
                put("distance_m", trip.distanceMeters)
                put("avg_speed_kmh", trip.avgSpeedKmh)
                put("max_speed_kmh", trip.maxSpeedKmh)
                put("fuel_litres", trip.fuelLitres)
            }
            rowId = db.writableDatabase.insert("trips", null, values)
        } catch (_: Exception) {
            // A failed save must not break the bike link.
        }
        return rowId
    }

    private fun insertTrackPoints(tripId: Long, points: List<TrackPoint>) {
        if (tripId <= 0L || points.isEmpty()) return
        try {
            val dbw = db.writableDatabase
            dbw.beginTransaction()
            try {
                for (p in points) {
                    val values = ContentValues().apply {
                        put("trip_id", tripId)
                        put("lat", p.latitude)
                        put("lon", p.longitude)
                        put("ele", p.altitudeMeters)
                        put("time_ms", p.timeMs)
                        put("speed_mps", p.speedMps)
                    }
                    dbw.insert("track_points", null, values)
                }
                dbw.setTransactionSuccessful()
            } finally {
                dbw.endTransaction()
            }
        } catch (_: Exception) {
            // Track points are optional; keep the trip row.
        }
    }

    private fun loadTrips(): List<Trip> {
        val trips = ArrayList<Trip>()
        try {
            db.readableDatabase.query(
                "trips",
                arrayOf("id", "started_at", "ended_at", "duration_ms", "distance_m", "avg_speed_kmh", "max_speed_kmh", "fuel_litres"),
                null,
                null,
                null,
                null,
                "started_at DESC",
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    trips += Trip(
                        id = cursor.getLong(0),
                        startedAt = cursor.getLong(1),
                        endedAt = cursor.getLong(2),
                        durationMs = cursor.getLong(3),
                        distanceMeters = cursor.getFloat(4),
                        avgSpeedKmh = cursor.getFloat(5),
                        maxSpeedKmh = cursor.getFloat(6),
                        fuelLitres = cursor.getFloat(7),
                    )
                }
            }
        } catch (_: Exception) {
            // Return what we have.
        }
        return trips.mapIndexed { index, trip ->
            if (index >= MAX_TRIPS_WITH_TRACK) trip else trip.copy(track = loadTrack(trip.id))
        }
    }

    private fun loadTrack(tripId: Long): List<TrackPoint> {
        val points = ArrayList<TrackPoint>()
        try {
            db.readableDatabase.query(
                "track_points",
                arrayOf("lat", "lon", "ele", "time_ms", "speed_mps"),
                "trip_id = ?",
                arrayOf(tripId.toString()),
                null,
                null,
                "time_ms ASC",
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    points += TrackPoint(
                        latitude = cursor.getDouble(0),
                        longitude = cursor.getDouble(1),
                        altitudeMeters = cursor.getDouble(2),
                        timeMs = cursor.getLong(3),
                        speedMps = cursor.getFloat(4),
                    )
                }
            }
        } catch (_: Exception) {
            // Older trips have no track table rows.
        }
        return points
    }

    private class RideDb(context: Context) : SQLiteOpenHelper(context, "hnesslink_rides.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE trips (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "started_at INTEGER NOT NULL, " +
                    "ended_at INTEGER NOT NULL, " +
                    "duration_ms INTEGER NOT NULL, " +
                    "distance_m REAL NOT NULL, " +
                    "avg_speed_kmh REAL NOT NULL, " +
                    "max_speed_kmh REAL NOT NULL, " +
                    "fuel_litres REAL NOT NULL)",
            )
            createTrackTable(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createTrackTable(db)
        }

        private fun createTrackTable(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS track_points (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "trip_id INTEGER NOT NULL, " +
                    "lat REAL NOT NULL, " +
                    "lon REAL NOT NULL, " +
                    "ele REAL NOT NULL, " +
                    "time_ms INTEGER NOT NULL, " +
                    "speed_mps REAL NOT NULL)",
            )
        }
    }

    companion object {
        const val REMINDER_OIL = "oil"
        const val REMINDER_CHAIN = "chain"
        const val REMINDER_BRAKES = "brakes"
        private const val MAX_TRIPS_WITH_TRACK = 30
        private const val PREFS_NAME = "ride_stats"
        private const val KEY_KM_PER_LITRE = "km_per_litre"
        private const val KEY_OIL_INTERVAL = "oil_interval_km"
        private const val KEY_CHAIN_INTERVAL = "chain_interval_km"
        private const val KEY_BRAKES_INTERVAL = "brakes_interval_km"
        private const val KEY_OIL_DONE = "oil_done_km"
        private const val KEY_CHAIN_DONE = "chain_done_km"
        private const val KEY_BRAKES_DONE = "brakes_done_km"

        fun formatDuration(ms: Long): String {
            val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
            val h = totalSeconds / 3600
            val m = (totalSeconds % 3600) / 60
            val s = totalSeconds % 60
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        }

        fun formatDistance(meters: Float): String = when {
            meters < 1000f -> String.format(Locale.US, "%.0f m", meters)
            else -> String.format(Locale.US, "%.2f km", meters / 1000f)
        }
    }
}
