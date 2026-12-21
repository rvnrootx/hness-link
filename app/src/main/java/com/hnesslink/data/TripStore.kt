package com.hnesslink.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/** One saved ride summary, stored in trips.json in filesDir. */
data class TripSummary(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long,
    val distanceMeters: Float,
    val durationMs: Long,
    val avgSpeedKmh: Float,
    val maxSpeedKmh: Float,
    val fuelUsedLitres: Float,
    val economyKmPerLitre: Double?,
    val gpxFilePath: String?,
)

/**
 * Persists ride summaries to trips.json. Loaded on app start, appended on ride
 * end. The existing SQLite trip log and fuel_economy.json stay unchanged.
 */
class TripStore(private val file: File) {

    private val _state = MutableStateFlow(load())
    val state: StateFlow<List<TripSummary>> = _state.asStateFlow()

    @Synchronized
    fun add(summary: TripSummary) {
        val current = _state.value.filterNot { it.id == summary.id }
        _state.value = (current + summary).sortedByDescending { it.startedAt }
        save()
    }

    @Synchronized
    fun remove(id: Long) {
        _state.value = _state.value.filterNot { it.id == id }
        save()
    }

    @Synchronized
    fun clear() {
        _state.value = emptyList()
        save()
    }

    fun contains(id: Long): Boolean = _state.value.any { it.id == id }

    private fun load(): List<TripSummary> {
        if (!file.exists()) return emptyList()
        return try {
            val root = Json.parseToJsonElement(file.readText()).jsonArray
            root.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                TripSummary(
                    id = id,
                    startedAt = obj["startTime"]?.jsonPrimitive?.longOrNull ?: 0L,
                    endedAt = obj["endTime"]?.jsonPrimitive?.longOrNull ?: 0L,
                    distanceMeters = obj["distance"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 0f,
                    durationMs = obj["duration"]?.jsonPrimitive?.longOrNull ?: 0L,
                    avgSpeedKmh = obj["avgSpeed"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 0f,
                    maxSpeedKmh = obj["maxSpeed"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 0f,
                    fuelUsedLitres = obj["fuelUsed"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 0f,
                    economyKmPerLitre = obj["economy"]?.jsonPrimitive?.doubleOrNull,
                    gpxFilePath = obj["gpxFilePath"]?.jsonPrimitive?.contentOrNull(),
                )
            }.sortedByDescending { it.startedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    private fun save() {
        try {
            file.parentFile?.mkdirs()
            file.writeText(encode(_state.value))
        } catch (_: Exception) {
            // Keep in-memory state when the file cannot be written.
        }
    }

    private fun JsonPrimitive.contentOrNull(): String? =
        try {
            content.takeIf { this !is kotlinx.serialization.json.JsonNull }
        } catch (_: Exception) {
            null
        }

    companion object {
        const val FILE_NAME = "trips.json"

        fun encode(trips: List<TripSummary>): String {
            val array = buildJsonArray {
                for (t in trips) {
                    add(buildJsonObject {
                        put("id", JsonPrimitive(t.id))
                        put("startTime", JsonPrimitive(t.startedAt))
                        put("endTime", JsonPrimitive(t.endedAt))
                        put("distance", JsonPrimitive(t.distanceMeters))
                        put("duration", JsonPrimitive(t.durationMs))
                        put("avgSpeed", JsonPrimitive(t.avgSpeedKmh))
                        put("maxSpeed", JsonPrimitive(t.maxSpeedKmh))
                        put("fuelUsed", JsonPrimitive(t.fuelUsedLitres))
                        t.economyKmPerLitre?.let { put("economy", JsonPrimitive(it)) }
                        t.gpxFilePath?.let { put("gpxFilePath", JsonPrimitive(it)) }
                    })
                }
            }
            return array.toString()
        }
    }
}
