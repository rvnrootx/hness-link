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
import com.hnesslink.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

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

/** One saved trip summary. Track points are loaded on demand from the local database. */
data class Trip(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long,
    val durationMs: Long,
    val distanceMeters: Float,
    val avgSpeedKmh: Float,
    val maxSpeedKmh: Float,
    val startLat: Double = 0.0,
    val startLon: Double = 0.0,
    val endLat: Double = 0.0,
    val endLon: Double = 0.0,
    val startPlace: String = "",
    val endPlace: String = "",
    val endedOnPowerOff: Boolean = false,
    val track: List<TrackPoint> = emptyList(),
)

/** Live state of the trip that is recording now. */
data class ActiveTrip(
    val id: Long = 0L,
    val startedAt: Long = 0L,
    val distanceMeters: Float = 0f,
    val maxSpeedKmh: Float = 0f,
    val pointCount: Int = 0,
) {
    val isActive: Boolean get() = startedAt > 0L

    fun avgSpeedKmh(nowMs: Long): Float {
        val seconds = ((nowMs - startedAt) / 1000.0).coerceAtLeast(0.0)
        if (seconds <= 0.0) return 0f
        return (distanceMeters / seconds * 3.6).toFloat()
    }
}

data class RideStatsState(
    val trips: List<Trip> = emptyList(),
    val active: ActiveTrip? = null,
    val gpsActive: Boolean = false,
)

/**
 * Automatic GPS trip recorder for RoadSync Trip History.
 *
 * A trip starts when the bike connects and stops when it disconnects or turns
 * off. All trips and track points live in a small local SQLite database.
 * GPS updates run only while a trip is active. Points are written in batches
 * and the trip row is created at start, so a killed app keeps the trip so far.
 */
class RideStatsManager(context: Context) {

    private val appContext = context.applicationContext
    private val db = RideDb(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())

