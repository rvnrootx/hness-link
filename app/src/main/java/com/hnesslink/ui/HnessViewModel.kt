package com.hnesslink.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.provider.CallLog
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hnesslink.AppSettings
import com.hnesslink.AppSettingsState
import com.hnesslink.FontSizeSetting
import com.hnesslink.HnessLinkApp
import com.hnesslink.MapApp
import com.hnesslink.assist.AssistState
import com.hnesslink.ble.BikeConnectionService
import com.hnesslink.ble.BikeConnectionState
import com.hnesslink.ble.BlePermissions
import com.hnesslink.ble.ConnectionPhase
import com.hnesslink.ble.DebugLogEntry
import com.hnesslink.ble.LogDirection
import com.hnesslink.crash.CrashPhase
import com.hnesslink.crash.CrashState
import com.hnesslink.data.FavoriteContact
import com.hnesslink.data.FavoritePlace
import com.hnesslink.data.FavoritesState
import com.hnesslink.data.RecentDestination
import com.hnesslink.data.TripSummary
import com.hnesslink.export.GpxExporter
import com.hnesslink.media.MediaControlState
import com.hnesslink.model.Weather
import com.hnesslink.nav.NavigationInfo
import com.hnesslink.obd.ObdDevice
import com.hnesslink.obd.ObdState
import com.hnesslink.ride.RideStatsState
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ride.Trip
import com.hnesslink.util.Logger
import com.hnesslink.weather.WeatherState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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
    MAIN("main"),
    RIDES("rides"),
    TRIP("trip"),
    SETTINGS("settings"),
    DEBUG("debug"),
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
    val protocolConfigured: Boolean = true,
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
    val ride: RideStatsState = RideStatsState(),
    val obd: ObdState = ObdState(),
    val crash: CrashState = CrashState(),
    val settings: AppSettingsState = AppSettingsState(),
    val favorites: FavoritesState = FavoritesState(),
    val trips: List<TripSummary> = emptyList(),
)

data class RidesUiState(
    val trips: List<TripSummary> = emptyList(),
    val tracks: Map<Long, List<TrackPoint>> = emptyMap(),
    val filterDays: Int? = null,
    val totalRides: Int = 0,
    val totalMiles: Float = 0f,
    val totalDurationMs: Long = 0L,
    val avgMpg: Double? = null,
)

data class TripDetailUiState(
    val summary: TripSummary? = null,
    val trip: Trip? = null,
    val track: List<TrackPoint> = emptyList(),
    val gpxFile: String? = null,
)

data class MusicAppInfo(
    val label: String,
    val packageName: String,
)

data class SettingsUiState(
    val settings: AppSettingsState = AppSettingsState(),
    val phase: ConnectionPhase = ConnectionPhase.Idle,
    val connected: Boolean = false,
    val favorites: FavoritesState = FavoritesState(),
    val pairedDevices: List<ObdDevice> = emptyList(),
    val musicApps: List<MusicAppInfo> = emptyList(),
    val storageBytes: Long = 0L,
    val totalTrips: Int = 0,
)

enum class LogFilter(val label: String) {
    ALL("All"),
    BLE("BLE"),
    OBD("OBD"),
    NAV("Nav"),
    CRASH("Crash"),
    MEDIA("Media"),
}

data class DebugLogUiState(
    val entries: List<DebugLogEntry> = emptyList(),
    val filter: LogFilter = LogFilter.ALL,
)

/**
 * One ViewModel for the whole app. Each screen gets its own UiState data class
 * exposed as a StateFlow.
 */
class HnessViewModel(private val app: HnessLinkApp) : ViewModel() {

    private val ble = app.bikeBleManager

    // ---------------------------------------------------------------------
    // Navigation stack
    // ---------------------------------------------------------------------

    private val _routes = MutableStateFlow(
        if (ble.state.value.phase == ConnectionPhase.Connected) {
            listOf(Route(AppScreen.MAIN))
        } else {
            listOf(Route(AppScreen.CONNECTION))
        },
    )
    val routes: StateFlow<List<Route>> = _routes.asStateFlow()
    val currentRoute: StateFlow<Route> = _routes
        .map { it.last() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, _routes.value.last())

    fun navigate(route: Route) {
        _routes.update { it + route }
    }

