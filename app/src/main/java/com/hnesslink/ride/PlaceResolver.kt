package com.hnesslink.ride

import android.content.Context
import android.location.Geocoder
import com.hnesslink.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Turns a GPS point into a short place name. It tries the Android geocoder
 * first, then OpenStreetMap Nominatim when the network is there. When both
 * fail, it returns the coordinates only.
 */
object PlaceResolver {

    fun formatCoords(lat: Double, lon: Double): String =
        String.format(Locale.US, "%.4f, %.4f", lat, lon)

    suspend fun resolve(
        context: Context,
        lat: Double,
        lon: Double,
        networkEnabled: Boolean = AppSettings(context).state.value.networkEnabled,
    ): String {
        val fallback = formatCoords(lat, lon)
        if (!networkEnabled) return fallback
        val androidPlace = withContext(Dispatchers.IO) {
            withTimeoutOrNull(3_500L) { geocodeAndroid(context, lat, lon) }
        }
        if (!androidPlace.isNullOrBlank()) return androidPlace
        val networkPlace = withContext(Dispatchers.IO) {
            withTimeoutOrNull(3_500L) { geocodeNominatim(lat, lon) }
        }
        return networkPlace?.takeIf { it.isNotBlank() } ?: fallback
    }

    private fun geocodeAndroid(context: Context, lat: Double, lon: Double): String? {
        return try {
            if (!Geocoder.isPresent()) return null
            val geocoder = Geocoder(context, Locale.getDefault())
            @Suppress("DEPRECATION")
            val results = geocoder.getFromLocation(lat, lon, 1)
            val address = results?.firstOrNull() ?: return null
            val parts = listOfNotNull(
                address.thoroughfare ?: address.featureName,
                address.locality ?: address.subAdminArea ?: address.adminArea,
            ).map { it.trim() }.filter { it.isNotBlank() }.distinct()
            parts.take(2).joinToString(", ").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun geocodeNominatim(lat: Double, lon: Double): String? {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(
                "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=16&lat=$lat&lon=$lon",
            )
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 3_000
                readTimeout = 3_000
                setRequestProperty("User-Agent", "HnessLink/1.0 (Android; com.hnesslink)")
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode != 200) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parseNominatim(body)
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    /** Parses a Nominatim reverse JSON reply into a short "road, place" name. */
    fun parseNominatim(json: String): String? {
        return try {
            val root = Json.parseToJsonElement(json).jsonObject
            val address = root["address"]?.jsonObject
            val parts = ArrayList<String>()
            if (address != null) {
                val road = address["road"]?.jsonPrimitive?.contentOrNull
                    ?: address["pedestrian"]?.jsonPrimitive?.contentOrNull
                    ?: address["neighbourhood"]?.jsonPrimitive?.contentOrNull
                val place = address["suburb"]?.jsonPrimitive?.contentOrNull
                    ?: address["village"]?.jsonPrimitive?.contentOrNull
                    ?: address["town"]?.jsonPrimitive?.contentOrNull
                    ?: address["city"]?.jsonPrimitive?.contentOrNull
                    ?: address["county"]?.jsonPrimitive?.contentOrNull
                if (!road.isNullOrBlank()) parts += road
                if (!place.isNullOrBlank() && place != road) parts += place
            }
            if (parts.isNotEmpty()) return parts.take(2).joinToString(", ")
            root["display_name"]?.jsonPrimitive?.contentOrNull
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.take(2)
                ?.joinToString(", ")
                ?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }
}
