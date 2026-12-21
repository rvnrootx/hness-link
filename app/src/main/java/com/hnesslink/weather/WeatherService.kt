package com.hnesslink.weather

import com.hnesslink.model.Weather
import com.hnesslink.util.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class WeatherState(
    val current: Weather? = null,
    val destination: Weather? = null,
    val loading: Boolean = false,
    val message: String? = null,
)

/**
 * Feature 5: current and destination weather from Open-Meteo (free, no API key).
 * Results are cached for 30 minutes per rounded location.
 */
class WeatherService(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val fetcher: (Double, Double) -> Weather? = ::httpFetch,
) {

    private val _state = MutableStateFlow(WeatherState())
    val state: StateFlow<WeatherState> = _state.asStateFlow()

    private val cache = HashMap<String, Weather>()

    fun markLoading() {
        _state.update { it.copy(loading = true, message = null) }
    }

    fun setCurrent(weather: Weather) {
        _state.update { it.copy(current = weather, loading = false, message = null) }
    }

    fun setDestination(weather: Weather?) {
        _state.update { it.copy(destination = weather) }
    }

    fun setMessage(message: String) {
        _state.update { it.copy(loading = false, message = message) }
    }

    /** Returns weather at the coordinates, from cache when it is under 30 minutes old. */
    fun getCurrent(lat: Double, lon: Double): Weather? {
        val key = cacheKey(lat, lon)
        val now = clock()
        synchronized(cache) {
            val cached = cache[key]
            if (cached != null && now - cached.fetchedAtMs in 0..CACHE_MS) return cached
        }
        val fresh = try {
            fetcher(lat, lon)
        } catch (e: Exception) {
            Logger.error("Weather request failed: ${e.message}.")
            null
        } ?: return null
        synchronized(cache) {
            cache[key] = fresh
            if (cache.size > 16) cache.clear()
        }
        return fresh
    }

    /** Weather at the navigation destination. Same API and cache as [getCurrent]. */
    fun getDestination(destLat: Double, destLon: Double): Weather? {
        val weather = getCurrent(destLat, destLon)
        if (weather != null) setDestination(weather)
        return weather
    }

    companion object {
        const val CACHE_MS = 30 * 60 * 1000L

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        fun cacheKey(lat: Double, lon: Double): String =
            String.format(Locale.US, "%.2f,%.2f", lat, lon)

        fun buildUrl(lat: Double, lon: Double): String = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,weather_code,wind_speed_10m,relative_humidity_2m" +
                "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                "&hourly=temperature_2m&forecast_days=1" +
                "&timezone=auto",
            lat,
            lon,
        )

        /** Parses an Open-Meteo forecast response. Returns null when the JSON is not usable. */
        fun parseOpenMeteo(body: String, nowMs: Long): Weather? {
            return try {
                val root = json.parseToJsonElement(body).jsonObject
                val current = root["current"]?.jsonObject ?: return null
                val temperature = current["temperature_2m"]?.jsonPrimitive?.doubleOrNull ?: return null
                val code = current["weather_code"]?.jsonPrimitive?.intOrNull ?: 0
                val wind = current["wind_speed_10m"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val humidity = current["relative_humidity_2m"]?.jsonPrimitive?.intOrNull ?: 0
                val daily = root["daily"]?.jsonObject
                val maxTemp = daily?.get("temperature_2m_max")?.jsonArray?.firstOrNull()
                    ?.jsonPrimitive?.doubleOrNull
                val minTemp = daily?.get("temperature_2m_min")?.jsonArray?.firstOrNull()
                    ?.jsonPrimitive?.doubleOrNull
                val precip = daily?.get("precipitation_probability_max")?.jsonArray?.firstOrNull()
                    ?.jsonPrimitive?.intOrNull
                val hourly = try {
                    root["hourly"]?.jsonObject?.get("temperature_2m")?.jsonArray
                        ?.mapNotNull { it.jsonPrimitive.doubleOrNull }
                } catch (_: Exception) {
                    null
                } ?: emptyList()
                Weather(
                    temperatureC = temperature,
                    condition = conditionText(code),
                    weatherCode = code,
                    windKmh = wind,
                    humidityPercent = humidity,
                    maxTempC = maxTemp,
                    minTempC = minTemp,
                    precipitationChancePercent = precip,
                    fetchedAtMs = nowMs,
                    hourlyTempsC = hourly,
                )
            } catch (_: Exception) {
                null
            }
        }

        /** WMO weather code to a short plain-English condition. */
        fun conditionText(code: Int): String = when (code) {
            0 -> "Clear sky"
            1 -> "Mainly clear"
            2 -> "Partly cloudy"
            3 -> "Overcast"
            45, 48 -> "Fog"
            51, 53, 55 -> "Drizzle"
            56, 57 -> "Freezing drizzle"
            61, 63, 65 -> "Rain"
            66, 67 -> "Freezing rain"
            71, 73, 75 -> "Snow"
            77 -> "Snow grains"
            80, 81, 82 -> "Rain showers"
            85, 86 -> "Snow showers"
            95 -> "Thunderstorm"
            96, 99 -> "Thunderstorm with hail"
            else -> "Unknown conditions"
        }

        fun tempText(tempC: Double): String = String.format(Locale.US, "%.0f", tempC)

        /** Sentence spoken when navigation starts. Destination part is added when known. */
        fun navStartSpeech(current: Weather, destination: Weather?): String {
            val base = "Current temperature ${tempText(current.temperatureC)} degrees, " +
                current.condition.lowercase(Locale.US) + "."
            return if (destination == null) {
                base
            } else {
                base + " At destination: ${tempText(destination.temperatureC)} degrees, " +
                    destination.condition.lowercase(Locale.US) + "."
            }
        }
    }
}

private fun httpFetch(lat: Double, lon: Double): Weather? {
    var connection: HttpURLConnection? = null
    return try {
        val url = URL(WeatherService.buildUrl(lat, lon))
        connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
        }
        val code = connection.responseCode
        if (code !in 200..299) {
            Logger.error("Weather request failed: HTTP $code.")
            return null
        }
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        val weather = WeatherService.parseOpenMeteo(body, System.currentTimeMillis())
        if (weather == null) {
            Logger.error("Weather response could not be parsed.")
        } else {
            Logger.info(
                "Weather: ${WeatherService.tempText(weather.temperatureC)} C, " +
                    "${weather.condition}, wind ${WeatherService.tempText(weather.windKmh)} km/h.",
            )
        }
        weather
    } catch (e: Exception) {
        Logger.error("Weather request failed: ${e.message}.")
        null
    } finally {
        connection?.disconnect()
    }
}
