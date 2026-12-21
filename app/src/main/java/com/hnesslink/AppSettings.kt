package com.hnesslink

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which map app HnessLink reads navigation guidance from. */
enum class MapApp(val id: String, val label: String) {
    GOOGLE_MAPS("google", "Google Maps"),
    ORGANIC_MAPS("organic", "Organic Maps"),
    ANY("any", "Any"),
    ;

    companion object {
        fun fromId(id: String?): MapApp = entries.firstOrNull { it.id == id } ?: GOOGLE_MAPS
    }
}

data class AppSettingsState(
    val speakMessages: Boolean = false,
    val speakCalls: Boolean = true,
    val mapApp: MapApp = MapApp.GOOGLE_MAPS,
)

/** Small app-wide settings store backed by SharedPreferences. */
class AppSettings(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        AppSettingsState(
            speakMessages = prefs.getBoolean(KEY_SPEAK_MESSAGES, false),
            speakCalls = prefs.getBoolean(KEY_SPEAK_CALLS, true),
            mapApp = MapApp.fromId(prefs.getString(KEY_MAP_APP, null)),
        ),
    )
    val state: StateFlow<AppSettingsState> = _state.asStateFlow()

    fun setSpeakMessages(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SPEAK_MESSAGES, enabled).apply()
        _state.value = _state.value.copy(speakMessages = enabled)
    }

    fun setSpeakCalls(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SPEAK_CALLS, enabled).apply()
        _state.value = _state.value.copy(speakCalls = enabled)
    }

    fun setMapApp(app: MapApp) {
        prefs.edit().putString(KEY_MAP_APP, app.id).apply()
        _state.value = _state.value.copy(mapApp = app)
    }

    companion object {
        private const val PREFS_NAME = "hnesslink_settings"
        private const val KEY_SPEAK_MESSAGES = "speak_messages"
        private const val KEY_SPEAK_CALLS = "speak_calls"
        private const val KEY_MAP_APP = "map_app"
    }
}
