package com.hnesslink.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.provider.CallLog
import android.provider.Settings
import android.provider.Telephony
import android.speech.RecognizerIntent
import android.telephony.SmsManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hnesslink.AppSettingsState
import com.hnesslink.FontSizeSetting
import com.hnesslink.HnessLinkApp
import com.hnesslink.MapApp
import com.hnesslink.R
import com.hnesslink.assist.AssistState
import com.hnesslink.ble.BikeKeyCode
import com.hnesslink.ble.BikeKeyHandler
import com.hnesslink.ble.ConnectionPhase
import com.hnesslink.data.FavoriteContact
import com.hnesslink.data.FavoritePlace
import com.hnesslink.data.FavoritesState
import com.hnesslink.data.RecentDestination
import com.hnesslink.export.ExportFormat
import com.hnesslink.export.TripExporter
import com.hnesslink.media.MediaControlState
import com.hnesslink.model.Weather
import com.hnesslink.nav.NavigationInfo
import com.hnesslink.ride.ActiveTrip
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ride.Trip
import com.hnesslink.util.Logger
import com.hnesslink.weather.WeatherState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class AppScreen(val route: String) {
    CONNECTION("connection"),
    MENU("menu"),
    NAVIGATION("navigation"),
    CALL("call"),
    MESSAGE("message"),
    MUSIC("music"),
    VOLUME("volume"),
    RIDES("rides"),
    SETTINGS("settings"),
    ASSISTANT("assistant"),
}

data class Route(val screen: AppScreen, val tripId: Long = 0L)

data class ConnectionUiState(
    val phase: ConnectionPhase = ConnectionPhase.Idle,
    val statusText: String = "",
    val deviceName: String? = null,
    val detail: String = "",
    val isActive: Boolean = false,
    val isBusy: Boolean = false,
    val connected: Boolean = false,
    val hasBlePermission: Boolean = true,
    val hasLocationPermission: Boolean = false,
    val hasBackgroundLocationPermission: Boolean = false,
    val notificationAccess: Boolean = false,
    val protocolConfigured: Boolean = true,
    val savedBikeName: String? = null,
    val rssi: Int? = null,
    val lastDataAtMs: Long = 0L,
)

data class RecentCall(
    val name: String,
    val number: String,
    val timeMs: Long,
    val missed: Boolean = false,
)

data class RecentMessage(
    val sender: String,
    val address: String,
    val body: String,
    val timeMs: Long,
)

data class MainUiState(
    val connected: Boolean = false,
    val phase: ConnectionPhase = ConnectionPhase.Idle,
    val showDisconnectedBanner: Boolean = false,
    val protocolConfigured: Boolean = true,
    val navigationInfo: NavigationInfo? = null,
    val notificationAccess: Boolean = false,
    val music: MediaControlState = MediaControlState(),
    val weather: WeatherState = WeatherState(),
    val hasLocation: Boolean = false,
    val assist: AssistState = AssistState(),
    val recentCalls: List<RecentCall> = emptyList(),
    val unreadMessages: List<RecentMessage> = emptyList(),
    val hasCallLogPermission: Boolean = false,
    val hasReadSmsPermission: Boolean = false,
    val favorites: FavoritesState = FavoritesState(),
)

data class RidesUiState(
    val trips: List<Trip> = emptyList(),
    val active: ActiveTrip? = null,
)

data class MusicAppInfo(
    val label: String,
    val packageName: String,
)

data class SettingsUiState(
    val settings: AppSettingsState = AppSettingsState(),
    val phase: ConnectionPhase = ConnectionPhase.Idle,
    val connected: Boolean = false,
    val musicApps: List<MusicAppInfo> = emptyList(),
)

/** Bike Up/Down/Enter/Back events passed to the current screen for in-screen selection. */
enum class ScreenKeyEvent { UP, DOWN, ENTER, BACK }

/**
 * One ViewModel for the whole app. It also receives the bike keys through
 * [BikeKeyHandler] so Up/Down/Enter/Back work on every screen.
 */
class HnessViewModel(private val app: HnessLinkApp) : ViewModel(), BikeKeyHandler {

    private val ble = app.bikeBleManager

    // ---------------------------------------------------------------------
    // Navigation stack and menu selection
    // ---------------------------------------------------------------------

    private val _routes = MutableStateFlow(
        if (ble.state.value.phase == ConnectionPhase.Connected) {
            listOf(Route(AppScreen.MENU))
        } else {
            listOf(Route(AppScreen.CONNECTION))
        },
    )
    val routes: StateFlow<List<Route>> = _routes.asStateFlow()
    val currentRoute: StateFlow<Route> = _routes
        .map { it.last() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, _routes.value.last())