    // One background thread keeps database writes in order and off the main thread.
    private val dbExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "HnessLink-trip-db").apply { isDaemon = true }
    }
    private val placeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(RideStatsState())
    val state: StateFlow<RideStatsState> = _state.asStateFlow()

    private val lock = Any()
    private var liveStartMs: Long? = null
    private var activeTripId = 0L
    private var startPending = false
    private var liveDistanceMeters = 0f
    private var liveMaxSpeedMps = 0f
    private var livePointCount = 0
    private var lastLocation: Location? = null
    private var listening = false
    private var startLat = 0.0
    private var startLon = 0.0
    private var endLat = 0.0
    private var endLon = 0.0
    private var startPlaceResolved = false
    private var startPlaceRequested = false
    private var lastFlushAtMs = 0L
    private val pendingPoints = ArrayList<TrackPoint>()

    private val flushRunnable = Runnable { flushPendingPoints() }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            onNewLocation(location)
        }
    }

    init {
        dbExecutor.execute {
            recoverOrphanTrip()
            _state.update { it.copy(trips = loadTrips()) }
        }
    }

    // ---------------------------------------------------------------------
    // Trip lifecycle
    // ---------------------------------------------------------------------

    /** Starts a trip when the bike connects. Does nothing when a trip is already running. */
    fun startRide() {
        val start = System.currentTimeMillis()
        synchronized(lock) {
            if (liveStartMs != null || startPending) return
            liveStartMs = start
            activeTripId = 0L
            startPending = true
            liveDistanceMeters = 0f
            liveMaxSpeedMps = 0f
            livePointCount = 0
            lastLocation = null
            startLat = 0.0
            startLon = 0.0
            endLat = 0.0
            endLon = 0.0
            startPlaceResolved = false
            startPlaceRequested = false
            pendingPoints.clear()
            lastFlushAtMs = start
            _state.update {
                it.copy(
                    active = ActiveTrip(startedAt = start),
                    gpsActive = false,
                )
            }
        }
        Logger.info("Trip recording started automatically.")
        dbExecutor.execute {
            val id = insertTripRow(start)
            synchronized(lock) {
                activeTripId = id
                startPending = false
                maybeRequestStartPlaceLocked()
            }
            flushPendingPoints()
        }
        startLocationUpdates()
        mainHandler.removeCallbacks(flushRunnable)
        mainHandler.postDelayed(flushRunnable, FLUSH_INTERVAL_MS)
    }

    /**
     * Stops the active trip when the bike disconnects or turns off.
     * [endedOnPowerOff] is true when the bike closed the BLE link by itself.
     */
    fun stopRide(endedOnPowerOff: Boolean = false) {
        val end = System.currentTimeMillis()
        val tripId: Long
        val start: Long
        val duration: Long
        val distance: Float
        val maxSpeedKmh: Float
        val pointCount: Int
        val finalStartLat: Double
        val finalStartLon: Double
        val finalEndLat: Double
        val finalEndLon: Double
        val remaining: List<TrackPoint>
        val startPlace: String
        val startPlaceDone: Boolean

        synchronized(lock) {
            val started = liveStartMs ?: return
            mainHandler.removeCallbacks(flushRunnable)
            stopLocationUpdatesLocked()
            start = started
            duration = (end - start).coerceAtLeast(0L)
            distance = liveDistanceMeters
            maxSpeedKmh = liveMaxSpeedMps * 3.6f
            pointCount = livePointCount
            finalStartLat = startLat
            finalStartLon = startLon
            finalEndLat = endLat
            finalEndLon = endLon
            remaining = pendingPoints.toList()
            pendingPoints.clear()
            tripId = activeTripId
            startPlace = ""
            startPlaceDone = startPlaceResolved
            liveStartMs = null
            activeTripId = 0L
            startPending = false
            liveDistanceMeters = 0f
            liveMaxSpeedMps = 0f
            livePointCount = 0
            lastLocation = null
            _state.update { it.copy(active = null, gpsActive = false) }
        }

        Logger.info(
            "Trip recording stopped (${if (endedOnPowerOff) "bike power off" else "disconnect"}): " +
                String.format(Locale.US, "%.2f km, %s", distance / 1000f, formatDurationUi(duration)),
        )

        dbExecutor.execute {
            if (tripId <= 0L) return@execute
            if (remaining.isNotEmpty()) insertTrackPoints(tripId, remaining)
            val keep = pointCount > 0 && duration >= MIN_TRIP_DURATION_MS && distance >= MIN_TRIP_DISTANCE_M
            if (!keep) {
                deleteTripRows(tripId)
                _state.update { it.copy(trips = loadTrips()) }
                return@execute
            }
            val avgKmh = if (duration > 0L) (distance / (duration / 1000.0) * 3.6).toFloat() else 0f
            val initialEndPlace = if (finalEndLat != 0.0 || finalEndLon != 0.0) {
                PlaceResolver.formatCoords(finalEndLat, finalEndLon)
            } else {
                ""
            }
            updateTripFinished(
                tripId = tripId,
                endedAt = end,
                durationMs = duration,
                distanceMeters = distance,
                avgSpeedKmh = avgKmh,
                maxSpeedKmh = maxSpeedKmh,
                endLat = finalEndLat,
                endLon = finalEndLon,
                endPlace = initialEndPlace,
                endedOnPowerOff = endedOnPowerOff,
            )
            _state.update { it.copy(trips = loadTrips()) }
            if (finalEndLat != 0.0 || finalEndLon != 0.0) {
                resolveEndPlace(tripId, finalEndLat, finalEndLon)
            }
            if (!startPlaceDone && (finalStartLat != 0.0 || finalStartLon != 0.0)) {
                resolveStartPlace(tripId, finalStartLat, finalStartLon)
            }
        }
    }

    /** Loads the GPS track for one trip from the database. */
    fun trackFor(tripId: Long): List<TrackPoint> = loadTrack(tripId)

    /** Deletes one trip and its track points. */
    fun deleteTrip(tripId: Long) {
        dbExecutor.execute {
            deleteTripRows(tripId)
            _state.update { it.copy(trips = loadTrips()) }
        }
    }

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
            Logger.error("Trip recording: location permission is not granted.")
            _state.update { it.copy(gpsActive = false) }
            return
        }
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        var started = false
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (manager.isProviderEnabled(provider)) {
                    manager.requestLocationUpdates(
                        provider,
                        GPS_INTERVAL_MS,
                        GPS_MIN_DISTANCE_M,
                        locationListener,
                        Looper.getMainLooper(),
                    )
                    started = true
                }
            } catch (_: SecurityException) {
                // Permission was revoked.
            } catch (_: IllegalArgumentException) {
                // Provider does not exist on this phone.
            }
        }
        synchronized(lock) { listening = started }
        _state.update { it.copy(gpsActive = started) }
        Logger.info(if (started) "Trip GPS updates started." else "Trip GPS: no location provider is enabled.")
    }

    private fun stopLocationUpdatesLocked() {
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
        val now = System.currentTimeMillis()
        var shouldFlush = false
        var startPoint: Pair<Double, Double>? = null
        var tripIdForPlace = 0L
        var requestStartPlace = false

        synchronized(lock) {
            val started = liveStartMs ?: return
            val previous = lastLocation
            var derivedMps = 0f
            if (previous != null) {
                val results = FloatArray(1)
                Location.distanceBetween(
                    previous.latitude,
                    previous.longitude,
                    location.latitude,
                    location.longitude,
                    results,
                )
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
            val point = TrackPoint(
                latitude = location.latitude,
                longitude = location.longitude,
                altitudeMeters = if (location.hasAltitude()) location.altitude else 0.0,
                timeMs = if (location.time > 0L) location.time else now,
                speedMps = if (speedMps.isFinite() && speedMps >= 0f) speedMps else 0f,
            )
            if (livePointCount == 0) {
                startLat = location.latitude
                startLon = location.longitude
                startPoint = startLat to startLon
            }
            endLat = location.latitude
            endLon = location.longitude
            pendingPoints.add(point)
            livePointCount++
            lastLocation = location
            if (pendingPoints.size >= BATCH_SIZE || now - lastFlushAtMs >= FLUSH_INTERVAL_MS) {
                shouldFlush = true
            }
            if (!startPlaceRequested && activeTripId > 0L && startPoint != null) {
                startPlaceRequested = true
                tripIdForPlace = activeTripId
                requestStartPlace = true
            }
            _state.update {
                it.copy(
                    active = ActiveTrip(
                        id = activeTripId,
                        startedAt = started,
                        distanceMeters = liveDistanceMeters,
                        maxSpeedKmh = liveMaxSpeedMps * 3.6f,
                        pointCount = livePointCount,
                    ),
                    gpsActive = true,
                )
            }
        }

        if (requestStartPlace && startPoint != null) {
            resolveStartPlace(tripIdForPlace, startPoint.first, startPoint.second)
        }
        if (shouldFlush) flushPendingPoints()
    }

    private fun maybeRequestStartPlaceLocked() {
        if (startPlaceRequested || activeTripId <= 0L) return
        if (startLat == 0.0 && startLon == 0.0) return
        startPlaceRequested = true
        val id = activeTripId
        val lat = startLat
        val lon = startLon
        placeScope.launch { resolveStartPlace(id, lat, lon) }
    }

    private fun flushPendingPoints() {
        val points: List<TrackPoint>
        val tripId: Long
        val started: Long
        val distance: Float
        val maxSpeedMps: Float
        val pointCount: Int
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (pendingPoints.isEmpty()) return
            points = pendingPoints.toList()
            pendingPoints.clear()
            lastFlushAtMs = now
            tripId = activeTripId
            started = liveStartMs ?: return
            distance = liveDistanceMeters
            maxSpeedMps = liveMaxSpeedMps
            pointCount = livePointCount
        }
        if (tripId <= 0L) {
            synchronized(lock) { pendingPoints.addAll(0, points) }
            return
        }
        dbExecutor.execute {
            insertTrackPoints(tripId, points)
            val duration = (now - started).coerceAtLeast(0L)
            val avgKmh = if (duration > 0L) (distance / (duration / 1000.0) * 3.6).toFloat() else 0f
            updateTripProgress(tripId, duration, distance, avgKmh, maxSpeedMps * 3.6f, pointCount)
        }
    }

    private fun resolveStartPlace(tripId: Long, lat: Double, lon: Double) {
        placeScope.launch {
            val place = PlaceResolver.resolve(appContext, lat, lon)
            dbExecutor.execute {
                try {
                    val values = ContentValues().apply { put("start_place", place) }
                    db.writableDatabase.update("trips", values, "id = ?", arrayOf(tripId.toString()))
                } catch (_: Exception) {
                    // Keep the trip even when the place update fails.
                }
                synchronized(lock) {
                    if (activeTripId == tripId) startPlaceResolved = true
                }
                _state.update { state ->
                    state.copy(
                        trips = state.trips.map { trip ->
                            if (trip.id == tripId) trip.copy(startPlace = place) else trip
                        },
                    )
                }
            }
        }
    }

    private fun resolveEndPlace(tripId: Long, lat: Double, lon: Double) {
        placeScope.launch {
            val place = PlaceResolver.resolve(appContext, lat, lon)
            dbExecutor.execute {
                try {
                    val values = ContentValues().apply { put("end_place", place) }
                    db.writableDatabase.update("trips", values, "id = ?", arrayOf(tripId.toString()))
                } catch (_: Exception) {
                    // Keep the trip even when the place update fails.
                }
                _state.update { state ->
                    state.copy(
                        trips = state.trips.map { trip ->
                            if (trip.id == tripId) trip.copy(endPlace = place) else trip
                        },
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Database
    // ---------------------------------------------------------------------

    private fun insertTripRow(startedAt: Long): Long {
        var rowId = -1L
        try {
            val values = ContentValues().apply {
                put("started_at", startedAt)
                put("ended_at", 0L)
                put("duration_ms", 0L)
                put("distance_m", 0f)
                put("avg_speed_kmh", 0f)
                put("max_speed_kmh", 0f)
                put("fuel_litres", 0f)
                put("start_lat", 0.0)
                put("start_lon", 0.0)
                put("end_lat", 0.0)
                put("end_lon", 0.0)
                put("start_place", "")
                put("end_place", "")
                put("ended_on_power_off", 0)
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

    private fun updateTripProgress(
        tripId: Long,
        durationMs: Long,
        distanceMeters: Float,
        avgSpeedKmh: Float,
        maxSpeedKmh: Float,
        pointCount: Int,
    ) {
        try {
            val values = ContentValues().apply {
                put("duration_ms", durationMs)
                put("distance_m", distanceMeters)
                put("avg_speed_kmh", avgSpeedKmh)
                put("max_speed_kmh", maxSpeedKmh)
            }
            db.writableDatabase.update("trips", values, "id = ?", arrayOf(tripId.toString()))
        } catch (_: Exception) {
            // Recovery rebuilds stats from track points.
        }
    }

    private fun updateTripFinished(
        tripId: Long,
        endedAt: Long,
        durationMs: Long,
        distanceMeters: Float,
        avgSpeedKmh: Float,
        maxSpeedKmh: Float,
        endLat: Double,
        endLon: Double,
        endPlace: String,
        endedOnPowerOff: Boolean,
    ) {
        try {
            val values = ContentValues().apply {
                put("ended_at", endedAt)
                put("duration_ms", durationMs)
                put("distance_m", distanceMeters)
                put("avg_speed_kmh", avgSpeedKmh)
                put("max_speed_kmh", maxSpeedKmh)
                put("end_lat", endLat)
                put("end_lon", endLon)
                put("end_place", endPlace)
                put("ended_on_power_off", if (endedOnPowerOff) 1 else 0)
            }
            db.writableDatabase.update("trips", values, "id = ?", arrayOf(tripId.toString()))
        } catch (_: Exception) {
            // Keep the in-memory list if the update fails.
        }
    }

    private fun deleteTripRows(tripId: Long) {
        try {
            val dbw = db.writableDatabase
            dbw.delete("track_points", "trip_id = ?", arrayOf(tripId.toString()))
            dbw.delete("trips", "id = ?", arrayOf(tripId.toString()))
        } catch (_: Exception) {
            // Keep the in-memory list if the delete fails.
        }
    }

    /**
     * Finishes a trip left open when the app process was killed.
     * The trip row and flushed track points are already in the database.
     */
    private fun recoverOrphanTrip() {
        try {
            val dbw = db.writableDatabase
            val openIds = ArrayList<Long>()
            db.readableDatabase.query(
                "trips",
                arrayOf("id"),
                "ended_at = 0",
                null,
                null,
                null,
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) openIds += cursor.getLong(0)
            }
            for (id in openIds) {
                val track = loadTrack(id)
                if (track.isEmpty()) {
                    deleteTripRows(id)
                    continue
                }
                val startedAt = tripStartedAt(id) ?: track.first().timeMs
                val last = track.last()
                val end = maxOf(last.timeMs, startedAt)
                val duration = (end - startedAt).coerceAtLeast(0L)
                var distance = 0f
                var maxSpeed = 0f
                for (i in track.indices) {
                    val p = track[i]
                    if (p.speedMps > maxSpeed && p.speedMps < 60f) maxSpeed = p.speedMps
                    if (i > 0) {
                        val prev = track[i - 1]
                        val results = FloatArray(1)
                        Location.distanceBetween(prev.latitude, prev.longitude, p.latitude, p.longitude, results)
                        val seconds = ((p.timeMs - prev.timeMs) / 1000.0).coerceAtLeast(0.0)
                        val maxPlausible = 60.0 * seconds + 100.0
                        if (results[0] >= 0.5f && results[0] <= maxPlausible) distance += results[0]
                    }
                }
                val avg = if (duration > 0L) (distance / (duration / 1000.0) * 3.6).toFloat() else 0f
                val first = track.first()
                val values = ContentValues().apply {
                    put("ended_at", end)
                    put("duration_ms", duration)
                    put("distance_m", distance)
                    put("avg_speed_kmh", avg)
                    put("max_speed_kmh", maxSpeed * 3.6f)
                    put("start_lat", first.latitude)
                    put("start_lon", first.longitude)
                    put("end_lat", last.latitude)
                    put("end_lon", last.longitude)
                    put("start_place", PlaceResolver.formatCoords(first.latitude, first.longitude))
                    put("end_place", PlaceResolver.formatCoords(last.latitude, last.longitude))
                    put("ended_on_power_off", 0)
                }
                dbw.update("trips", values, "id = ?", arrayOf(id.toString()))
                Logger.info("Recovered trip $id after app restart (${track.size} points).")
                resolveStartPlace(id, first.latitude, first.longitude)
                resolveEndPlace(id, last.latitude, last.longitude)
            }
        } catch (_: Exception) {
            // Recovery is best effort.
        }
    }

    private fun tripStartedAt(tripId: Long): Long? {
        try {
            db.readableDatabase.query(
                "trips",
                arrayOf("started_at"),
                "id = ?",
                arrayOf(tripId.toString()),
                null,
                null,
                null,
            ).use { cursor ->
                if (cursor.moveToFirst()) return cursor.getLong(0)
            }
        } catch (_: Exception) {
            // Fall through.
        }
        return null
    }

    private fun loadTrips(): List<Trip> {
        val trips = ArrayList<Trip>()
        try {
            db.readableDatabase.query(
                "trips",
                arrayOf(
                    "id", "started_at", "ended_at", "duration_ms", "distance_m",
                    "avg_speed_kmh", "max_speed_kmh", "start_lat", "start_lon",
                    "end_lat", "end_lon", "start_place", "end_place", "ended_on_power_off",
                ),
                "ended_at > 0",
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
                        startLat = cursor.getDouble(7),
                        startLon = cursor.getDouble(8),
                        endLat = cursor.getDouble(9),
                        endLon = cursor.getDouble(10),
                        startPlace = cursor.getString(11).orEmpty(),
                        endPlace = cursor.getString(12).orEmpty(),
                        endedOnPowerOff = cursor.getInt(13) != 0,
                    )
                }
            }
        } catch (_: Exception) {
            // Return what we have.
        }
        return trips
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

    private class RideDb(context: Context) : SQLiteOpenHelper(context, "hnesslink_rides.db", null, 3) {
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
                    "fuel_litres REAL NOT NULL, " +
                    "start_lat REAL NOT NULL DEFAULT 0, " +
                    "start_lon REAL NOT NULL DEFAULT 0, " +
                    "end_lat REAL NOT NULL DEFAULT 0, " +
                    "end_lon REAL NOT NULL DEFAULT 0, " +
                    "start_place TEXT NOT NULL DEFAULT '', " +
                    "end_place TEXT NOT NULL DEFAULT '', " +
                    "ended_on_power_off INTEGER NOT NULL DEFAULT 0)",
            )
            createTrackTable(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createTrackTable(db)
            if (oldVersion < 3) {
                val columns = listOf(
                    "start_lat REAL NOT NULL DEFAULT 0",
                    "start_lon REAL NOT NULL DEFAULT 0",
                    "end_lat REAL NOT NULL DEFAULT 0",
                    "end_lon REAL NOT NULL DEFAULT 0",
                    "start_place TEXT NOT NULL DEFAULT ''",
                    "end_place TEXT NOT NULL DEFAULT ''",
                    "ended_on_power_off INTEGER NOT NULL DEFAULT 0",
                )
                for (column in columns) {
                    try {
                        db.execSQL("ALTER TABLE trips ADD COLUMN $column")
                    } catch (_: Exception) {
                        // Column already exists.
                    }
                }
            }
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
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_track_trip ON track_points(trip_id, time_ms)")
        }
    }

    companion object {
        private const val GPS_INTERVAL_MS = 2_000L
        private const val GPS_MIN_DISTANCE_M = 3f
        private const val BATCH_SIZE = 8
        private const val FLUSH_INTERVAL_MS = 10_000L
        private const val MIN_TRIP_DURATION_MS = 10_000L
        private const val MIN_TRIP_DISTANCE_M = 10f

        fun formatDuration(ms: Long): String = formatDurationUi(ms)

        fun formatDistance(meters: Float): String = when {
            meters < 1000f -> String.format(Locale.US, "%.0f m", meters)
            else -> String.format(Locale.US, "%.2f km", meters / 1000f)
        }
    }
}
