package com.hnesslink

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which map app HnessLink reads navigation guidance from. */
enum class MapApp(val id: String, val label: String) {
    ANY("any", "Any app"),
    GOOGLE_MAPS("google", "Google Maps"),
    ORGANIC_MAPS("organic", "Organic Maps"),
    ;

    companion object {
        fun fromId(id: String?): MapApp = entries.firstOrNull { it.id == id } ?: ANY
    }
}

/** UI text scale. */
enum class FontSizeSetting(val id: String, val label: String, val scale: Float) {
    SMALL("small", "Small", 0.9f),
    NORMAL("normal", "Normal", 1.0f),
    LARGE("large", "Large", 1.15f),
    ;

    companion object {
        fun fromId(id: String?): FontSizeSetting = entries.firstOrNull { it.id == id } ?: NORMAL
    }
}

data class AppSettingsState(
    val mapApp: MapApp = MapApp.ANY,
    val musicAppPackage: String = "",
    val fontSize: FontSizeSetting = FontSizeSetting.NORMAL,
    val networkEnabled: Boolean = true,
    val keepScreenOn: Boolean = false,
)

/** Small app-wide settings store backed by SharedPreferences. */
class AppSettings(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        AppSettingsState(
            mapApp = MapApp.fromId(prefs.getString(KEY_MAP_APP, null)),
            musicAppPackage = prefs.getString(KEY_MUSIC_APP, "").orEmpty(),
            fontSize = FontSizeSetting.fromId(prefs.getString(KEY_FONT_SIZE, null)),
            networkEnabled = prefs.getBoolean(KEY_NETWORK_ENABLED, true),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false),
        ),
    )
    val state: StateFlow<AppSettingsState> = _state.asStateFlow()

    fun setMapApp(app: MapApp) {
        prefs.edit().putString(KEY_MAP_APP, app.id).apply()
        _state.value = _state.value.copy(mapApp = app)
    }

    fun setMusicAppPackage(packageName: String) {
        prefs.edit().putString(KEY_MUSIC_APP, packageName).apply()
        _state.value = _state.value.copy(musicAppPackage = packageName)
    }

    fun setFontSize(size: FontSizeSetting) {
        prefs.edit().putString(KEY_FONT_SIZE, size.id).apply()
        _state.value = _state.value.copy(fontSize = size)
    }

    fun setNetworkEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NETWORK_ENABLED, enabled).apply()
        _state.value = _state.value.copy(networkEnabled = enabled)
    }

    fun setKeepScreenOn(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, enabled).apply()
        _state.value = _state.value.copy(keepScreenOn = enabled)
    }

    companion object {
        private const val PREFS_NAME = "hnesslink_settings"
        private const val KEY_MAP_APP = "map_app"
        private const val KEY_MUSIC_APP = "music_app"
        private const val KEY_FONT_SIZE = "font_size"
        private const val KEY_NETWORK_ENABLED = "network_enabled"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    }
}
