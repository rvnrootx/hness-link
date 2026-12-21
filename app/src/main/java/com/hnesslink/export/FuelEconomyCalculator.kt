package com.hnesslink.export

import com.hnesslink.ride.Trip
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/** Fuel economy for one ride or for all rides together. */
data class FuelEconomy(
    val distanceKm: Double,
    val fuelLitres: Double,
    val kmPerLitre: Double,
    val litresPer100Km: Double,
    val mpgImperial: Double,
)

/** Feature 3: per-ride and lifetime fuel economy from the trip log. */
object FuelEconomyCalculator {

    private const val KM_PER_MILE = 1.609344
    private const val LITRES_PER_IMPERIAL_GALLON = 4.54609

    fun compute(distanceKm: Double, fuelLitres: Double): FuelEconomy? {
        if (!distanceKm.isFinite() || !fuelLitres.isFinite()) return null
        if (distanceKm <= 0.0 || fuelLitres <= 0.0) return null
        val kmPerLitre = distanceKm / fuelLitres
        return FuelEconomy(
            distanceKm = distanceKm,
            fuelLitres = fuelLitres,
            kmPerLitre = kmPerLitre,
            litresPer100Km = 100.0 / kmPerLitre,
            mpgImperial = kmPerLitre * LITRES_PER_IMPERIAL_GALLON / KM_PER_MILE,
        )
    }

    fun perRide(trip: Trip): FuelEconomy? =
        compute(trip.distanceMeters / 1000.0, trip.fuelLitres.toDouble())

    fun lifetime(trips: List<Trip>): FuelEconomy? = compute(
        distanceKm = trips.sumOf { it.distanceMeters.toDouble() } / 1000.0,
        fuelLitres = trips.sumOf { it.fuelLitres.toDouble() },
    )

    fun formatKmPerLitre(economy: FuelEconomy?): String =
        if (economy == null) "not available" else String.format(java.util.Locale.US, "%.1f km/L", economy.kmPerLitre)

    fun formatLitresPer100Km(economy: FuelEconomy?): String =
        if (economy == null) "not available" else String.format(java.util.Locale.US, "%.2f L/100 km", economy.litresPer100Km)
}

/**
 * Persists a small list of lifetime economy snapshots to a JSON file in
 * filesDir. No Room is used; the trip rows stay in the existing SQLite helper.
 */
class FuelEconomyStore(private val file: File) {

    fun load(): List<FuelEconomy> {
        if (!file.exists()) return emptyList()
        return try {
            val root = Json.parseToJsonElement(file.readText()).jsonArray
            root.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val distance = obj["distanceKm"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val fuel = obj["fuelLitres"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                FuelEconomyCalculator.compute(distance, fuel)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Adds one snapshot, keeps the newest [MAX_ENTRIES] and saves the file. */
    fun add(economy: FuelEconomy): Boolean {
        val entries = (load() + economy).takeLast(MAX_ENTRIES)
        return try {
            file.parentFile?.mkdirs()
            file.writeText(encode(entries))
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val MAX_ENTRIES = 200
        const val FILE_NAME = "fuel_economy.json"

        fun encode(entries: List<FuelEconomy>): String {
            val array: JsonArray = buildJsonArray {
                for (e in entries) {
                    add(
                        buildJsonObject {
                            put("distanceKm", JsonPrimitive(e.distanceKm))
                            put("fuelLitres", JsonPrimitive(e.fuelLitres))
                        },
                    )
                }
            }
            return array.toString()
        }
    }
}
