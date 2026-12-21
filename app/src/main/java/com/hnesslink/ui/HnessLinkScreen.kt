package com.hnesslink.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.HnessLinkApp
import com.hnesslink.MapApp
import com.hnesslink.Protocol
import com.hnesslink.ble.BikeConnectionState
import com.hnesslink.ble.BlePermissions
import com.hnesslink.ble.ConnectionPhase
import com.hnesslink.ble.DebugFormat
import com.hnesslink.ble.DebugLogEntry
import com.hnesslink.ble.LogDirection
import com.hnesslink.assist.AssistState
import com.hnesslink.crash.CrashPhase
import com.hnesslink.export.FuelEconomyCalculator
import com.hnesslink.export.GpxExporter
import com.hnesslink.model.Weather
import com.hnesslink.ride.ReminderSettings
import com.hnesslink.ride.Trip
import com.hnesslink.weather.WeatherState
import com.hnesslink.ride.RideStatsManager
import com.hnesslink.ride.RideStatsState
import com.hnesslink.ride.formatDurationUi
import com.hnesslink.ride.formatTripDate
import com.hnesslink.ride.formatTripTime
import java.util.Locale

private val ConnectedGreen = Color(0xFF62D89B)
private val WaitingAmber = Color(0xFFFFC857)
private val IdleGray = Color(0xFF7F8C9A)
private val TxBlue = Color(0xFF7CC4FF)
private val RxGreen = Color(0xFF74D9A4)
private val ErrorRed = Color(0xFFFF7B7B)
private val InfoGray = Color(0xFF9AA7B5)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HnessLinkScreen() {
    val context = LocalContext.current
    val app = remember(context) { HnessLinkApp.from(context) }
    val manager = app.bikeBleManager
    val state by manager.state.collectAsStateWithLifecycle()
    val assistState by app.assistant.state.collectAsStateWithLifecycle()
    val rideState by app.rideStats.state.collectAsStateWithLifecycle()
    val batteryState by app.batteryGuard.state.collectAsStateWithLifecycle()
    val appSettings by app.settings.state.collectAsStateWithLifecycle()
    val weatherState by app.weatherService.state.collectAsStateWithLifecycle()
    val crashState by app.crashDetector.state.collectAsStateWithLifecycle()

    var debugVisible by rememberSaveable { mutableStateOf(false) }
    var pendingScan by rememberSaveable { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var notificationAccess by remember { mutableStateOf(notificationListenerEnabled(context)) }
    var hasLocation by remember { mutableStateOf(BlePermissions.hasLocation(context)) }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasLocation = BlePermissions.hasLocation(context)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationAccess = notificationListenerEnabled(context)
                hasLocation = BlePermissions.hasLocation(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        // Proceed even if notification permission was denied. startScan() checks
        // the Bluetooth permissions and reports a clear error if they are missing.
        if (pendingScan) {
            pendingScan = false
            manager.startScan()
        }
    }

    val requestScan: () -> Unit = {
        if (BlePermissions.hasBle(context)) {
            manager.startScan()
        } else {
            pendingScan = true
            permissionLauncher.launch(BlePermissions.requestable())
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "HnessLink",
                        fontWeight = FontWeight.Bold,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
                actions = {
                    Text(
                        text = "Debug log",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(4.dp))
                    Switch(
                        checked = debugVisible,
                        onCheckedChange = { debugVisible = it },
                    )
                    Spacer(Modifier.width(8.dp))
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (state.showDisconnectedBanner) {
                DisconnectedBanner(onRetry = requestScan)
            }

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.background,
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Ride") },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("OBD") },
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Safety") },
                )
            }

            if (selectedTab == 1) {
                ObdScreen(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            } else if (selectedTab == 2) {
                SafetyScreen(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!state.protocolConfigured) {
                    item(key = "protocol-warning") {
                        ProtocolWarningCard()
                    }
                }

                item(key = "connection") {
                    ConnectionCard(
                        state = state,
                        hasBlePermission = BlePermissions.hasBle(context),
                        onScan = requestScan,
                        onStop = manager::stopSession,
                    )
                }

                item(key = "weather") {
                    WeatherCard(
                        weatherState = weatherState,
                        hasLocation = hasLocation,
                        onRequestLocation = {
                            locationLauncher.launch(BlePermissions.locationRequestable())
                        },
                        onRefresh = { app.refreshWeather() },
                    )
                }

                item(key = "navigation") {
                    NavigationCard(
                        state = state,
                        hasNotificationAccess = notificationAccess,
                        onOpenNotificationAccess = {
                            try {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            } catch (_: Exception) {
                                // This phone has no notification access settings screen.
                            }
                        },
                        onBikeDisplayChange = manager::setNavigationDisplayEnabled,
                        mapApp = appSettings.mapApp,
                        onMapAppChange = { selected ->
                            app.settings.setMapApp(selected)
                            manager.clearNavigationInfo()
                        },
                    )
                }

                item(key = "assistant") {
                    CallsMessagesCard(
                        assistState = assistState,
                        hasNotificationAccess = notificationAccess,
                        speakMessages = appSettings.speakMessages,
                        speakCalls = appSettings.speakCalls,
                        onSpeakMessagesChange = app.settings::setSpeakMessages,
                        onSpeakCallsChange = app.settings::setSpeakCalls,
                    )
                }

                item(key = "ride") {
                    RideStatsCard(
                        state = rideState,
                        hasLocation = hasLocation,
                        batteryLevel = batteryState.levelPercent,
                        lowPower = batteryState.lowPower,
                        onRequestLocation = {
                            locationLauncher.launch(BlePermissions.locationRequestable())
                        },
                        onSaveSettings = app.rideStats::updateSettings,
                        onReminderDone = app.rideStats::markReminderDone,
                        onExportGpx = { trip ->
                            val result = GpxExporter.export(context, trip)
                            if (result != null) {
                                "Saved ${result.displayName} to ${result.location}"
                            } else {
                                "GPX export failed. Check the debug log."
                            }
                        },
                    )
                }

                if (debugVisible) {
                    item(key = "replay") {
                        ReplayCard(
                            state = state,
                            replayFrame = Protocol.REPLAY_FRAME,
                            onReplay = manager::replayFrame,
                        )
                    }
                    item(key = "log-header") {
                        LogHeader(
                            count = state.logs.size,
                            onClear = manager::clearLogs,
                        )
                    }
                    if (state.logs.isEmpty()) {
                        item(key = "log-empty") {
                            EmptyLogs()
                        }
                    } else {
                        items(items = state.logs.asReversed(), key = { it.id }) { entry ->
                            LogRow(entry)
                        }
                    }
                }

                item(key = "footer") {
                    Text(
                        text = "Experimental build. Media buttons, Google Maps and Organic Maps guidance, bike dash display, calls and messages, ride stats, service reminders, weather, OBD scan, crash SOS and battery guard. Test while parked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            }
        }
    }
    if (crashState.phase == CrashPhase.COUNTDOWN) {
        CrashCountdownOverlay(
            secondsLeft = crashState.countdownSeconds,
            heading = crashState.message ?: "Possible crash detected",
            onImOk = app.crashDetector::cancelCountdown,
        )
    }
    }
}

private fun notificationListenerEnabled(context: Context): Boolean =
    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

@Composable
private fun WeatherCard(
    weatherState: WeatherState,
    hasLocation: Boolean,
    onRequestLocation: () -> Unit,
    onRefresh: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Weather",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            val current = weatherState.current
            if (current != null) {
                Text(
                    text = "${String.format(Locale.US, "%.0f", current.temperatureC)} °C | ${current.condition}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "Wind ${String.format(Locale.US, "%.0f", current.windKmh)} km/h | " +
                        "Humidity ${current.humidityPercent}%" +
                        (current.maxTempC?.let { max ->
                            " | High ${String.format(Locale.US, "%.0f", max)}°"
                        } ?: "") +
                        (current.minTempC?.let { min ->
                            " Low ${String.format(Locale.US, "%.0f", min)}°"
                        } ?: "") +
                        (current.precipitationChancePercent?.let { chance ->
                            " | Rain chance $chance%"
                        } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (!weatherState.loading) {
                Text(
                    text = "No weather yet. Tap Refresh to load it for your location.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            weatherState.message?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!hasLocation) {
                Button(
                    onClick = onRequestLocation,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Allow location for weather")
                }
            } else {
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !weatherState.loading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (weatherState.loading) "Loading weather..." else "Refresh weather")
                }
            }
        }
    }
}

@Composable
private fun NavigationCard(
    state: BikeConnectionState,
    hasNotificationAccess: Boolean,
    onOpenNotificationAccess: () -> Unit,
    onBikeDisplayChange: (Boolean) -> Unit,
    mapApp: MapApp,
    onMapAppChange: (MapApp) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Navigation",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Reads the latest turn from the map app. The turn can also go to the bike dash as SAB live-screen frames (experimental).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = "Map app",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MapApp.entries.forEach { option ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onMapAppChange(option) },
                ) {
                    RadioButton(
                        selected = mapApp == option,
                        onClick = { onMapAppChange(option) },
                    )
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            if (!hasNotificationAccess) {
                Text(
                    text = "Notification access is off. HnessLink needs it to read navigation alerts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Button(
                    onClick = onOpenNotificationAccess,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Allow notification access")
                }
            } else {
                Text(
                    text = "Notification access is on.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ConnectedGreen,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Show turns on bike dash",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "The Hness CB350 LCD has no direction display. The bike accepts the frames but shows nothing. Keep this off. Use the phone screen and voice guidance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.navigationDisplayEnabled,
                    onCheckedChange = onBikeDisplayChange,
                )
            }

            val info = state.navigationInfo
            if (info != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (info.voiceOnly) {
                    Text(
                        text = "${info.source}: voice guidance only",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "${info.source} does not put the turn in its notification, so HnessLink cannot show or send the turn. Use the voice guidance in ${info.source}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val next = listOf(info.distance, info.instruction)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    if (next.isNotEmpty()) {
                        Text(
                            text = "Next: $next",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    Text(
                        text = info.instruction,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    val detail = listOf(info.distance, info.eta.ifBlank { info.tripSummary })
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    if (detail.isNotEmpty()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val status = when {
                        state.phase != ConnectionPhase.Connected -> "Bike is not connected."
                        !state.navigationDisplayEnabled -> "Shown on the phone screen only. The Hness LCD cannot show turns."
                        state.navigationScreenActive -> "The bike accepted the frame, but the Hness LCD has no direction display. Use the phone screen and voice guidance."
                        else -> "Phone screen only. The Hness LCD cannot show turns."
                    }
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val targets = when (mapApp) {
                    MapApp.GOOGLE_MAPS -> "Google Maps"
                    MapApp.ORGANIC_MAPS -> "Organic Maps"
                    MapApp.ANY -> "Google Maps or Organic Maps"
                }
                Text(
                    text = "Start navigation in $targets. The latest instruction will appear here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DisconnectedBanner(onRetry: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bike disconnected",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Automatic reconnect stopped after ${Protocol.MAX_RECONNECT_ATTEMPTS} attempts.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(
                onClick = onRetry,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Text(
                    text = "Scan again",
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun ProtocolWarningCard() {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Protocol not configured",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Set ADVERTISED_SERVICE_UUID, WRITE_CHARACTERISTIC_UUID and NOTIFY_CHARACTERISTIC_UUID in Protocol.kt, then rebuild.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "These values already match the Honda SAB bike layout. Rebuild after editing Protocol.kt.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ConnectionCard(
    state: BikeConnectionState,
    hasBlePermission: Boolean,
    onScan: () -> Unit,
    onStop: () -> Unit,
) {
    val accent = phaseColor(state.phase)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = phaseTitle(state.phase),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (state.isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = accent,
                    )
                }
            }

            Text(
                text = state.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val deviceLine = listOfNotNull(state.deviceName, state.deviceAddress).joinToString(" | ")
            if (deviceLine.isNotEmpty()) {
                InfoRow(label = "Bike", value = deviceLine)
            }

            if (state.phase == ConnectionPhase.Reconnecting) {
                val next = if (state.reconnectDelayMs > 0L) {
                    "next try in ${DebugFormat.delay(state.reconnectDelayMs)}"
                } else {
                    "searching now"
                }
                InfoRow(
                    label = "Reconnect",
                    value = "Attempt ${state.reconnectAttempt} of ${Protocol.MAX_RECONNECT_ATTEMPTS} | $next",
                )
            }

            if (state.phase == ConnectionPhase.Connected || state.phase == ConnectionPhase.Discovering) {
                val mtu = state.mtu
                val writeUuid = state.writeCharacteristicUuid
                val notifyUuid = state.notifyCharacteristicUuid
                if (mtu != null || writeUuid != null || notifyUuid != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    InfoRow(label = "MTU", value = mtu?.let { "$it bytes" } ?: "pending")
                    InfoRow(label = "Write", value = writeUuid ?: "pending", monospace = true)
                    InfoRow(label = "Notify", value = notifyUuid ?: "pending", monospace = true)
                }
            }

            Spacer(Modifier.height(2.dp))

            if (state.isActive) {
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.phase == ConnectionPhase.Connected) "Disconnect" else "Stop")
                }
            } else {
                Button(
                    onClick = onScan,
                    enabled = state.protocolConfigured,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.phase == ConnectionPhase.Disconnected) "Scan for bike again" else "Scan for bike")
                }
            }

            if (!hasBlePermission) {
                Text(
                    text = "Bluetooth permission is needed. The app asks when you tap Scan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            if (state.phase == ConnectionPhase.Connected && state.writeInProgress) {
                Text(
                    text = "Sending replay frame...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InfoRow(
    label: String,
    value: String,
    monospace: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(70.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ReplayCard(
    state: BikeConnectionState,
    replayFrame: ByteArray,
    onReplay: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Replay frame",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Debug tool. Sends Protocol.REPLAY_FRAME once to the write characteristic to prove the cluster accepts your bytes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val frameStatus = if (replayFrame.isEmpty()) {
                "No replay frame is set in Protocol.kt."
            } else {
                "Frame ready: ${replayFrame.size} bytes."
            }
            Text(
                text = frameStatus,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )

            Button(
                onClick = onReplay,
                enabled = state.canReplay,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.writeInProgress) "Sending frame..." else "Replay frame to bike")
            }

            val hint = when {
                state.phase != ConnectionPhase.Connected -> "Connect the bike to enable replay."
                !state.replayFrameReady -> "Set a replay frame in Protocol.kt to enable replay."
                state.writeInProgress -> "Waiting for the GATT write callback..."
                else -> "Ready. Sends one write to Data.ControlPoint."
            }
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LogHeader(
    count: Int,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Debug log",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "$count entries, newest first. Timestamps use phone local time.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = onClear,
            enabled = count > 0,
        ) {
            Text("Clear")
        }
    }
}

@Composable
private fun EmptyLogs() {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = "No log entries yet.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(14.dp),
        )
    }
}

@Composable
private fun LogRow(entry: DebugLogEntry) {
    val accent = when (entry.direction) {
        LogDirection.TX -> TxBlue
        LogDirection.RX -> RxGreen
        LogDirection.INFO -> InfoGray
        LogDirection.ERROR -> ErrorRed
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = DebugFormat.timestamp(entry.timestampMs),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = accent.copy(alpha = 0.16f),
                    contentColor = accent,
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Text(
                        text = entry.direction.name,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Text(
                text = entry.label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp),
            )

            entry.payload?.let { payload ->
                Text(
                    text = DebugFormat.hexDump(payload),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .horizontalScroll(rememberScrollState()),
                )
            }
        }
    }
}

@Composable
private fun CallsMessagesCard(
    assistState: AssistState,
    hasNotificationAccess: Boolean,
    speakMessages: Boolean,
    speakCalls: Boolean,
    onSpeakMessagesChange: (Boolean) -> Unit,
    onSpeakCallsChange: (Boolean) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Calls and messages",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Enter answers a call or opens a reply. Back rejects a call or dismisses a message. These buttons work even when speech is off.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Speak messages",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Read SMS and WhatsApp aloud. When off, the message still shows on screen so Enter and Back work.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = speakMessages,
                    onCheckedChange = onSpeakMessagesChange,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Speak incoming calls",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Read the caller name aloud. The phone still rings normally.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = speakCalls,
                    onCheckedChange = onSpeakCallsChange,
                )
            }
            if (!hasNotificationAccess) {
                Text(
                    text = "Notification access is off. Allow it in the navigation card above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Text(
                    text = "Notification access is on.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ConnectedGreen,
                )
            }
            assistState.activeCall?.let { call ->
                Text(
                    text = "Incoming call: ${call.caller}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "Enter = answer, Back = reject",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            assistState.activeMessage?.let { message ->
                Text(
                    text = "Message from ${message.sender}: ${message.text}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "Enter = reply, Back = dismiss",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RideStatsCard(
    state: RideStatsState,
    hasLocation: Boolean,
    batteryLevel: Int?,
    lowPower: Boolean,
    onRequestLocation: () -> Unit,
    onSaveSettings: (Float, Int, Int, Int) -> Unit,
    onReminderDone: (String) -> Unit,
    onExportGpx: (Trip) -> String,
) {
    val settings = state.settings
    var kmPerLitre by rememberSaveable { mutableStateOf(settings.kmPerLitre.toInt().toString()) }
    var oilKm by rememberSaveable { mutableStateOf(settings.oilIntervalKm.toString()) }
    var chainKm by rememberSaveable { mutableStateOf(settings.chainIntervalKm.toString()) }
    var brakesKm by rememberSaveable { mutableStateOf(settings.brakesIntervalKm.toString()) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var mapTrip by remember { mutableStateOf<Trip?>(null) }

    LaunchedEffect(settings) {
        kmPerLitre = settings.kmPerLitre.toInt().toString()
        oilKm = settings.oilIntervalKm.toString()
        chainKm = settings.chainIntervalKm.toString()
        brakesKm = settings.brakesIntervalKm.toString()
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Ride stats",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "A trip starts when the bike connects and stops when it disconnects. Trips stay on this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!hasLocation) {
                Text(
                    text = "Location permission is off. Ride stats cannot measure distance.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Button(
                    onClick = onRequestLocation,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Allow location for ride stats")
                }
            } else if (state.live != null) {
                val live = state.live
                Text(
                    text = if (state.gpsActive) "Ride in progress (GPS on)" else "Ride in progress (waiting for GPS)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                InfoRow(label = "Time", value = formatDurationUi(live.durationMs))
                InfoRow(label = "Distance", value = String.format(Locale.US, "%.2f km", live.distanceMeters / 1000f))
                InfoRow(
                    label = "Speed",
                    value = String.format(Locale.US, "avg %.0f, max %.0f km/h", live.avgSpeedKmh, live.maxSpeedKmh),
                )
                InfoRow(label = "Fuel", value = String.format(Locale.US, "%.2f L (est)", live.fuelLitres))
            } else {
                Text(
                    text = "No ride in progress. Connect the bike to start a trip.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = "Total ridden: ${String.format(Locale.US, "%.1f km", state.totalKm)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val lifetimeEconomy = FuelEconomyCalculator.lifetime(state.trips)
            Text(
                text = "Lifetime fuel economy: ${FuelEconomyCalculator.formatKmPerLitre(lifetimeEconomy)}" +
                    if (lifetimeEconomy != null) {
                        " (${FuelEconomyCalculator.formatLitresPer100Km(lifetimeEconomy)})"
                    } else {
                        ""
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val batteryText = when {
                batteryLevel == null -> "Battery: unknown"
                lowPower -> "Battery: $batteryLevel% | low power mode (reminders and warnings off)"
                else -> "Battery: $batteryLevel%"
            }
            Text(
                text = batteryText,
                style = MaterialTheme.typography.bodySmall,
                color = if (lowPower) ErrorRed else MaterialTheme.colorScheme.onSurfaceVariant,
            )

            state.dueReminders.forEach { reminder ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${reminder.label} due (${reminder.overdueKm.toInt()} km over ${reminder.intervalKm} km)",
                        style = MaterialTheme.typography.bodySmall,
                        color = ErrorRed,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onReminderDone(reminder.id) }) {
                        Text("Done")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = "Settings",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            OutlinedTextField(
                value = kmPerLitre,
                onValueChange = { kmPerLitre = it },
                label = { Text("Fuel economy (km/l)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = oilKm,
                onValueChange = { oilKm = it },
                label = { Text("Oil change interval (km)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = chainKm,
                onValueChange = { chainKm = it },
                label = { Text("Chain service interval (km)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = brakesKm,
                onValueChange = { brakesKm = it },
                label = { Text("Brake service interval (km)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val fuel = kmPerLitre.toFloatOrNull() ?: settings.kmPerLitre
                    onSaveSettings(
                        fuel,
                        oilKm.toIntOrNull() ?: settings.oilIntervalKm,
                        chainKm.toIntOrNull() ?: settings.chainIntervalKm,
                        brakesKm.toIntOrNull() ?: settings.brakesIntervalKm,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Save settings")
            }

            if (state.trips.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "Recent trips",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                state.trips.take(5).forEach { trip ->
                    Column {
                        Text(
                            text = "${formatTripDate(trip.startedAt)} | " +
                                "${String.format(Locale.US, "%.2f km", trip.distanceMeters / 1000f)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "${formatTripTime(trip.durationMs)} | avg " +
                                "${String.format(Locale.US, "%.0f", trip.avgSpeedKmh)} | max " +
                                "${String.format(Locale.US, "%.0f", trip.maxSpeedKmh)} km/h | " +
                                "${String.format(Locale.US, "%.2f", trip.fuelLitres)} L",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val rideEconomy = FuelEconomyCalculator.perRide(trip)
                        Text(
                            text = "Fuel economy: ${FuelEconomyCalculator.formatKmPerLitre(rideEconomy)} | " +
                                "${trip.track.size} track points",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { mapTrip = trip }) {
                                Text("View on map")
                            }
                            TextButton(onClick = { exportStatus = onExportGpx(trip) }) {
                                Text("Export GPX")
                            }
                        }
                    }
                }
                exportStatus?.let { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    mapTrip?.let { trip ->
        TripMapDialog(trip = trip, onClose = { mapTrip = null })
    }
}

private fun phaseTitle(phase: ConnectionPhase): String = when (phase) {
    ConnectionPhase.Idle -> "Not connected"
    ConnectionPhase.Scanning -> "Scanning for bike..."
    ConnectionPhase.Connecting -> "Connecting..."
    ConnectionPhase.Discovering -> "Setting up bike link..."
    ConnectionPhase.Connected -> "Connected"
    ConnectionPhase.Reconnecting -> "Reconnecting..."
    ConnectionPhase.Disconnected -> "Bike disconnected"
}

private fun phaseColor(phase: ConnectionPhase): Color = when (phase) {
    ConnectionPhase.Connected -> ConnectedGreen
    ConnectionPhase.Scanning,
    ConnectionPhase.Connecting,
    ConnectionPhase.Discovering,
    ConnectionPhase.Reconnecting,
    -> WaitingAmber

    ConnectionPhase.Disconnected -> ErrorRed
    ConnectionPhase.Idle -> IdleGray
}