    fun back() {
        _routes.update { list -> if (list.size > 1) list.dropLast(1) else list }
    }

    fun resetTo(route: Route) {
        _routes.value = listOf(route)
    }

    // ---------------------------------------------------------------------
    // Screen states
    // ---------------------------------------------------------------------

    private val _connection = MutableStateFlow(ConnectionUiState())
    val connectionState: StateFlow<ConnectionUiState> = _connection.asStateFlow()

    private val _main = MutableStateFlow(MainUiState())
    val mainState: StateFlow<MainUiState> = _main.asStateFlow()

    private val _ridesFilter = MutableStateFlow<Int?>(null)
    val ridesState: StateFlow<RidesUiState> = combine(
        app.tripStore.state,
        _ridesFilter,
        app.rideStats.state,
    ) { trips, days, rideState ->
        buildRides(trips, days, rideState.trips.associate { it.id to it.track })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RidesUiState())

    val tripDetailState: StateFlow<TripDetailUiState> = combine(
        currentRoute,
        app.tripStore.state,
        app.rideStats.state,
    ) { route, summaries, rideState ->
        val id = if (route.screen == AppScreen.TRIP) route.tripId else -1L
        val summary = summaries.firstOrNull { it.id == id }
        val rideTrip = rideState.trips.firstOrNull { it.id == id }
        val track = rideTrip?.track?.takeIf { it.isNotEmpty() }
            ?: if (id >= 0) app.rideStats.trackFor(id) else emptyList()
        TripDetailUiState(summary = summary, trip = rideTrip, track = track, gpxFile = summary?.gpxFilePath)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, TripDetailUiState())

    private val _pairedDevices = MutableStateFlow<List<ObdDevice>>(emptyList())
    private val _musicApps = MutableStateFlow<List<MusicAppInfo>>(emptyList())
    private val _storageBytes = MutableStateFlow(0L)

    private val settingsBase = combine(
        app.settings.state,
        ble.state,
        app.favorites.state,
        app.obdManager.state,
        app.tripStore.state,
    ) { settings, bike, favorites, _, trips ->
        SettingsUiState(
            settings = settings,
            phase = bike.phase,
            connected = bike.phase == ConnectionPhase.Connected,
            favorites = favorites,
            totalTrips = trips.size,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState())

    val settingsState: StateFlow<SettingsUiState> = combine(
        settingsBase,
        _pairedDevices,
        _musicApps,
        _storageBytes,
    ) { base, paired, musicApps, storage ->
        base.copy(pairedDevices = paired, musicApps = musicApps, storageBytes = storage)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState())

    private val _debugFilter = MutableStateFlow(LogFilter.ALL)
    val debugState: StateFlow<DebugLogUiState> = combine(ble.state, _debugFilter) { bike, filter ->
        DebugLogUiState(entries = bike.logs, filter = filter)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DebugLogUiState())

    private val _bossRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _bossRunning.asStateFlow()

    private val _callsFlow = MutableStateFlow<List<RecentCall>>(emptyList())
    private val _messagesFlow = MutableStateFlow<List<RecentMessage>>(emptyList())

    // ---------------------------------------------------------------------
    // Init: collect service, BLE, media, weather, OBD, assist, settings
    // ---------------------------------------------------------------------

    init {
        viewModelScope.launch {
            BikeConnectionService.running.collect { _bossRunning.value = it }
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
            app.assistant.state.collect { assist -> _main.update { it.copy(assist = assist) } }
        }
        viewModelScope.launch {
            app.rideStats.state.collect { ride -> _main.update { it.copy(ride = ride) } }
        }
        viewModelScope.launch {
            app.obdManager.state.collect { obd -> _main.update { it.copy(obd = obd) } }
        }
        viewModelScope.launch {
            app.crashDetector.state.collect { crash -> _main.update { it.copy(crash = crash) } }
        }
        viewModelScope.launch {
            app.settings.state.collect { settings ->
                _main.update { it.copy(settings = settings) }
                applySettings(settings)
            }
        }
        viewModelScope.launch {
            app.favorites.state.collect { favorites -> _main.update { it.copy(favorites = favorites) } }
        }
        viewModelScope.launch {
            app.tripStore.state.collect { trips -> _main.update { it.copy(trips = trips) } }
        }
        viewModelScope.launch {
            _callsFlow.collect { calls -> _main.update { it.copy(recentCalls = calls) } }
        }
        viewModelScope.launch {
            _messagesFlow.collect { messages -> _main.update { it.copy(unreadMessages = messages) } }
        }
        // Auto-navigate from connection to the riding dashboard on BLE connect.
        viewModelScope.launch {
            ble.state
                .map { it.phase == ConnectionPhase.Connected }
                .distinctUntilChanged()
                .collect { connected ->
                    if (connected && _routes.value.last().screen == AppScreen.CONNECTION) {
                        _routes.value = listOf(Route(AppScreen.MAIN))
                    }
                }
        }
        refreshSystemState()
    }

    private fun onBikeState(state: BikeConnectionState) {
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
            hasBlePermission = BlePermissions.hasBle(app),
            protocolConfigured = state.protocolConfigured,
        )
    }

