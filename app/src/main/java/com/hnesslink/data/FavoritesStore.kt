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
import kotlinx.serialization.json.put
import java.io.File

data class FavoritePlace(
    val id: String,
    val name: String,
    val address: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
)

data class FavoriteContact(
    val id: String,
    val name: String,
    val phone: String,
)

data class RecentDestination(
    val name: String,
    val address: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
)

data class FavoritesState(
    val places: List<FavoritePlace> = DEFAULT_PLACES,
    val contacts: List<FavoriteContact> = emptyList(),
    val quickReplies: List<String> = DEFAULT_QUICK_REPLIES,
    val recent: List<RecentDestination> = emptyList(),
) {
    companion object {
        const val MAX_PLACES = 5
        const val MAX_CONTACTS = 5
        const val MAX_RECENT = 3
        val DEFAULT_PLACES = listOf(
            FavoritePlace(id = "home", name = "Home"),
            FavoritePlace(id = "work", name = "Work"),
        )
        val DEFAULT_QUICK_REPLIES = listOf(
            "On my way",
            "Running late",
            "Can't talk, riding",
            "Be there soon",
            "Call you later",
        )
    }
}

/**
 * Favorites (places, contacts, quick replies, recent destinations) stored in
 * favorites.json in filesDir. Max 5 places and 5 contacts.
 */
class FavoritesStore(private val file: File) {

    private val _state = MutableStateFlow(load())
    val state: StateFlow<FavoritesState> = _state.asStateFlow()

    @Synchronized
    fun updatePlaces(places: List<FavoritePlace>) {
        _state.value = _state.value.copy(places = places.take(FavoritesState.MAX_PLACES))
        save()
    }

    @Synchronized
    fun updateContacts(contacts: List<FavoriteContact>) {
        _state.value = _state.value.copy(contacts = contacts.take(FavoritesState.MAX_CONTACTS))
        save()
    }

    @Synchronized
    fun updateQuickReplies(replies: List<String>) {
        val clean = replies.map { it.trim() }.take(5).let { list ->
            if (list.size < 5) list + List(5 - list.size) { "" } else list
        }
        _state.value = _state.value.copy(quickReplies = clean)
        save()
    }

    @Synchronized
    fun addRecent(destination: RecentDestination) {
        if (destination.name.isBlank() && destination.address.isBlank()) return
        val current = _state.value.recent.filterNot {
            it.name.equals(destination.name, ignoreCase = true) &&
                it.address == destination.address
        }
        _state.value = _state.value.copy(
            recent = (listOf(destination) + current).take(FavoritesState.MAX_RECENT),
        )
        save()
    }

    @Synchronized
    fun reset() {
        _state.value = FavoritesState()
        save()
    }

    private fun load(): FavoritesState {
        if (!file.exists()) return FavoritesState()
        return try {
            val root = Json.parseToJsonElement(file.readText()).jsonObject
            val places = root["places"]?.jsonArray?.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id") ?: return@mapNotNull null
                val name = obj.str("name") ?: return@mapNotNull null
                FavoritePlace(
                    id = id,
                    name = name,
                    address = obj.str("address").orEmpty(),
                    lat = obj["lat"]?.jsonPrimitive?.doubleOrNull,
                    lon = obj["lon"]?.jsonPrimitive?.doubleOrNull,
                )
            } ?: FavoritesState.DEFAULT_PLACES
            val contacts = root["contacts"]?.jsonArray?.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id") ?: return@mapNotNull null
                val name = obj.str("name") ?: return@mapNotNull null
                FavoriteContact(id = id, name = name, phone = obj.str("phone").orEmpty())
            } ?: emptyList()
            val replies = root["quickReplies"]?.jsonArray?.mapNotNull {
                it.jsonPrimitive.contentOrNullSafe()
            }?.take(5) ?: FavoritesState.DEFAULT_QUICK_REPLIES
            val recent = root["recent"]?.jsonArray?.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                RecentDestination(
                    name = obj.str("name").orEmpty(),
                    address = obj.str("address").orEmpty(),
                    lat = obj["lat"]?.jsonPrimitive?.doubleOrNull,
                    lon = obj["lon"]?.jsonPrimitive?.doubleOrNull,
                )
            } ?: emptyList()
            FavoritesState(
                places = places.take(FavoritesState.MAX_PLACES),
                contacts = contacts.take(FavoritesState.MAX_CONTACTS),
                quickReplies = if (replies.size == 5) replies else FavoritesState.DEFAULT_QUICK_REPLIES,
                recent = recent.take(FavoritesState.MAX_RECENT),
            )
        } catch (_: Exception) {
            FavoritesState()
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

    private fun JsonObject.str(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNullSafe()

    private fun JsonPrimitive.contentOrNullSafe(): String? =
        try {
            if (this is JsonPrimitive) content else null
        } catch (_: Exception) {
            null
        }

    companion object {
        const val FILE_NAME = "favorites.json"

        fun encode(state: FavoritesState): String {
            val root = buildJsonObject {
                put("places", buildJsonArray {
                    for (p in state.places) {
                        add(buildJsonObject {
                            put("id", JsonPrimitive(p.id))
                            put("name", JsonPrimitive(p.name))
                            put("address", JsonPrimitive(p.address))
                            p.lat?.let { put("lat", JsonPrimitive(it)) }
                            p.lon?.let { put("lon", JsonPrimitive(it)) }
                        })
                    }
                })
                put("contacts", buildJsonArray {
                    for (c in state.contacts) {
                        add(buildJsonObject {
                            put("id", JsonPrimitive(c.id))
                            put("name", JsonPrimitive(c.name))
                            put("phone", JsonPrimitive(c.phone))
                        })
                    }
                })
                put("quickReplies", buildJsonArray {
                    for (r in state.quickReplies) add(JsonPrimitive(r))
                })
                put("recent", buildJsonArray {
                    for (d in state.recent) {
                        add(buildJsonObject {
                            put("name", JsonPrimitive(d.name))
                            put("address", JsonPrimitive(d.address))
                            d.lat?.let { put("lat", JsonPrimitive(it)) }
                            d.lon?.let { put("lon", JsonPrimitive(it)) }
                        })
                    }
                })
            }
            return root.toString()
        }
    }
}
