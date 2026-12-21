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

/** Crash detection trigger thresholds. */
enum class CrashSensitivity(
    val id: String,
    val label: String,
    val gThreshold: Double,
    val angleThresholdDeg: Double,
) {
    AGGRESSIVE("aggressive", "Aggressive", 3.0, 55.0),
    NORMAL("normal", "Normal", 4.0, 65.0),
    LENIENT("lenient", "Lenient", 5.0, 75.0),
    ;

    companion object {
        fun fromId(id: String?): CrashSensitivity = entries.firstOrNull { it.id == id } ?: NORMAL
    }
}

data class AppSettingsState(
    val speakMessages: Boolean = false,
    val speakCalls: Boolean = true,
    val mapApp: MapApp = MapApp.GOOGLE_MAPS,
    val emergencyContact: String = "",
    val crashDetectionEnabled: Boolean = true,
    val voiceSpeed: Float = 1.0f,
    val turnThresholdM: Int = 200,
    val musicAppPackage: String = "",
    val muteVolume: Boolean = false,
    val crashSensitivity: CrashSensitivity = CrashSensitivity.NORMAL,
    val obdDeviceAddress: String = "",
    val obdPollMs: Int = 500,
    val obdAutoScan: Boolean = true,
    val fontSize: FontSizeSetting = FontSizeSetting.NORMAL,
    val cardOrder: List<String> = AppSettings.CARD_IDS,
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
            emergencyContact = prefs.getString(KEY_EMERGENCY_CONTACT, "").orEmpty(),
            crashDetectionEnabled = prefs.getBoolean(KEY_CRASH_DETECTION_ENABLED, true),
            voiceSpeed = prefs.getFloat(KEY_VOICE_SPEED, 1.0f).coerceIn(0.5f, 2.0f),
            turnThresholdM = prefs.getInt(KEY_TURN_THRESHOLD, 200).coerceIn(50, 2000),
            musicAppPackage = prefs.getString(KEY_MUSIC_APP, "").orEmpty(),
            muteVolume = prefs.getBoolean(KEY_MUTE_VOLUME, false),
            crashSensitivity = CrashSensitivity.fromId(prefs.getString(KEY_CRASH_SENSITIVITY, null)),
            obdDeviceAddress = prefs.getString(KEY_OBD_DEVICE, "").orEmpty(),
            obdPollMs = prefs.getInt(KEY_OBD_POLL_MS, 500).coerceIn(250, 5000),
            obdAutoScan = prefs.getBoolean(KEY_OBD_AUTO_SCAN, true),
            fontSize = FontSizeSetting.fromId(prefs.getString(KEY_FONT_SIZE, null)),
            cardOrder = sanitizeOrder(prefs.getString(KEY_CARD_ORDER, null)),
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

    fun setEmergencyContact(number: String) {
        prefs.edit().putString(KEY_EMERGENCY_CONTACT, number).apply()
        _state.value = _state.value.copy(emergencyContact = number)
    }

    fun setCrashDetectionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CRASH_DETECTION_ENABLED, enabled).apply()
        _state.value = _state.value.copy(crashDetectionEnabled = enabled)
    }

    fun setVoiceSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        prefs.edit().putFloat(KEY_VOICE_SPEED, clamped).apply()
        _state.value = _state.value.copy(voiceSpeed = clamped)
    }

    fun setTurnThresholdM(meters: Int) {
        val clamped = meters.coerceIn(50, 2000)
        prefs.edit().putInt(KEY_TURN_THRESHOLD, clamped).apply()
        _state.value = _state.value.copy(turnThresholdM = clamped)
    }

    fun setMusicAppPackage(packageName: String) {
        prefs.edit().putString(KEY_MUSIC_APP, packageName).apply()
        _state.value = _state.value.copy(musicAppPackage = packageName)
    }

    fun setMuteVolume(muted: Boolean) {
        prefs.edit().putBoolean(KEY_MUTE_VOLUME, muted).apply()
        _state.value = _state.value.copy(muteVolume = muted)
    }

    fun setCrashSensitivity(sensitivity: CrashSensitivity) {
        prefs.edit().putString(KEY_CRASH_SENSITIVITY, sensitivity.id).apply()
        _state.value = _state.value.copy(crashSensitivity = sensitivity)
    }

    fun setObdDeviceAddress(address: String) {
        prefs.edit().putString(KEY_OBD_DEVICE, address).apply()
        _state.value = _state.value.copy(obdDeviceAddress = address)
    }

    fun setObdPollMs(ms: Int) {
        val clamped = ms.coerceIn(250, 5000)
        prefs.edit().putInt(KEY_OBD_POLL_MS, clamped).apply()
        _state.value = _state.value.copy(obdPollMs = clamped)
    }

    fun setObdAutoScan(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OBD_AUTO_SCAN, enabled).apply()
        _state.value = _state.value.copy(obdAutoScan = enabled)
    }

    fun setFontSize(size: FontSizeSetting) {
        prefs.edit().putString(KEY_FONT_SIZE, size.id).apply()
        _state.value = _state.value.copy(fontSize = size)
    }

    fun setCardOrder(order: List<String>) {
        val clean = sanitizeOrder(order.joinToString(","))
        prefs.edit().putString(KEY_CARD_ORDER, clean.joinToString(",")).apply()
        _state.value = _state.value.copy(cardOrder = clean)
    }

    /** Moves one card up or down in the dashboard order. */
    fun moveCard(id: String, delta: Int) {
        val order = _state.value.cardOrder.toMutableList()
        val from = order.indexOf(id)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, order.size - 1)
        if (to == from) return
        order.removeAt(from)
        order.add(to, id)
        setCardOrder(order)
    }

    fun resetPairing() {
        prefs.edit().putString(KEY_OBD_DEVICE, "").apply()
        _state.value = _state.value.copy(obdDeviceAddress = "")
    }

    companion object {
        const val CARD_NAV = "nav"
        const val CARD_MUSIC = "music"
        const val CARD_WEATHER = "weather"
        const val CARD_COMM = "comm"
        const val CARD_RIDE = "ride"
        const val CARD_OBD = "obd"
        const val CARD_SAFETY = "safety"
        const val CARD_SERVICE = "service"
        val CARD_IDS = listOf(
            CARD_NAV,
            CARD_MUSIC,
            CARD_WEATHER,
            CARD_COMM,
            CARD_RIDE,
            CARD_OBD,
            CARD_SAFETY,
            CARD_SERVICE,
        )

        fun sanitizeOrder(raw: String?): List<String> {
            val saved = raw.orEmpty().split(",").map { it.trim() }.filter { it in CARD_IDS }.distinct()
            return saved + CARD_IDS.filter { it !in saved }
        }

        private const val PREFS_NAME = "hnesslink_settings"
        private const val KEY_SPEAK_MESSAGES = "speak_messages"
        private const val KEY_SPEAK_CALLS = "speak_calls"
        private const val KEY_MAP_APP = "map_app"
        private const val KEY_EMERGENCY_CONTACT = "emergency_contact"
        private const val KEY_CRASH_DETECTION_ENABLED = "crash_detection_enabled"
        private const val KEY_VOICE_SPEED = "voice_speed"
        private const val KEY_TURN_THRESHOLD = "turn_threshold_m"
        private const val KEY_MUSIC_APP = "music_app"
        private const val KEY_MUTE_VOLUME = "mute_volume"
        private const val KEY_CRASH_SENSITIVITY = "crash_sensitivity"
        private const val KEY_OBD_DEVICE = "obd_device"
        private const val KEY_OBD_POLL_MS = "obd_poll_ms"
        private const val KEY_OBD_AUTO_SCAN = "obd_auto_scan"
        private const val KEY_FONT_SIZE = "font_size"
        private const val KEY_CARD_ORDER = "card_order"
    }
}