    private fun connectionStatusText(state: BikeConnectionState): String = when (state.phase) {
        ConnectionPhase.Idle -> app.getString(com.hnesslink.R.string.conn_idle)
        ConnectionPhase.Scanning -> app.getString(com.hnesslink.R.string.conn_searching)
        ConnectionPhase.Connecting -> app.getString(com.hnesslink.R.string.conn_connecting)
        ConnectionPhase.Discovering -> app.getString(com.hnesslink.R.string.conn_setup)
        ConnectionPhase.Connected -> app.getString(com.hnesslink.R.string.conn_connected)
        ConnectionPhase.Reconnecting -> app.getString(com.hnesslink.R.string.conn_reconnecting)
        ConnectionPhase.Disconnected -> app.getString(com.hnesslink.R.string.conn_idle)
    }

    private fun applySettings(settings: AppSettingsState) {
        app.assistant.setSpeechRate(settings.voiceSpeed)
        val preferred = settings.musicAppPackage.ifBlank { null }
        val previous = app.mediaControl.preferredPackage
        app.mediaControl.preferredPackage = preferred
        if (preferred != previous && app.mediaControl.state.value.activePackage != null) {
            app.mediaControl.refresh()
        }
        app.obdManager.pollIntervalMs = settings.obdPollMs.toLong()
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
                hasLocation = BlePermissions.hasLocation(app),
                hasCallLogPermission = hasPermission(Manifest.permission.READ_CALL_LOG),
                hasReadSmsPermission = hasPermission(Manifest.permission.READ_SMS),
            )
        }
        _connection.update { it.copy(hasBlePermission = BlePermissions.hasBle(app)) }
        refreshRecent()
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

    fun startScan() {
        ble.startScan()
    }

    fun stopSession() {
        ble.stopSession()
    }

    fun resetPairing() {
        ble.stopSession()
        app.settings.resetPairing()
        Logger.info("Pairing reset.")
    }

    // ---------------------------------------------------------------------
    // Navigation card actions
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
        if (lat != null && lon != null) app.refreshDestinationWeather(lat, lon)
    }

    fun searchNearby(query: String) {
        val encoded = Uri.encode("$query near me")
        launchMap(Uri.parse("geo:0,0?q=$encoded"), mapPackage())
    }

    fun cancelNavigation() {
        ble.clearNavigationInfo()
        Logger.info("Navigation cancelled from phone.")
    }

    // ---------------------------------------------------------------------
    // Music card actions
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

    fun speak(text: String) {
        app.assistant.speak(text)
    }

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
    // Ride, OBD, Safety
    // ---------------------------------------------------------------------

    fun endRide() {
        app.endCurrentRide()
    }

    fun connectObd(address: String) {
        app.obdManager.connect(address)
    }

    fun disconnectObd() {
        app.obdManager.disconnect()
    }

    fun scanDtcs() {
        app.obdManager.scanDtcs()
    }

    fun clearDtcs() {
        app.obdManager.clearDtcs()
    }

    fun setCrashDetection(enabled: Boolean) {
        app.settings.setCrashDetectionEnabled(enabled)
        app.crashDetector.refreshSetting()
    }

    fun setEmergencyContact(number: String) {
        app.settings.setEmergencyContact(number.trim())
    }

    fun testSos() {
        app.crashDetector.testSos()
    }

    fun cancelCrashCountdown() {
        app.crashDetector.cancelCountdown()
    }

    fun markReminderDone(id: String) {
        app.rideStats.markReminderDone(id)
    }

    // ---------------------------------------------------------------------
    // Rides and trips
    // ---------------------------------------------------------------------

    fun setRidesFilter(days: Int?) {
        _ridesFilter.value = days
    }

    fun deleteTrip(id: Long) {
        app.deleteTrip(id)
    }

    fun exportTrip(trip: Trip): String? = GpxExporter.export(app, trip)?.location

    fun shareTrip(trip: Trip, title: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, GpxExporter.buildGpx(trip))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Logger.error("Share failed: ${e.message}.")
        }
    }

    private fun buildRides(
        trips: List<TripSummary>,
        days: Int?,
        allTracks: Map<Long, List<TrackPoint>>,
    ): RidesUiState {
        val cutoff = if (days == null) Long.MIN_VALUE else System.currentTimeMillis() - days * 86_400_000L
        val filtered = trips.filter { it.startedAt >= cutoff }
        val totalMeters = filtered.sumOf { it.distanceMeters.toDouble() }.toFloat()
        val totalMiles = Formatters.metersToMiles(totalMeters)
        val totalDuration = filtered.sumOf { it.durationMs }
        val totalGallons = filtered.sumOf { it.fuelUsedLitres.toDouble() } * 0.264172
        val avgMpg = if (totalGallons > 0.0 && totalMiles > 0f) totalMiles / totalGallons else null
        return RidesUiState(
            trips = filtered,
            tracks = filtered.associate { it.id to (allTracks[it.id] ?: emptyList()) },
            filterDays = days,
            totalRides = filtered.size,
            totalMiles = totalMiles,
            totalDurationMs = totalDuration,
            avgMpg = avgMpg,
        )
    }

    // ---------------------------------------------------------------------
    // Settings
    // ---------------------------------------------------------------------

    fun setDebugFilter(filter: LogFilter) {
        _debugFilter.value = filter
    }

    fun clearDebugLogs() {
        ble.clearLogs()
    }

    fun refreshSettingsExtras() {
        viewModelScope.launch {
            val devices = withContext(Dispatchers.IO) {
                if (BlePermissions.hasBle(app)) app.obdManager.listPairedDevices() else emptyList()
            }
            val musicApps = withContext(Dispatchers.IO) { queryMusicApps() }
            val storage = withContext(Dispatchers.IO) { app.storageUsedBytes() }
            _pairedDevices.value = devices
            _musicApps.value = musicApps
            _storageBytes.value = storage
        }
    }

    private fun queryMusicApps(): List<MusicAppInfo> {
        val pm = app.packageManager
        val found = LinkedHashMap<String, String>()
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
            Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("file:///"), "audio/*"),
        )
        for (intent in intents) {
            try {
                pm.queryIntentActivities(intent, 0).forEach { info ->
                    val pkg = info.activityInfo.packageName
                    if (pkg != app.packageName) {
                        found.putIfAbsent(pkg, info.loadLabel(pm).toString())
                    }
                }
            } catch (_: Exception) {
                // Skip an unavailable query.
            }
        }
        return found.map { MusicAppInfo(it.value, it.key) }.sortedBy { it.label.lowercase(Locale.US) }
    }

    fun setMapApp(mapApp: MapApp) {
        app.settings.setMapApp(mapApp)
        ble.clearNavigationInfo()
    }

    fun setVoiceSpeed(speed: Float) = app.settings.setVoiceSpeed(speed)
    fun setTurnThreshold(meters: Int) = app.settings.setTurnThresholdM(meters)
    fun setMusicAppPackage(pkg: String) = app.settings.setMusicAppPackage(pkg)
    fun setMuteVolume(muted: Boolean) = app.settings.setMuteVolume(muted)
    fun setCrashSensitivity(value: com.hnesslink.CrashSensitivity) {
        app.settings.setCrashSensitivity(value)
        app.crashDetector.refreshSetting()
    }
    fun setObdDeviceAddress(address: String) = app.settings.setObdDeviceAddress(address)
    fun setObdPollMs(ms: Int) = app.settings.setObdPollMs(ms)
    fun setObdAutoScan(enabled: Boolean) = app.settings.setObdAutoScan(enabled)
    fun setFontSize(size: FontSizeSetting) = app.settings.setFontSize(size)
    fun moveCard(id: String, delta: Int) = app.settings.moveCard(id, delta)
    fun setSpeakMessages(enabled: Boolean) = app.settings.setSpeakMessages(enabled)
    fun setSpeakCalls(enabled: Boolean) = app.settings.setSpeakCalls(enabled)

    fun mediaVolume(): Pair<Int, Int> {
        val manager = app.getSystemService(AudioManager::class.java) ?: return 0 to 0
        return manager.getStreamVolume(AudioManager.STREAM_MUSIC) to
            manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    }

    fun setMediaVolume(level: Int) {
        val manager = app.getSystemService(AudioManager::class.java) ?: return
        try {
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
        } catch (_: Exception) {
            // Volume change blocked.
        }
    }

    fun applyMute(muted: Boolean) {
        app.settings.setMuteVolume(muted)
        val manager = app.getSystemService(AudioManager::class.java) ?: return
        try {
            manager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE,
                AudioManager.FLAG_SHOW_UI,
            )
        } catch (_: Exception) {
            // Volume change blocked.
        }
    }

    fun updatePlaces(places: List<FavoritePlace>) = app.favorites.updatePlaces(places)
    fun updateContacts(contacts: List<FavoriteContact>) = app.favorites.updateContacts(contacts)
    fun updateQuickReplies(replies: List<String>) = app.favorites.updateQuickReplies(replies)

    fun exportAllTrips() {
        viewModelScope.launch {
            val trips = app.tripStore.state.value
            withContext(Dispatchers.IO) {
                for (summary in trips) {
                    val rideTrip = app.rideStats.state.value.trips.firstOrNull { it.id == summary.id }
                    val track = rideTrip?.track?.takeIf { it.isNotEmpty() }
                        ?: app.rideStats.trackFor(summary.id)
                    val trip = Trip(
                        id = summary.id,
                        startedAt = summary.startedAt,
                        endedAt = summary.endedAt,
                        durationMs = summary.durationMs,
                        distanceMeters = summary.distanceMeters,
                        avgSpeedKmh = summary.avgSpeedKmh,
                        maxSpeedKmh = summary.maxSpeedKmh,
                        fuelLitres = summary.fuelUsedLitres,
                        track = track,
                    )
                    GpxExporter.export(app, trip)
                }
            }
        }
    }

    fun clearAllData() {
        app.clearAllData()
        refreshSettingsExtras()
    }

    // ---------------------------------------------------------------------
    // Crash countdown "SOS Sent" detection is handled in the UI root.
    // ---------------------------------------------------------------------

    fun crashCountdownActive(): Boolean = app.crashDetector.state.value.phase == CrashPhase.COUNTDOWN

    companion object {
        fun factory(app: HnessLinkApp): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = HnessViewModel(app) as T
        }
    }
}

/** Categorises a debug log line for the filter chips on the debug screen. */
fun logCategory(entry: DebugLogEntry): LogFilter {
    val text = entry.label.lowercase(Locale.US)
    return when {
        text.contains("obd") || text.contains("dtc") || text.contains("elm327") -> LogFilter.OBD
        text.contains("navigation") || text.contains("guidance") || text.contains("maps") ||
            text.contains("organic") || text.contains("turn") || text.contains("route") -> LogFilter.NAV
        text.contains("crash") || text.contains("sos") || text.contains("countdown") -> LogFilter.CRASH
        text.contains("media") || text.contains("button") || text.contains("play") ||
            text.contains("pause") || text.contains("track") || text.contains("volume") -> LogFilter.MEDIA
        else -> LogFilter.BLE
    }
}

/** Reconstructs a Trip from a stored summary and its track. */
fun TripSummary.toTrip(track: List<TrackPoint>): Trip = Trip(
    id = id,
    startedAt = startedAt,
    endedAt = endedAt,
    durationMs = durationMs,
    distanceMeters = distanceMeters,
    avgSpeedKmh = avgSpeedKmh,
    maxSpeedKmh = maxSpeedKmh,
    fuelLitres = fuelUsedLitres,
    track = track,
)
