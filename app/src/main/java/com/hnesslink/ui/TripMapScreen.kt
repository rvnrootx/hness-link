package com.hnesslink.ui

import android.content.Context
import android.graphics.Paint
import android.preference.PreferenceManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ride.Trip
import com.hnesslink.export.FuelEconomyCalculator
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.util.Locale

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
    const val SLOW_COLOR = 0xFF2ECC71.toInt()
    const val MEDIUM_COLOR = 0xFFF1C40F.toInt()
    const val FAST_COLOR = 0xFFE74C3C.toInt()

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

/** Full-screen map dialog showing one ride track. */
@Composable
fun TripMapDialog(trip: Trip, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            val context = LocalContext.current
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Ride map",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val economy = FuelEconomyCalculator.perRide(trip)
                        Text(
                            text = String.format(Locale.US, "%.2f km", trip.distanceMeters / 1000f) +
                                " | ${trip.track.size} points | " +
                                FuelEconomyCalculator.formatKmPerLitre(economy),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onClose) {
                        Text("Close")
                    }
                }

                if (trip.track.size < 2) {
                    Text(
                        text = "This ride has no GPS track to show. Trips recorded before the track feature have no points.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    AndroidView(
                        factory = { ctx -> buildTripMap(ctx, trip) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        onRelease = { map ->
                            try {
                                map.onDetach()
                            } catch (_: Exception) {
                                // Map was already detached.
                            }
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LegendDot(Color(0xFF2ECC71), "< 30 km/h")
                    LegendDot(Color(0xFFF1C40F), "30-60 km/h")
                    LegendDot(Color(0xFFE74C3C), "> 60 km/h")
                }
                Text(
                    text = "Green pin = start, red pin = end. Map tiles come from OpenStreetMap and need internet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, CircleShape),
        )
        Text(
            text = "  $label",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun configureOsmdroid(context: Context) {
    try {
        val config = Configuration.getInstance()
        config.load(context, PreferenceManager.getDefaultSharedPreferences(context))
        config.userAgentValue = context.packageName
        val base = File(context.filesDir, "osmdroid")
        val tiles = File(base, "tiles")
        tiles.mkdirs()
        config.osmdroidBasePath = base
        config.osmdroidTileCache = tiles
    } catch (_: Exception) {
        // Default configuration still works for a read-only style preview.
    }
}

private fun buildTripMap(context: Context, trip: Trip): MapView {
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

private fun tintMarker(context: Context, color: Int): android.graphics.drawable.Drawable? {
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