    private val _menuSelection = MutableStateFlow(0)
    val menuSelection: StateFlow<Int> = _menuSelection.asStateFlow()

    private val _screenKeyEvents = MutableSharedFlow<ScreenKeyEvent>(extraBufferCapacity = 8)
    val screenKeyEvents: SharedFlow<ScreenKeyEvent> = _screenKeyEvents.asSharedFlow()

    private fun emitScreenKey(event: ScreenKeyEvent) {
        _screenKeyEvents.tryEmit(event)
    }

    fun navigate(route: Route) {
        _routes.update { it + route }
    }

    fun back() {
        _routes.update { list -> if (list.size > 1) list.dropLast(1) else list }
    }

    fun resetTo(route: Route) {
        _routes.value = listOf(route)
    }

    fun selectMenuTile(index: Int) {
        _menuSelection.value = index.coerceIn(0, MENU_TILES.size - 1)
    }

    private fun openMenuSelection() {
        val screen = MENU_TILES.getOrElse(_menuSelection.value) { AppScreen.NAVIGATION }
        if (screen == AppScreen.ASSISTANT) openGoogleAssistant() else navigate(Route(screen))
    }

    private fun showScreen(route: Route) {
        if (_routes.value.last().screen != route.screen) navigate(route)
    }

    // ---------------------------------------------------------------------
    // Screen states
    // ---------------------------------------------------------------------

    private val _connection = MutableStateFlow(ConnectionUiState())
    val connectionState: StateFlow<ConnectionUiState> = _connection.asStateFlow()

    private val _main = MutableStateFlow(MainUiState())
    val mainState: StateFlow<MainUiState> = _main.asStateFlow()

    val ridesState: StateFlow<RidesUiState> = app.rideStats.state
        .map { rideState ->
            RidesUiState(trips = rideState.trips, active = rideState.active)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RidesUiState())

    private val _musicApps = MutableStateFlow<List<MusicAppInfo>>(emptyList())

