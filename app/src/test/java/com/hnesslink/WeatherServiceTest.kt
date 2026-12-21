package com.hnesslink

import com.hnesslink.model.Weather
import com.hnesslink.weather.WeatherService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherServiceTest {

    private val canned = """
        {
          "latitude": 12.97,
          "longitude": 77.59,
          "current": {
            "temperature_2m": 27.4,
            "weather_code": 2,
            "wind_speed_10m": 11.2,
            "relative_humidity_2m": 64
          },
          "daily": {
            "temperature_2m_max": [31.0],
            "temperature_2m_min": [20.5],
            "precipitation_probability_max": [35]
          }
        }
    """.trimIndent()

    @Test
    fun parsesOpenMeteoCurrentAndDaily() {
        val weather = WeatherService.parseOpenMeteo(canned, 1_000L)
        assertNotNull(weather)
        assertEquals(27.4, weather!!.temperatureC, 1e-6)
        assertEquals(2, weather.weatherCode)
        assertEquals("Partly cloudy", weather.condition)
        assertEquals(11.2, weather.windKmh, 1e-6)
        assertEquals(64, weather.humidityPercent)
        assertEquals(31.0, weather.maxTempC!!, 1e-6)
        assertEquals(20.5, weather.minTempC!!, 1e-6)
        assertEquals(35, weather.precipitationChancePercent)
        assertEquals(1_000L, weather.fetchedAtMs)
    }

    @Test
    fun unknownOrBadJsonReturnsNull() {
        assertNull(WeatherService.parseOpenMeteo("not json", 0L))
        assertNull(WeatherService.parseOpenMeteo("{}", 0L))
    }

    @Test
    fun wmoCodeGroupsMapToPlainEnglish() {
        assertEquals("Clear sky", WeatherService.conditionText(0))
        assertTrue(WeatherService.conditionText(2).contains("cloud", ignoreCase = true))
        assertEquals("Fog", WeatherService.conditionText(45))
        assertEquals("Rain", WeatherService.conditionText(61))
        assertEquals("Snow", WeatherService.conditionText(71))
        assertEquals("Rain showers", WeatherService.conditionText(81))
        assertEquals("Thunderstorm", WeatherService.conditionText(95))
    }

    @Test
    fun navStartSpeechIncludesCurrentAndDestination() {
        val current = Weather(27.4, "Partly cloudy", 2, 11.2, 64)
        val destination = Weather(22.0, "Rain", 61, 15.0, 80)
        assertEquals(
            "Current temperature 27 degrees, partly cloudy. At destination: 22 degrees, rain.",
            WeatherService.navStartSpeech(current, destination),
        )
        assertEquals(
            "Current temperature 27 degrees, partly cloudy.",
            WeatherService.navStartSpeech(current, null),
        )
    }

    @Test
    fun resultIsCachedForThirtyMinutes() {
        var now = 1_000_000L
        var fetches = 0
        val service = WeatherService(
            clock = { now },
            fetcher = { _, _ ->
                fetches++
                Weather(25.0, "Clear sky", 0, 5.0, 40, fetchedAtMs = now)
            },
        )
        assertNotNull(service.getCurrent(12.9716, 77.5946))
        assertNotNull(service.getCurrent(12.9717, 77.5947)) // same rounded key
        assertEquals(1, fetches)

        now += 31 * 60 * 1000L
        assertNotNull(service.getCurrent(12.9716, 77.5946))
        assertEquals(2, fetches)
    }

    @Test
    fun destinationUsesSameServiceAndUpdatesState() {
        var fetches = 0
        val service = WeatherService(
            clock = { 5_000L },
            fetcher = { lat, _ ->
                fetches++
                if (lat < 15.0) Weather(28.0, "Clear sky", 0, 4.0, 50, fetchedAtMs = 5_000L)
                else Weather(18.0, "Rain", 61, 9.0, 88, fetchedAtMs = 5_000L)
            },
        )
        val destination = service.getDestination(16.5, 77.6)
        assertNotNull(destination)
        assertEquals(1, fetches)
        assertEquals("Rain", service.state.value.destination?.condition)
    }

    @Test
    fun urlHasCoordinatesAndRequestedFields() {
        val url = WeatherService.buildUrl(12.9716, 77.5946)
        assertTrue(url.startsWith("https://api.open-meteo.com/v1/forecast?"))
        assertTrue(url.contains("latitude=12.9716"))
        assertTrue(url.contains("longitude=77.5946"))
        assertTrue(url.contains("current=temperature_2m,weather_code,wind_speed_10m,relative_humidity_2m"))
        assertTrue(url.contains("daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max"))
    }
}
