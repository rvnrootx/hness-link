package com.hnesslink.model

/** Current weather at a location, plus today's range, from Open-Meteo. */
data class Weather(
    val temperatureC: Double,
    val condition: String,
    val weatherCode: Int,
    val windKmh: Double,
    val humidityPercent: Int,
    val maxTempC: Double? = null,
    val minTempC: Double? = null,
    val precipitationChancePercent: Int? = null,
    val fetchedAtMs: Long = 0L,
    /** Hourly temperatures in Celsius for the next hours (Open-Meteo hourly). */
    val hourlyTempsC: List<Double> = emptyList(),
)
