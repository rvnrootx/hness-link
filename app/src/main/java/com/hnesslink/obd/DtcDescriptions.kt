package com.hnesslink.obd

import java.util.Locale

/** Common Honda P0xxx trouble codes and a plain-English fallback. */
object DtcDescriptions {

    private val known = mapOf(
        "P0011" to "Camshaft timing over-advanced (bank 1)",
        "P0016" to "Crankshaft/camshaft position correlation (bank 1)",
        "P0030" to "Oxygen sensor heater control circuit (bank 1 sensor 1)",
        "P0031" to "Oxygen sensor heater control circuit low (bank 1 sensor 1)",
        "P0032" to "Oxygen sensor heater control circuit high (bank 1 sensor 1)",
        "P0033" to "Oxygen sensor heater control circuit (bank 1 sensor 1)",
        "P0101" to "Mass air flow sensor circuit range/performance",
        "P0102" to "Mass air flow sensor circuit low input",
        "P0107" to "Manifold absolute pressure sensor circuit low input",
        "P0128" to "Coolant thermostat below regulating temperature",
        "P0171" to "Fuel system too lean (bank 1)",
        "P0172" to "Fuel system too rich (bank 1)",
        "P0300" to "Random or multiple cylinder misfire detected",
        "P0301" to "Cylinder 1 misfire detected",
        "P0302" to "Cylinder 2 misfire detected",
        "P0303" to "Cylinder 3 misfire detected",
        "P0304" to "Cylinder 4 misfire detected",
        "P0335" to "Crankshaft position sensor A circuit malfunction",
        "P0336" to "Crankshaft position sensor A circuit range/performance",
        "P0340" to "Camshaft position sensor circuit malfunction",
        "P0420" to "Catalyst system efficiency below threshold (bank 1)",
        "P0442" to "EVAP system small leak detected",
        "P0455" to "EVAP system large leak detected",
        "P0456" to "EVAP system very small leak detected",
        "P0500" to "Vehicle speed sensor malfunction",
        "P0505" to "Idle air control system malfunction",
        "P0562" to "System voltage low",
        "P0563" to "System voltage high",
    )

    fun describe(code: String): String {
        val key = code.trim().uppercase(Locale.US)
        known[key]?.let { return it }
        return when {
            key.startsWith("P") -> "Powertrain code $key (check the Honda service manual)"
            key.startsWith("C") -> "Chassis code $key (check the Honda service manual)"
            key.startsWith("B") -> "Body code $key (check the Honda service manual)"
            key.startsWith("U") -> "Network code $key (check the Honda service manual)"
            else -> "Unknown code $key"
        }
    }
}
