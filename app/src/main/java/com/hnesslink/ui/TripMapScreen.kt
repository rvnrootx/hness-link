package com.hnesslink.ui

import android.content.Context
import android.graphics.Paint
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.hnesslink.AppSettings
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ride.Trip
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File

enum class SpeedBand { SLOW, MEDIUM, FAST }

data class ColoredSegment(
    val startLat: Double,
    val startLon: Double,
    val endLat: Double,
    val endLon: Double,
    val band: SpeedBand,
    val colorArgb: Int,
)

/** Feature 6: splits a GPS track into speed-coloured segments for the map. */
object TripMapColors {
    const val SLOW_MAX_KMH = 30.0
    const val FAST_MIN_KMH = 60.0
    const val SLOW_COLOR = 0xFF53C8FF.toInt()
    const val MEDIUM_COLOR = 0xFFFFC857.toInt()
    const val FAST_COLOR = 0xFFFF6B6B.toInt()

    /** Under 30 km/h is slow (green), 30-60 is medium (yellow), over 60 is fast (red). */
    fun bandForSpeedKmh(speedKmh: Double): SpeedBand = when {
        speedKmh < SLOW_MAX_KMH -> SpeedBand.SLOW
        speedKmh <= FAST_MIN_KMH -> SpeedBand.MEDIUM
        else -> SpeedBand.FAST
    }

    fun colorFor(band: SpeedBand): Int = when (band) {
        SpeedBand.SLOW -> SLOW_COLOR
        SpeedBand.MEDIUM -> MEDIUM_COLOR
        SpeedBand.FAST -> FAST_COLOR
    }

    /**
     * One coloured segment for every pair of consecutive track points, using
     * the speed recorded at the end of that pair. The point list matches the
     * recorded track in order.
     */
    fun segmentsFor(track: List<TrackPoint>): List<ColoredSegment> {
        if (track.size < 2) return emptyList()
        val out = ArrayList<ColoredSegment>(track.size - 1)
        for (i in 0 until track.size - 1) {
            val a = track[i]
            val b = track[i + 1]
            val band = bandForSpeedKmh(b.speedMps * 3.6)
            out += ColoredSegment(
                startLat = a.latitude,
                startLon = a.longitude,
                endLat = b.latitude,
                endLon = b.longitude,
                band = band,
                colorArgb = colorFor(band),
            )
        }
        return out
    }
}

internal fun configureOsmdroid(
    context: Context,
    networkEnabled: Boolean = AppSettings(context).state.value.networkEnabled,
) {
    try {
        val config = Configuration.getInstance()
        config.load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        config.userAgentValue = context.packageName
        config.setTileDownloadThreads(if (networkEnabled) 1.toShort() else 0.toShort())
        val base = File(context.filesDir, "osmdroid")
        val tiles = File(base, "tiles")
        tiles.mkdirs()
        config.osmdroidBasePath = base
        config.osmdroidTileCache = tiles
    } catch (_: Exception) {
        // Default configuration still works for a read-only style preview.
    }
}

/** Ride map with a single clean route line in the HnessLink accent colour. */
internal fun buildRideMap(context: Context, track: List<TrackPoint>, tripId: Long): MapView {
    configureOsmdroid(context)
    val map = MapView(context)
    map.setTileSource(TileSourceFactory.MAPNIK)
    map.setMultiTouchControls(true)
    map.minZoomLevel = 3.0
    map.maxZoomLevel = 19.0

    val first = track.first()
    map.controller.setZoom(15.0)
    map.controller.setCenter(GeoPoint(first.latitude, first.longitude))

    val line = Polyline(map)
    line.setPoints(track.map { GeoPoint(it.latitude, it.longitude) })
    line.outlinePaint.color = RIDE_ROUTE_COLOR
    line.outlinePaint.strokeWidth = 10f
    line.outlinePaint.strokeCap = Paint.Cap.ROUND
    line.outlinePaint.strokeJoin = Paint.Join.ROUND
    map.overlays.add(line)

    val startMarker = Marker(map).apply {
        position = GeoPoint(first.latitude, first.longitude)
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        icon = tintMarker(context, RIDE_ROUTE_COLOR)
    }
    map.overlays.add(startMarker)

    val points = track.map { GeoPoint(it.latitude, it.longitude) }
    val bounds = BoundingBox.fromGeoPoints(points)
    map.post {
        try {
            map.zoomToBoundingBox(bounds, true, 140)
        } catch (_: Exception) {
            // Keep the default zoom when bounds are degenerate.
        }
        map.invalidate()
    }
    return map
}

private const val RIDE_ROUTE_COLOR = 0xFF53C8FF.toInt()

internal fun buildTripMap(context: Context, trip: Trip): MapView {
    configureOsmdroid(context)
    val map = MapView(context)
    map.setTileSource(TileSourceFactory.MAPNIK)
    map.setMultiTouchControls(true)
    map.minZoomLevel = 3.0
    map.maxZoomLevel = 19.0

    val first = trip.track.first()
    val last = trip.track.last()
    map.controller.setZoom(15.0)
    map.controller.setCenter(GeoPoint(first.latitude, first.longitude))

    for (segment in TripMapColors.segmentsFor(trip.track)) {
        val line = Polyline(map)
        line.setPoints(
            listOf(
                GeoPoint(segment.startLat, segment.startLon),
                GeoPoint(segment.endLat, segment.endLon),
            ),
        )
        line.outlinePaint.color = segment.colorArgb
        line.outlinePaint.strokeWidth = 9f
        line.outlinePaint.strokeCap = Paint.Cap.ROUND
        line.outlinePaint.strokeJoin = Paint.Join.ROUND
        map.overlays.add(line)
    }

    val startMarker = Marker(map).apply {
        position = GeoPoint(first.latitude, first.longitude)
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        title = "Start"
        icon = tintMarker(context, TripMapColors.SLOW_COLOR)
    }
    val endMarker = Marker(map).apply {
        position = GeoPoint(last.latitude, last.longitude)
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        title = "End"
        icon = tintMarker(context, TripMapColors.FAST_COLOR)
    }
    map.overlays.add(startMarker)
    map.overlays.add(endMarker)

    val points = trip.track.map { GeoPoint(it.latitude, it.longitude) }
    val bounds = BoundingBox.fromGeoPoints(points)
    map.post {
        try {
            map.zoomToBoundingBox(bounds, true, 100)
        } catch (_: Exception) {
            // Keep the default zoom when bounds are degenerate.
        }
        map.invalidate()
    }
    return map
}

internal fun tintMarker(context: Context, color: Int): android.graphics.drawable.Drawable? {
    val drawable = ContextCompat.getDrawable(context, org.osmdroid.library.R.drawable.marker_default)
        ?.mutate()
    if (drawable != null) {
        try {
            DrawableCompat.setTint(drawable, color)
        } catch (_: Exception) {
            // Untinted marker is still visible.
        }
    }
    return drawable
}
