package com.hnesslink.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import kotlin.math.roundToInt

/** Live position and breadcrumb trail for the small map on the menu and the big map on Navigation. */
data class LiveMapUiState(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val speedKmh: Float = 0f,
    val headingDeg: Float = 0f,
    val accuracyM: Float = 0f,
    val timeMs: Long = 0L,
    val trail: List<Pair<Double, Double>> = emptyList(),
    val destination: Pair<Double, Double>? = null,
    val tracking: Boolean = false,
) {
    val hasFix: Boolean get() = latitude != null && longitude != null
}

private const val MAP_ROUTE_COLOR = 0xFF53C8FF.toInt()
private const val MAP_MARKER_COLOR = 0xFF53C8FF.toInt()
private const val MAP_DEST_COLOR = 0xFFFFC857.toInt()

/** Eight-point compass label for a heading in degrees. */
fun compassLabel(headingDeg: Float): String {
    val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val norm = ((headingDeg % 360f) + 360f) % 360f
    return dirs[(norm / 45f).roundToInt() % 8]
}

/** Real OpenStreetMap view that follows the phone location and draws the ridden trail. */
@Composable
fun LiveMapPreview(
    vm: HnessViewModel,
    modifier: Modifier = Modifier,
    mini: Boolean = true,
) {
    val live by vm.liveMapState.collectAsStateWithLifecycle()
    val settings by vm.settingsState.collectAsStateWithLifecycle()
    val networkEnabled = settings.settings.networkEnabled
    val lifecycleOwner = LocalLifecycleOwner.current

    // Track location only while the map is on screen and the app is in front.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> vm.startLiveMap()
                Lifecycle.Event.ON_STOP -> vm.stopLiveMap()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            vm.startLiveMap()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                vm.stopLiveMap()
            }
        }
    }

    key(networkEnabled) {
        AndroidView(
            modifier = modifier.fillMaxSize(),
            factory = { ctx ->
                configureOsmdroid(ctx, networkEnabled)
                val map = (if (mini) PreviewMapView(ctx) else MapView(ctx)).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(false)
                setBuiltInZoomControls(false)
                minZoomLevel = 4.0
                maxZoomLevel = 19.0
                controller.setZoom(if (mini) 16.5 else 16.0)
            }
            val holder = MapHolder(
                map = map,
                markerIcon = tintMarker(ctx, MAP_MARKER_COLOR),
                destinationIcon = tintMarker(ctx, MAP_DEST_COLOR),
                mini = mini,
            )
            map.tag = holder
            map.overlays.add(holder.route)
            map.overlays.add(holder.marker)
            map.onResume()
            updateLiveMap(holder, live)
            map
        },
        update = { map ->
            val holder = map.tag as? MapHolder ?: return@AndroidView
            updateLiveMap(holder, live)
        },
        onRelease = { map ->
            try {
                map.onPause()
                map.onDetach()
            } catch (_: Exception) {
                // Map may already be detached.
            }
        },
        )
    }
}

private class MapHolder(
    val map: MapView,
    markerIcon: android.graphics.drawable.Drawable?,
    destinationIcon: android.graphics.drawable.Drawable?,
    mini: Boolean,
) {
    val marker = Marker(map).apply {
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        icon = markerIcon
    }
    val destinationMarker = Marker(map).apply {
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        icon = destinationIcon
    }
    val route = Polyline(map).apply {
        outlinePaint.color = MAP_ROUTE_COLOR
        outlinePaint.strokeWidth = if (mini) 8f else 14f
        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
        outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
    }
    var destinationAdded = false
    var lastTrailSize = -1
    var lastTrailFirst: Pair<Double, Double>? = null
    var lastCenterLat: Double? = null
    var lastCenterLon: Double? = null
}

private fun updateLiveMap(holder: MapHolder, live: LiveMapUiState) {
    val map = holder.map
    val lat = live.latitude
    val lon = live.longitude
    if (lat != null && lon != null) {
        val geo = GeoPoint(lat, lon)
        holder.marker.position = geo
        val moved = holder.lastCenterLat == null ||
            distanceMeters(holder.lastCenterLat!!, holder.lastCenterLon!!, lat, lon) > 0.5f
        if (moved) {
            map.controller.setCenter(geo)
            holder.lastCenterLat = lat
            holder.lastCenterLon = lon
            map.invalidate()
        }
    }

    val trail = live.trail
    val first = trail.firstOrNull()
    if (trail.size >= 2) {
        if (trail.size != holder.lastTrailSize || first != holder.lastTrailFirst) {
            holder.route.setPoints(trail.map { GeoPoint(it.first, it.second) })
            holder.lastTrailSize = trail.size
            holder.lastTrailFirst = first
            map.invalidate()
        }
    } else if (holder.lastTrailSize != 0) {
        holder.route.setPoints(emptyList())
        holder.lastTrailSize = 0
        holder.lastTrailFirst = null
        map.invalidate()
    }

    val dest = live.destination
    if (dest != null) {
        holder.destinationMarker.position = GeoPoint(dest.first, dest.second)
        if (!holder.destinationAdded) {
            map.overlays.add(holder.destinationMarker)
            holder.destinationAdded = true
            map.invalidate()
        }
    } else if (holder.destinationAdded) {
        map.overlays.remove(holder.destinationMarker)
        holder.destinationAdded = false
        map.invalidate()
    }
}

/** Map view for the small menu preview. It ignores touches so the tile tap opens Navigation. */
private class PreviewMapView(context: android.content.Context) : MapView(context) {
    override fun onTouchEvent(event: android.view.MotionEvent?): Boolean = false
    override fun dispatchTouchEvent(event: android.view.MotionEvent?): Boolean = false
}

private fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
    val result = FloatArray(1)
    android.location.Location.distanceBetween(lat1, lon1, lat2, lon2, result)
    return result[0]
}