    val settingsState: StateFlow<SettingsUiState> = combine(
        app.settings.state,
        ble.state,
        _musicApps,
    ) { settings, bike, musicApps ->
        SettingsUiState(
            settings = settings,
            phase = bike.phase,
            connected = bike.phase == ConnectionPhase.Connected,
            musicApps = musicApps,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState())

    private val _bossRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _bossRunning.asStateFlow()

    private val _callsFlow = MutableStateFlow<List<RecentCall>>(emptyList())
    private val _messagesFlow = MutableStateFlow<List<RecentMessage>>(emptyList())

    private val _mediaVolume = MutableStateFlow(mediaVolume())
    val mediaVolumeState: StateFlow<Pair<Int, Int>> = _mediaVolume.asStateFlow()

    // ---------------------------------------------------------------------
    // Init
    // ---------------------------------------------------------------------

    init {
        app.bikeKeyHandler = this

        viewModelScope.launch {
            com.hnesslink.ble.BikeConnectionService.running.collect { _bossRunning.value = it }
        }
        viewModelScope.launch {
            ble.state.collect { state -> onBikeState(state) }
        }
        viewModelScope.launch {
            app.mediaControl.state.collect { media -> _main.update { it.copy(music = media) } }
        }
        viewModelScope.launch {
            app.weatherService.state.collect { weather -> _main.update { it.copy(weather = weather) } }
        }
        viewModelScope.launch {
            app.assistant.state.collect { assist -> onAssistState(assist) }
        }
        viewModelScope.launch {
            app.settings.state.collect { settings ->
                applySettings(settings)
            }
        }
        viewModelScope.launch {
            app.favorites.state.collect { favorites -> _main.update { it.copy(favorites = favorites) } }
        }
        viewModelScope.launch {
            _callsFlow.collect { calls -> _main.update { it.copy(recentCalls = calls) } }
        }
        viewModelScope.launch {
            _messagesFlow.collect { messages -> _main.update { it.copy(unreadMessages = messages) } }
        }
        // Auto-navigate from connection to the riding menu on BLE connect.
        viewModelScope.launch {
            ble.state
                .map { it.phase == ConnectionPhase.Connected }
                .distinctUntilChanged()
                .collect { connected ->
                    if (connected && _routes.value.last().screen == AppScreen.CONNECTION) {
                        _routes.value = listOf(Route(AppScreen.MENU))
                    }
                }
        }
        refreshSystemState()
        refreshSettingsExtras()
        autoConnectIfSaved()
    }

    override fun onCleared() {
        if (app.bikeKeyHandler === this) app.bikeKeyHandler = null
        liveMapUsers = 0
        stopLiveLocationUpdates()
        super.onCleared()
    }

    private fun onAssistState(assist: AssistState) {
        val prev = _main.value.assist
        _main.update { it.copy(assist = assist) }
        val call = assist.activeCall
        if (call != null && prev.activeCall?.key != call.key) {
            showScreen(Route(AppScreen.CALL))
        } else if (prev.activeCall != null && call == null &&
            _routes.value.last().screen == AppScreen.CALL
        ) {
            back()
        }
        val message = assist.activeMessage
        if (message != null && prev.activeMessage?.key != message.key) {
            showScreen(Route(AppScreen.MESSAGE))
        } else if (prev.activeMessage != null && message == null &&
            _routes.value.last().screen == AppScreen.MESSAGE
        ) {
            back()
        }
    }

    private fun onBikeState(state: com.hnesslink.ble.BikeConnectionState) {
        val oldNav = _main.value.navigationInfo
        if (oldNav != null && state.navigationInfo == null) {
            _liveMap.update { it.copy(destination = null) }
        }
        _main.update {
            it.copy(
                connected = state.phase == ConnectionPhase.Connected,
                phase = state.phase,
                showDisconnectedBanner = state.showDisconnectedBanner,
                protocolConfigured = state.protocolConfigured,
                navigationInfo = state.navigationInfo,
            )
        }
        _connection.value = ConnectionUiState(
            phase = state.phase,
            statusText = connectionStatusText(state),
            deviceName = state.deviceName,
            detail = state.detail,
            isActive = state.isActive,
            isBusy = state.isBusy,
            connected = state.phase == ConnectionPhase.Connected,
            hasBlePermission = com.hnesslink.ble.BlePermissions.hasBle(app),
            hasLocationPermission = com.hnesslink.ble.BlePermissions.hasLocation(app),
            hasBackgroundLocationPermission = com.hnesslink.ble.BlePermissions.hasBackgroundLocation(app),
            notificationAccess = notificationListenerEnabled(),
            protocolConfigured = state.protocolConfigured,
            savedBikeName = state.savedBikeName,
            rssi = state.rssi,
            lastDataAtMs = state.lastDataAtMs,
        )
    }

    private fun connectionStatusText(state: com.hnesslink.ble.BikeConnectionState): String = when (state.phase) {
        ConnectionPhase.Idle -> app.getString(com.hnesslink.R.string.conn_idle)
        ConnectionPhase.Scanning -> app.getString(com.hnesslink.R.string.conn_searching)
        ConnectionPhase.Connecting -> app.getString(com.hnesslink.R.string.conn_connecting)
        ConnectionPhase.Discovering -> app.getString(com.hnesslink.R.string.conn_setup)
        ConnectionPhase.Connected -> app.getString(com.hnesslink.R.string.conn_connected)
        ConnectionPhase.Reconnecting -> app.getString(com.hnesslink.R.string.conn_reconnecting)
        ConnectionPhase.Disconnected -> app.getString(com.hnesslink.R.string.conn_idle)
    }

    private fun applySettings(settings: AppSettingsState) {
        val preferred = settings.musicAppPackage.ifBlank { null }
        val previous = app.mediaControl.preferredPackage
        app.mediaControl.preferredPackage = preferred
        if (preferred != previous && app.mediaControl.state.value.activePackage != null) {
            app.mediaControl.refresh()
        }
    }

    // ---------------------------------------------------------------------
    // Bike keys
    // ---------------------------------------------------------------------

    override fun wantsImmediateUpDown(): Boolean =
        _routes.value.last().screen == AppScreen.VOLUME

    override fun onKey(code: Int): Boolean {
        val screen = _routes.value.last().screen
        return when (code) {
            BikeKeyCode.ENTER -> when (screen) {
                AppScreen.MENU -> {
                    openMenuSelection()
                    true
                }

                AppScreen.NAVIGATION -> {
                    if (_main.value.navigationInfo != null) {
                        cancelNavigation()
                    } else {
                        emitScreenKey(ScreenKeyEvent.ENTER)
                    }
                    true
                }

                // Music: Enter is play/pause (handled by MediaButtonHandler with media session).
                AppScreen.MUSIC -> false

                AppScreen.VOLUME -> true

                AppScreen.CONNECTION -> {
                    if (ble.state.value.isActive) stopSession() else startScan()
                    true
                }

                AppScreen.ASSISTANT -> {
                    openGoogleAssistant()
                    true
                }

                else -> {
                    emitScreenKey(ScreenKeyEvent.ENTER)
                    true
                }
            }

            BikeKeyCode.BACK -> when (screen) {
                AppScreen.MENU -> true

                AppScreen.CONNECTION -> {
                    if (_routes.value.size > 1) back()
                    true
                }

                AppScreen.ASSISTANT -> {
                    back()
                    true
                }

                else -> {
                    emitScreenKey(ScreenKeyEvent.BACK)
                    true
                }
            }

            else -> false
        }
    }

    override fun onUpDownSingle(code: Int): Boolean {
        val screen = _routes.value.last().screen
        val key = if (code == BikeKeyCode.UP) ScreenKeyEvent.UP else ScreenKeyEvent.DOWN
        return when (screen) {
            AppScreen.MENU -> {
                val delta = if (code == BikeKeyCode.UP) -1 else 1
                val count = MENU_TILES.size
                _menuSelection.value = ((_menuSelection.value + delta) % count + count) % count
                true
            }
            // Music: Up/Down is previous/next track through the media session.
            AppScreen.MUSIC -> false
            AppScreen.CONNECTION, AppScreen.VOLUME, AppScreen.ASSISTANT -> true
            else -> {
                emitScreenKey(key)
                true
            }
        }
    }

    override fun onUpDownImmediate(code: Int): Boolean {
        adjustMediaVolume(if (code == BikeKeyCode.UP) 1 else -1)
        return true
    }

    // ---------------------------------------------------------------------
    // System state and permissions
    // ---------------------------------------------------------------------

    fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED

    private fun notificationListenerEnabled(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(app).contains(app.packageName)

    /** Re-checks permissions, location and notification access. Call on resume. */
    fun refreshSystemState() {
        _main.update {
            it.copy(
                notificationAccess = notificationListenerEnabled(),
                hasLocation = com.hnesslink.ble.BlePermissions.hasLocation(app),
                hasCallLogPermission = hasPermission(Manifest.permission.READ_CALL_LOG),
                hasReadSmsPermission = hasPermission(Manifest.permission.READ_SMS),
            )
        }
        _connection.update {
            it.copy(
                hasBlePermission = com.hnesslink.ble.BlePermissions.hasBle(app),
                hasLocationPermission = com.hnesslink.ble.BlePermissions.hasLocation(app),
                hasBackgroundLocationPermission = com.hnesslink.ble.BlePermissions.hasBackgroundLocation(app),
                notificationAccess = notificationListenerEnabled(),
            )
        }
        refreshRecent()
    }

    fun openNotificationAccessSettings() {
        try {
            app.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: Exception) {
            Logger.error("Notification access settings could not open: ${e.message}.")
        }
    }

    /** Opens this app's system settings, where Android 11+ lets the user allow all-the-time location. */
    fun openAppSettings() {
        try {
            app.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${app.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: Exception) {
            Logger.error("App settings could not open: ${e.message}.")
        }
    }

    fun refreshRecent() {
        viewModelScope.launch {
            val calls = withContext(Dispatchers.IO) { queryRecentCalls() }
            val messages = withContext(Dispatchers.IO) { queryUnreadMessages() }
            _callsFlow.value = calls
            _messagesFlow.value = messages
        }
    }

    private fun queryRecentCalls(): List<RecentCall> {
        if (!hasPermission(Manifest.permission.READ_CALL_LOG)) return emptyList()
        val out = ArrayList<RecentCall>()
        try {
            app.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(
                    CallLog.Calls.CACHED_NAME,
                    CallLog.Calls.NUMBER,
                    CallLog.Calls.DATE,
                    CallLog.Calls.TYPE,
                ),
                null,
                null,
                "${CallLog.Calls.DATE} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext() && out.size < 3) {
                    val number = cursor.getString(1).orEmpty()
                    val name = cursor.getString(0)?.takeIf { it.isNotBlank() }
                        ?: number.ifBlank { "?" }
                    out += RecentCall(
                        name = name,
                        number = number,
                        timeMs = cursor.getLong(2),
                        missed = cursor.getInt(3) == CallLog.Calls.MISSED_TYPE,
                    )
                }
            }
        } catch (_: Exception) {
            // Permission revoked or provider missing.
        }
        return out
    }

    private fun queryUnreadMessages(): List<RecentMessage> {
        if (!hasPermission(Manifest.permission.READ_SMS)) return emptyList()
        val out = ArrayList<RecentMessage>()
        try {
            app.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.READ} = 0",
                null,
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext() && out.size < 2) {
                    val address = cursor.getString(0).orEmpty()
                    out += RecentMessage(
                        sender = address.ifBlank { "?" },
                        address = address,
                        body = cursor.getString(1).orEmpty(),
                        timeMs = cursor.getLong(2),
                    )
                }
            }
        } catch (_: Exception) {
            // Permission revoked or provider missing.
        }
        return out
    }

    // ---------------------------------------------------------------------
    // Connection actions
    // ---------------------------------------------------------------------

    private var userStoppedAutoConnect = false

    fun startScan() {
        userStoppedAutoConnect = false
        ble.startScan()
    }

    fun stopSession() {
        userStoppedAutoConnect = true
        ble.stopSession()
    }

    /** Connects to the saved bike by itself when it is powered on. */
    fun autoConnectIfSaved() {
        if (userStoppedAutoConnect) return
        ble.autoConnectIfSaved()
    }

    fun forgetSavedBike() {
        userStoppedAutoConnect = false
        ble.forgetSavedBike()
    }

    fun testConnection() {
        if (!ble.testConnection()) {
            try {
                android.widget.Toast.makeText(
                    app,
                    app.getString(R.string.conn_test_not_connected),
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            } catch (_: Exception) {
                // Toast is best effort.
            }
        }
    }

    // ---------------------------------------------------------------------
    // Navigation actions
    // ---------------------------------------------------------------------

    private fun mapPackage(): String? = when (app.settings.state.value.mapApp) {
        MapApp.GOOGLE_MAPS -> "com.google.android.apps.maps"
        MapApp.ORGANIC_MAPS -> "app.organicmaps"
        MapApp.ANY -> null
    }

    private fun launchMap(uri: Uri, packageName: String?) {
        val candidates = ArrayList<Intent>()
        if (packageName != null) candidates.add(Intent(Intent.ACTION_VIEW, uri).setPackage(packageName))
        candidates.add(Intent(Intent.ACTION_VIEW, uri))
        for (intent in candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(intent)
                return
            } catch (_: Exception) {
                // Try the next candidate.
            }
        }
        Logger.error("No map app found for navigation.")
    }

    fun startNavigationApp() {
        launchMap(Uri.parse("geo:0,0?q="), mapPackage())
    }

    fun startNavigationTo(place: FavoritePlace) {
        startNavigationTo(place.name, place.address, place.lat, place.lon)
    }

    fun startNavigationTo(destination: RecentDestination) {
        startNavigationTo(destination.name, destination.address, destination.lat, destination.lon)
    }

    fun startNavigationTo(name: String, address: String, lat: Double?, lon: Double?) {
        app.favorites.addRecent(RecentDestination(name, address, lat, lon))
        _liveMap.update {
            it.copy(destination = if (lat != null && lon != null) lat to lon else null)
        }
        val label = address.ifBlank { name }
        val encoded = Uri.encode(label)
        val mapApp = app.settings.state.value.mapApp
        val uri = when {
            lat != null && lon != null && mapApp == MapApp.GOOGLE_MAPS ->
                Uri.parse("google.navigation:q=$lat,$lon")
            lat != null && lon != null ->
                Uri.parse("geo:$lat,$lon?q=$lat,$lon($encoded)")
            else -> Uri.parse("geo:0,0?q=$encoded")
        }
        launchMap(uri, mapPackage())
    }

    fun searchNearby(query: String) {
        val encoded = Uri.encode("$query near me")
        launchMap(Uri.parse("geo:0,0?q=$encoded"), mapPackage())
    }

    fun cancelNavigation() {
        ble.clearNavigationInfo()
        _liveMap.update { it.copy(destination = null) }
        Logger.info("Navigation cancelled from phone.")
    }

    // ---------------------------------------------------------------------
    // Google Assistant
    // ---------------------------------------------------------------------

    /** Opens Google Assistant with the voice input screen. Falls back to other voice helpers. */
    fun openGoogleAssistant() {
        val candidates = listOf(
            Intent(Intent.ACTION_ASSIST).setPackage("com.google.android.googlequicksearchbox"),
            Intent(Intent.ACTION_ASSIST),
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            ),
        )
        for (intent in candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(intent)
                Logger.info("Google Assistant opened via ${intent.action}.")
                return
            } catch (_: Exception) {
                // Try the next intent.
            }
        }
        Logger.error("Google Assistant could not open: no voice app found.")
        try {
            android.widget.Toast.makeText(
                app,
                app.getString(R.string.assistant_not_available),
                android.widget.Toast.LENGTH_LONG,
            ).show()
        } catch (_: Exception) {
            // Toast is only a best-effort message.
        }
    }

    // ---------------------------------------------------------------------
    // Live map location
    // ---------------------------------------------------------------------

    private val _liveMap = MutableStateFlow(LiveMapUiState())
    val liveMapState: StateFlow<LiveMapUiState> = _liveMap.asStateFlow()

    private var liveMapUsers = 0
    private var liveLocationListening = false
    private var lastLiveLogAt = 0L
    private var lastLiveFix: Location? = null

    private val liveLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            applyLiveLocation(location, initial = false)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

        override fun onProviderEnabled(provider: String) = Unit

        override fun onProviderDisabled(provider: String) = Unit
    }

    /** Called when a map preview becomes visible. Location runs only while a map is visible. */
    fun startLiveMap() {
        liveMapUsers++
        if (liveMapUsers == 1) startLiveLocationUpdates()
    }

    fun stopLiveMap() {
        liveMapUsers = (liveMapUsers - 1).coerceAtLeast(0)
        if (liveMapUsers == 0) stopLiveLocationUpdates()
    }

    @Suppress("MissingPermission", "DEPRECATION")
    private fun startLiveLocationUpdates() {
        if (!com.hnesslink.ble.BlePermissions.hasLocation(app)) {
            Logger.info("Live map: location permission is not granted.")
            _liveMap.update { it.copy(tracking = false) }
            return
        }
        val manager = app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return

        var best: Location? = null
        for (provider in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )) {
            try {
                val location = manager.getLastKnownLocation(provider)
                if (location != null && (best == null || location.time > best.time)) best = location
            } catch (_: SecurityException) {
                // Permission was revoked.
            } catch (_: Exception) {
                // Provider is missing on this phone.
            }
        }
        if (best != null) applyLiveLocation(best, initial = true)

        var started = false
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (manager.isProviderEnabled(provider)) {
                    manager.requestLocationUpdates(
                        provider,
                        1_000L,
                        1f,
                        liveLocationListener,
                        Looper.getMainLooper(),
                    )
                    started = true
                }
            } catch (_: SecurityException) {
                // Permission was revoked.
            } catch (_: IllegalArgumentException) {
                // Provider does not exist on this phone.
            }
        }
        liveLocationListening = started
        _liveMap.update { it.copy(tracking = started) }
        Logger.info(
            if (started) "Live map: location updates started." else "Live map: no location provider is enabled.",
        )
    }

    private fun stopLiveLocationUpdates() {
        if (!liveLocationListening) return
        try {
            val manager = app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            manager?.removeUpdates(liveLocationListener)
        } catch (_: Exception) {
            // Updates may already be gone.
        }
        liveLocationListening = false
        _liveMap.update { it.copy(tracking = false) }
        Logger.info("Live map: location updates stopped.")
    }

    private fun applyLiveLocation(location: Location, initial: Boolean) {
        val previous = lastLiveFix
        val time = location.time.takeIf { it > 0L } ?: System.currentTimeMillis()
        var distance = 0f
        var speedMps = if (location.hasSpeed() && location.speed >= 0f) location.speed else 0f
        var heading = if (location.hasBearing()) location.bearing else _liveMap.value.headingDeg
        if (previous != null) {
            val result = FloatArray(1)
            Location.distanceBetween(
                previous.latitude,
                previous.longitude,
                location.latitude,
                location.longitude,
                result,
            )
            distance = result[0]
            val seconds = ((time - previous.time) / 1000.0).coerceAtLeast(0.0)
            if (!location.hasSpeed() && seconds > 0.0 && distance < 500f) {
                speedMps = (distance / seconds).toFloat()
            }
            if (!location.hasBearing() && distance > 1f) {
                heading = previous.bearingTo(location)
            }
        }
        val speedKmh = (speedMps * 3.6f).coerceIn(0f, 300f)
        val accuracy = if (location.hasAccuracy()) location.accuracy else 0f
        _liveMap.update { state ->
            val oldTrail = state.trail
            val last = oldTrail.lastOrNull()
            val gapReset = previous != null && time - previous.time > 120_000L
            val newTrail = when {
                last == null || gapReset -> listOf(location.latitude to location.longitude)
                else -> {
                    val result = FloatArray(1)
                    Location.distanceBetween(
                        last.first,
                        last.second,
                        location.latitude,
                        location.longitude,
                        result,
                    )
                    if (result[0] >= 2f) {
                        (oldTrail + (location.latitude to location.longitude)).takeLast(600)
                    } else {
                        oldTrail
                    }
                }
            }
            state.copy(
                latitude = location.latitude,
                longitude = location.longitude,
                speedKmh = speedKmh,
                headingDeg = heading,
                accuracyM = accuracy,
                timeMs = time,
                trail = newTrail,
            )
        }
        lastLiveFix = location
        val now = System.currentTimeMillis()
        if (initial || now - lastLiveLogAt > 3_000L || distance > 15f) {
            lastLiveLogAt = now
            Logger.info(
                String.format(
                    Locale.US,
                    "Live map: %.5f, %.5f · %.0f km/h · %.0f° %s · ±%.0f m",
                    location.latitude,
                    location.longitude,
                    speedKmh,
                    heading,
                    compassLabel(heading),
                    accuracy,
                ),
            )
        }
    }

    // ---------------------------------------------------------------------
    // Music actions
    // ---------------------------------------------------------------------

    fun togglePlayPause() {
        if (!app.mediaControl.togglePlayPause()) openMusicApp()
    }

    fun nextTrack() {
        app.mediaControl.skipNext()
    }

    fun previousTrack() {
        app.mediaControl.skipPrevious()
    }

    fun openMusicApp() {
        val pkg = app.settings.state.value.musicAppPackage
        val candidates = ArrayList<Intent>()
        if (pkg.isNotBlank()) {
            app.packageManager.getLaunchIntentForPackage(pkg)?.let { candidates.add(it) }
        }
        candidates.add(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC))
        for (intent in candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(intent)
                return
            } catch (_: Exception) {
                // Try the next candidate.
            }
        }
        Logger.error("No music app found.")
    }

    // ---------------------------------------------------------------------
    // Weather
    // ---------------------------------------------------------------------

    fun refreshWeather() {
        app.refreshWeather()
    }

    // ---------------------------------------------------------------------
    // Calls and messages
    // ---------------------------------------------------------------------

    fun answerActiveCall() = app.assistant.answerActiveCall()

    fun declineActiveCall() = app.assistant.declineActiveCall()

    fun dismissActiveMessage() = app.assistant.dismissActiveMessage()

    fun replyToActiveMessage() = app.assistant.openActiveMessageReply()

    fun callNumber(number: String) {
        if (number.isBlank()) return
        val uri = Uri.parse("tel:" + Uri.encode(number))
        val action = if (hasPermission(Manifest.permission.CALL_PHONE)) {
            Intent.ACTION_CALL
        } else {
            Intent.ACTION_DIAL
        }
        try {
            app.startActivity(Intent(action, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Logger.error("Call failed: ${e.message}.")
        }
    }

    @Suppress("DEPRECATION")
    fun sendQuickReply(address: String, text: String): Boolean {
        if (text.isBlank()) return false
        if (address.isNotBlank() && hasPermission(Manifest.permission.SEND_SMS)) {
            return try {
                val sms = SmsManager.getDefault()
                val parts = sms.divideMessage(text)
                if (parts.size > 1) {
                    sms.sendMultipartTextMessage(address, null, parts, null, null)
                } else {
                    sms.sendTextMessage(address, null, text, null, null)
                }
                Logger.info("Quick reply sent to $address.")
                true
            } catch (e: Exception) {
                Logger.error("Quick reply failed: ${e.message}.")
                false
            }
        }
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$address")).apply {
                putExtra("sms_body", text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    // ---------------------------------------------------------------------
    // Rides (Trip History)
    // ---------------------------------------------------------------------

    fun deleteTrip(id: Long) {
        app.deleteTrip(id)
    }

    /** Loads one trip track from the local database. Call from a background thread. */
    fun tripTrack(id: Long): List<TrackPoint> = app.rideStats.trackFor(id)

    /** Writes one trip as GPX or CSV and opens the Android share sheet. */
    fun shareTrip(id: Long, format: ExportFormat) {
        viewModelScope.launch {
            val trip = app.rideStats.state.value.trips.firstOrNull { it.id == id } ?: return@launch
            val content = withContext(Dispatchers.IO) {
                val track = app.rideStats.trackFor(id)
                when (format) {
                    ExportFormat.GPX -> TripExporter.buildGpx(trip, track)
                    ExportFormat.CSV -> TripExporter.buildCsv(trip, track)
                }
            }
            shareContent(TripExporter.tripFileName(trip, format), content, format, R.string.trip_share_title)
        }
    }

    /** Writes all trips as one GPX or CSV file and opens the Android share sheet. */
    fun shareAllTrips(format: ExportFormat) {
        viewModelScope.launch {
            val trips = app.rideStats.state.value.trips
            if (trips.isEmpty()) return@launch
            val content = withContext(Dispatchers.IO) {
                val tracks = trips.associate { it.id to app.rideStats.trackFor(it.id) }
                when (format) {
                    ExportFormat.GPX -> TripExporter.buildAllGpx(trips, tracks)
                    ExportFormat.CSV -> TripExporter.buildAllCsv(trips, tracks)
                }
            }
            shareContent(TripExporter.allFileName(format), content, format, R.string.trip_share_title)
        }
    }

    private suspend fun shareContent(
        fileName: String,
        content: String,
        format: ExportFormat,
        titleRes: Int,
    ) {
        val file = withContext(Dispatchers.IO) {
            TripExporter.writeExport(app, fileName, content)
        }
        val shared = TripExporter.share(app, file, format.mime, app.getString(titleRes))
        if (!shared) Logger.error("Trip export could not open the share sheet.")
    }

    // ---------------------------------------------------------------------
    // Settings and apps
    // ---------------------------------------------------------------------

    fun refreshSettingsExtras() {
        viewModelScope.launch {
            val musicApps = withContext(Dispatchers.IO) { queryMusicApps() }
            _musicApps.value = musicApps
        }
    }

    private fun queryMusicApps(): List<MusicAppInfo> {
        val pm = app.packageManager
        val found = LinkedHashMap<String, String>()
        fun add(pkg: String) {
            if (pkg.isBlank() || pkg == app.packageName || found.containsKey(pkg)) return
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) {
                pkg
            }
            found[pkg] = label
        }
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
            Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("file:///"), "audio/*"),
        )
        for (intent in intents) {
            try {
                pm.queryIntentActivities(intent, 0).forEach { add(it.activityInfo.packageName) }
            } catch (_: Exception) {
                // Skip an unavailable query.
            }
        }
        // Media apps that expose a MediaBrowserService (Spotify, YouTube Music, etc.).
        try {
            pm.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0)
                .forEach { add(it.serviceInfo.packageName) }
        } catch (_: Exception) {
            // Skip an unavailable query.
        }
        // Also list the app that is playing now and the saved player.
        app.mediaControl.state.value.activePackage?.let { add(it) }
        app.settings.state.value.musicAppPackage.takeIf { it.isNotBlank() }?.let { add(it) }
        return found.map { MusicAppInfo(it.value, it.key) }
            .sortedBy { it.label.lowercase(Locale.US) }
    }

    fun setMapApp(mapApp: MapApp) {
        app.settings.setMapApp(mapApp)
        ble.clearNavigationInfo()
    }

    fun setMusicAppPackage(pkg: String) = app.settings.setMusicAppPackage(pkg)
    fun setFontSize(size: FontSizeSetting) = app.settings.setFontSize(size)
    fun setNetworkEnabled(enabled: Boolean) = app.settings.setNetworkEnabled(enabled)
    fun setKeepScreenOn(enabled: Boolean) = app.settings.setKeepScreenOn(enabled)

    fun mediaVolume(): Pair<Int, Int> {
        val manager = app.getSystemService(AudioManager::class.java) ?: return 0 to 0
        return manager.getStreamVolume(AudioManager.STREAM_MUSIC) to
            manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    }

    fun refreshMediaVolume() {
        _mediaVolume.value = mediaVolume()
    }

    fun setMediaVolume(level: Int) {
        val manager = app.getSystemService(AudioManager::class.java) ?: return
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = level.coerceIn(0, max)
        try {
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        } catch (_: Exception) {
            // Volume change blocked.
        }
        _mediaVolume.value = manager.getStreamVolume(AudioManager.STREAM_MUSIC) to max
    }

    fun adjustMediaVolume(delta: Int) {
        val manager = app.getSystemService(AudioManager::class.java) ?: return
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val target = (current + delta).coerceIn(0, max)
        if (target != current) {
            try {
                manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            } catch (_: Exception) {
                // Volume change blocked.
            }
        }
        _mediaVolume.value = manager.getStreamVolume(AudioManager.STREAM_MUSIC) to max
    }

    fun updatePlaces(places: List<FavoritePlace>) = app.favorites.updatePlaces(places)
    fun updateContacts(contacts: List<FavoriteContact>) = app.favorites.updateContacts(contacts)

    companion object {
        private val MENU_TILES = listOf(
            AppScreen.NAVIGATION,
            AppScreen.CALL,
            AppScreen.MESSAGE,
            AppScreen.MUSIC,
            AppScreen.VOLUME,
            AppScreen.RIDES,
            AppScreen.SETTINGS,
            AppScreen.ASSISTANT,
        )

        fun factory(app: HnessLinkApp): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = HnessViewModel(app) as T
        }
    }
}
