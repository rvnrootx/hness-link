package com.hnesslink.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hnesslink.R
import com.hnesslink.crash.CrashPhase
import com.hnesslink.crash.SosSender
import com.hnesslink.data.FavoritePlace
import com.hnesslink.data.RecentDestination
import com.hnesslink.model.Dtc
import com.hnesslink.obd.ObdState
import com.hnesslink.ride.RideStatsManager
import com.hnesslink.ui.theme.HnessColors
import java.util.Locale

// ---------------------------------------------------------------------------
// 1. Navigation
// ---------------------------------------------------------------------------

@Composable
fun NavCard(vm: HnessViewModel, state: MainUiState) {
    val context = LocalContext.current
    val info = state.navigationInfo

    HnessCard {
        CardHeader(
            title = stringResource(R.string.card_nav),
            iconRes = R.drawable.ic_turn_straight,
        )

        if (info != null) {
            NavigatingContent(vm, state, info)
        } else {
            if (!state.notificationAccess) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.nav_allow_notification),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        try {
                            context.startActivity(
                                android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                            )
                        } catch (_: Exception) {
                            // This phone has no notification access settings screen.
                        }
                    }) {
                        Text(stringResource(R.string.nav_allow_notification))
                    }
                }
            }

            Button(
                onClick = vm::startNavigationApp,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = HnessColors.Red,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(
                    text = stringResource(R.string.nav_start),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                )
            }

            val places = state.favorites.places.filter { it.name.isNotBlank() || it.address.isNotBlank() }
            if (places.isNotEmpty()) {
                SectionLabel(stringResource(R.string.nav_favorites))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    places.forEach { place ->
                        ChipButton(text = place.name.ifBlank { place.address }) {
                            vm.startNavigationTo(place)
                        }
                    }
                }
            }

            if (state.favorites.recent.isNotEmpty()) {
                SectionLabel(stringResource(R.string.nav_recent))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.favorites.recent.forEach { destination ->
                        ChipButton(text = destination.name.ifBlank { destination.address }) {
                            vm.startNavigationTo(destination)
                        }
                    }
                }
            }

            SectionLabel(stringResource(R.string.nav_nearby))
            val nearby = listOf(
                Triple("⛽", R.string.nav_search_gas, "gas station"),
                Triple("🅿️", R.string.nav_search_parking, "parking"),
                Triple("🏪", R.string.nav_search_store, "store"),
                Triple("🏦", R.string.nav_search_atm, "atm"),
                Triple("🔧", R.string.nav_search_repair, "repair shop"),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                nearby.forEach { (emoji, labelRes, query) ->
                    ChipButton(text = "$emoji ${stringResource(labelRes)}") {
                        vm.searchNearby(query)
                    }
                }
            }
        }
    }
}

@Composable
private fun NavigatingContent(vm: HnessViewModel, state: MainUiState, info: com.hnesslink.nav.NavigationInfo) {
    val context = LocalContext.current
    val turn = turnTypeFor(info.instruction)
    val distanceM = distanceMetersFrom(info.distance)
    val near = distanceM != null && distanceM <= state.settings.turnThresholdM
    val etaParts = ArrayList<String>()
    if (info.eta.isNotBlank()) etaParts.add(context.getString(R.string.nav_eta, info.eta))
    if (info.tripSummary.isNotBlank()) etaParts.add(info.tripSummary)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(turnIcon(turn)),
            contentDescription = null,
            tint = if (near) HnessColors.Red else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(64.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            val title = when {
                info.instruction.isNotBlank() -> info.instruction
                info.voiceOnly -> stringResource(R.string.nav_voice_only)
                else -> info.source
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (info.distance.isNotBlank()) {
                Text(
                    text = info.distance,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (etaParts.isNotEmpty()) {
                Text(
                    text = etaParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val obdSpeed = state.obd.snapshot.speedKmh
        if (obdSpeed != null) {
            Text(
                text = String.format(Locale.US, "%.0f km/h", obdSpeed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    TextButton(
        onClick = vm::cancelNavigation,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(R.string.nav_cancel),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun turnIcon(turn: TurnType): Int = when (turn) {
    TurnType.LEFT -> R.drawable.ic_turn_left
    TurnType.RIGHT -> R.drawable.ic_turn_right
    TurnType.UTURN -> R.drawable.ic_turn_uturn
    TurnType.ROUNDABOUT -> R.drawable.ic_turn_roundabout
    TurnType.STRAIGHT -> R.drawable.ic_turn_straight
}

// ---------------------------------------------------------------------------
// 2. Music
// ---------------------------------------------------------------------------

@Composable
fun MusicCard(vm: HnessViewModel, state: MainUiState) {
    val music = state.music
    HnessCard {
        CardHeader(
            title = stringResource(R.string.card_music),
            iconRes = R.drawable.ic_music_note,
        )
        if (music.activePackage == null && music.title == null) {
            Text(
                text = stringResource(R.string.music_no_music),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = vm::openMusicApp,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(stringResource(R.string.music_open_app))
            }
        } else {
            SectionLabel(stringResource(R.string.music_now_playing))
            Text(
                text = music.title ?: stringResource(R.string.music_no_music),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = music.artist ?: stringResource(R.string.music_unknown_artist),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = vm::previousTrack,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_prev),
                        contentDescription = stringResource(R.string.music_previous),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(32.dp),
                    )
                }
                Spacer(Modifier.width(16.dp))
                FilledIconButton(
                    onClick = vm::togglePlayPause,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = HnessColors.Red,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.size(64.dp),
                ) {
                    if (music.playing) {
                        Icon(
                            painter = painterResource(R.drawable.ic_pause),
                            contentDescription = stringResource(R.string.music_pause),
                            modifier = Modifier.size(32.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.music_play),
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                IconButton(
                    onClick = vm::nextTrack,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_next),
                        contentDescription = stringResource(R.string.music_next),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 3. Weather
// ---------------------------------------------------------------------------

@Composable
fun WeatherCard(vm: HnessViewModel, state: MainUiState, onRequestLocation: () -> Unit) {
    val weather = state.weather
    HnessCard {
        CardHeader(title = stringResource(R.string.card_weather))
        val current = weather.current
        if (current != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = weatherEmoji(current.weatherCode),
                    fontSize = 40.sp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = Formatters.tempF(current.temperatureC),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = current.condition,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = stringResource(R.string.weather_wind, Formatters.windMph(current.windKmh)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val hourly = current.hourlyTempsC
            val hourNow = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
            if (hourly.size > hourNow + 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    listOf(1, 2, 5).forEach { offset ->
                        val index = hourNow + offset
                        if (index < hourly.size) {
                            Text(
                                text = stringResource(
                                    R.string.weather_hour,
                                    offset,
                                    Formatters.tempF(hourly[index]),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            weather.destination?.let { destination ->
                Text(
                    text = stringResource(
                        R.string.weather_dest,
                        Formatters.tempF(destination.temperatureC),
                        destination.condition,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Text(
                text = weather.message ?: stringResource(R.string.weather_no_data),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!state.hasLocation) {
            OutlinedButton(
                onClick = onRequestLocation,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.weather_allow_location))
            }
        } else {
            TextButton(
                onClick = vm::refreshWeather,
                enabled = !weather.loading,
            ) {
                Text(stringResource(R.string.weather_refresh))
            }
        }
    }
}

private fun weatherEmoji(code: Int): String = when (code) {
    0 -> "☀️"
    1, 2 -> "⛅"
    3 -> "☁️"
    45, 48 -> "🌫️"
    51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> "🌧️"
    71, 73, 75, 77, 85, 86 -> "❄️"
    95, 96, 99 -> "⛈️"
    else -> "🌤️"
}

// ---------------------------------------------------------------------------
// 4. Calls and Messages
// ---------------------------------------------------------------------------

@Composable
fun CommCard(vm: HnessViewModel, state: MainUiState, onRequestPermissions: () -> Unit) {
    var replyStatus by remember { mutableStateOf<String?>(null) }
    val sentText = stringResource(R.string.comm_sent)
    val failedText = stringResource(R.string.comm_sms_failed)

    HnessCard {
        CardHeader(title = stringResource(R.string.card_comm))

        if (!state.hasCallLogPermission || !state.hasReadSmsPermission) {
            OutlinedButton(
                onClick = onRequestPermissions,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.comm_allow_access))
            }
        }

        state.assist.activeCall?.let { call ->
            Surface(
                color = HnessColors.Red.copy(alpha = 0.15f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.comm_call) + ": " + call.caller,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        state.assist.activeMessage?.let { message ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${message.sender}: ${message.text}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }

        SectionLabel(stringResource(R.string.comm_recent_calls))
        if (state.recentCalls.isEmpty()) {
            Text(
                text = stringResource(R.string.comm_no_calls),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.recentCalls.forEach { call ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { vm.callNumber(call.number) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = stringResource(R.string.comm_redial),
                        tint = if (call.missed) HnessColors.Disconnected else HnessColors.Connected,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = call.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = Formatters.shortTime(call.timeMs),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = stringResource(R.string.comm_redial),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        SectionLabel(stringResource(R.string.comm_messages))
        if (state.unreadMessages.isEmpty()) {
            Text(
                text = stringResource(R.string.comm_no_messages),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.unreadMessages.forEach { message ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            vm.speak("Message from ${message.sender}. ${message.body}")
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Email,
                        contentDescription = stringResource(R.string.comm_listen),
                        tint = HnessColors.Red,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = message.sender,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = message.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        SectionLabel(stringResource(R.string.comm_quick_reply))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.favorites.quickReplies.filter { it.isNotBlank() }.forEach { reply ->
                ChipButton(text = reply) {
                    val address = state.assist.activeMessage?.sender
                        ?: state.unreadMessages.firstOrNull()?.address
                        ?: ""
                    val sent = vm.sendQuickReply(address, reply)
                    replyStatus = if (sent) sentText else failedText
                }
            }
        }
        replyStatus?.let { status ->
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.comm_read_messages),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = state.settings.speakMessages,
                onCheckedChange = vm::setSpeakMessages,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.comm_read_caller),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = state.settings.speakCalls,
                onCheckedChange = vm::setSpeakCalls,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 5. Ride stats
// ---------------------------------------------------------------------------

@Composable
fun RideStatsCard(vm: HnessViewModel, state: MainUiState, onRequestLocation: () -> Unit) {
    HnessCard {
        CardHeader(
            title = stringResource(R.string.card_ride),
            iconRes = R.drawable.ic_speed,
        )
        val live = state.ride.live
        if (live != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                StatItem(
                    value = "${Formatters.miles(live.distanceMeters)} ${stringResource(R.string.ride_unit_mi)}",
                    label = stringResource(R.string.ride_distance),
                )
                StatItem(
                    value = Formatters.durationHms(live.durationMs),
                    label = stringResource(R.string.ride_duration),
                )
                StatItem(
                    value = "${Formatters.mph(live.avgSpeedKmh)} ${stringResource(R.string.ride_unit_mph)}",
                    label = stringResource(R.string.ride_avg),
                )
                StatItem(
                    value = "${Formatters.litres(live.fuelLitres)} ${stringResource(R.string.ride_unit_l)}",
                    label = stringResource(R.string.ride_fuel),
                )
            }
            if (!state.ride.gpsActive && state.hasLocation) {
                Text(
                    text = stringResource(R.string.ride_waiting_gps),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!state.hasLocation) {
                OutlinedButton(
                    onClick = onRequestLocation,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.weather_allow_location))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { vm.navigate(Route(AppScreen.RIDES)) }) {
                    Text(
                        text = stringResource(R.string.topbar_rides),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = vm::endRide) {
                    Text(
                        text = stringResource(R.string.ride_end),
                        color = HnessColors.Red,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.ride_no_ride),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.navigate(Route(AppScreen.RIDES)) }) {
                    Text(
                        text = stringResource(R.string.topbar_rides),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatItem(value: String, label: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = valueColor,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------
// 6. OBD (collapsed by default)
// ---------------------------------------------------------------------------

@Composable
fun ObdCard(vm: HnessViewModel, state: MainUiState) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showDtcDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    val obd = state.obd
    val allDtcs = obd.storedDtcs + obd.pendingDtcs

    HnessCard(
        modifier = Modifier.animateContentSize(),
        onClick = { expanded = !expanded },
    ) {
        CardHeader(
            title = stringResource(R.string.card_obd),
            iconRes = R.drawable.ic_engine,
            trailing = {
                if (allDtcs.isNotEmpty()) {
                    Surface(
                        color = HnessColors.Red,
                        contentColor = Color.White,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = allDtcs.size.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.obd_expand),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(connected = obd.connected)
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (obd.connected) {
                    obd.deviceName ?: stringResource(R.string.conn_connected)
                } else {
                    stringResource(R.string.obd_not_connected)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (expanded) {
            ObdLiveGrid(obd)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (obd.connected) {
                    OutlinedButton(
                        onClick = vm::disconnectObd,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.obd_disconnect))
                    }
                } else if (state.settings.obdDeviceAddress.isBlank()) {
                    OutlinedButton(
                        onClick = { vm.navigate(Route(AppScreen.SETTINGS)) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.obd_no_device))
                    }
                } else {
                    Button(
                        onClick = { vm.connectObd(state.settings.obdDeviceAddress) },
                        enabled = !obd.connecting,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            stringResource(
                                if (obd.connecting) R.string.obd_connecting else R.string.obd_connect,
                            ),
                        )
                    }
                }
            }
            Button(
                onClick = vm::scanDtcs,
                enabled = obd.connected && !obd.busy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(
                    stringResource(if (obd.busy) R.string.obd_scanning else R.string.obd_scan_dtc),
                )
            }
            if (allDtcs.isNotEmpty()) {
                Surface(
                    onClick = { showDtcDialog = true },
                    color = HnessColors.Red.copy(alpha = 0.18f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (allDtcs.size == 1) {
                            stringResource(R.string.obd_one_dtc)
                        } else {
                            stringResource(R.string.obd_dtcs_found, allDtcs.size)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = HnessColors.Red,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }
                OutlinedButton(
                    onClick = { showClearDialog = true },
                    enabled = obd.connected && !obd.busy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.obd_clear_dtc))
                }
            } else if (obd.dtcScanDone) {
                Text(
                    text = stringResource(R.string.obd_no_dtcs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showDtcDialog) {
        AlertDialog(
            onDismissRequest = { showDtcDialog = false },
            title = { Text(stringResource(R.string.obd_dtc_list)) },
            text = {
                Column(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (obd.storedDtcs.isNotEmpty()) {
                        SectionLabel(stringResource(R.string.obd_stored))
                        obd.storedDtcs.forEach { DtcLine(it) }
                    }
                    if (obd.pendingDtcs.isNotEmpty()) {
                        SectionLabel(stringResource(R.string.obd_pending))
                        obd.pendingDtcs.forEach { DtcLine(it) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDtcDialog = false }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.obd_clear_title)) },
            text = { Text(stringResource(R.string.obd_clear_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearDialog = false
                    vm.clearDtcs()
                }) {
                    Text(stringResource(R.string.obd_clear_dtc))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun ObdLiveGrid(obd: ObdState) {
    val snapshot = obd.snapshot
    val cells = listOf(
        stringResource(R.string.obd_rpm) to (
            snapshot.rpm?.let { String.format(Locale.US, "%.0f", it) } ?: "--"
            ),
        stringResource(R.string.obd_speed) to (
            snapshot.speedKmh?.let { String.format(Locale.US, "%.0f km/h", it) } ?: "--"
            ),
        stringResource(R.string.obd_voltage) to (
            snapshot.voltage?.let { String.format(Locale.US, "%.1f V", it) } ?: "--"
            ),
        stringResource(R.string.obd_coolant) to (
            snapshot.coolantC?.let { String.format(Locale.US, "%.0f °C", it) } ?: "--"
            ),
        stringResource(R.string.obd_fuel) to (
            snapshot.fuelPercent?.let { String.format(Locale.US, "%.0f %%", it) } ?: "--"
            ),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        cells.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                row.forEach { (label, value) ->
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = value,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DtcLine(dtc: Dtc) {
    Column {
        Text(
            text = dtc.code,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = dtc.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------------------
// 7. Safety
// ---------------------------------------------------------------------------

@Composable
fun SafetyCard(vm: HnessViewModel, state: MainUiState) {
    var editContact by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val crash = state.crash
    val contact = state.settings.emergencyContact

    HnessCard {
        CardHeader(
            title = stringResource(R.string.card_safety),
            iconRes = R.drawable.ic_shield,
        )
        val crashStatus = when {
            crash.phase == CrashPhase.COUNTDOWN -> stringResource(R.string.safety_status_countdown)
            crash.monitoring -> stringResource(R.string.safety_status_monitoring)
            else -> stringResource(R.string.safety_status_idle)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.safety_crash),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = crashStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.settings.crashDetectionEnabled,
                onCheckedChange = vm::setCrashDetection,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { editContact = contact },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.safety_contact),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = contact.ifBlank { stringResource(R.string.safety_contact_none) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = stringResource(R.string.common_edit),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }

        OutlinedButton(
            onClick = {
                if (!SosSender.isValidPhoneNumber(state.settings.emergencyContact)) {
                    status = null
                    editContact = state.settings.emergencyContact
                } else {
                    vm.testSos()
                }
            },
            enabled = crash.phase != CrashPhase.COUNTDOWN,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(stringResource(R.string.safety_test))
        }
        status?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    editContact?.let { current ->
        var text by remember(current) { mutableStateOf(current) }
        AlertDialog(
            onDismissRequest = { editContact = null },
            title = { Text(stringResource(R.string.safety_edit_contact)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.safety_phone_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.setEmergencyContact(text)
                        editContact = null
                    },
                    enabled = text.isBlank() || SosSender.isValidPhoneNumber(text),
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editContact = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 8. Service reminders
// ---------------------------------------------------------------------------

private data class ServiceItem(
    val id: String,
    val label: String,
    val intervalKm: Int,
    val doneKm: Float,
    val remainingKm: Float,
)

@Composable
fun ServiceCard(vm: HnessViewModel, state: MainUiState) {
    var showHistory by remember { mutableStateOf(false) }
    val rideSettings = state.ride.settings
    val totalKm = state.ride.totalKm
    val items = remember(rideSettings, totalKm) {
        listOf(
            ServiceItem(
                RideStatsManager.REMINDER_OIL,
                "oil",
                rideSettings.oilIntervalKm,
                rideSettings.oilDoneKm,
                rideSettings.oilDoneKm + rideSettings.oilIntervalKm - totalKm,
            ),
            ServiceItem(
                RideStatsManager.REMINDER_CHAIN,
                "chain",
                rideSettings.chainIntervalKm,
                rideSettings.chainDoneKm,
                rideSettings.chainDoneKm + rideSettings.chainIntervalKm - totalKm,
            ),
            ServiceItem(
                RideStatsManager.REMINDER_BRAKES,
                "brakes",
                rideSettings.brakesIntervalKm,
                rideSettings.brakesDoneKm,
                rideSettings.brakesDoneKm + rideSettings.brakesIntervalKm - totalKm,
            ),
        )
    }
    val next = items.minByOrNull { it.remainingKm }

    HnessCard {
        CardHeader(
            title = stringResource(R.string.card_service),
            iconRes = R.drawable.ic_wrench,
        )
        if (next == null) {
            Text(
                text = stringResource(R.string.service_nodata),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val estDate = remember(state.trips, next) {
                val earliest = state.trips.minOfOrNull { it.startedAt } ?: return@remember null
                val days = ((System.currentTimeMillis() - earliest) / 86_400_000.0).coerceAtLeast(1.0)
                val kmPerDay = state.trips.sumOf { it.distanceMeters.toDouble() } / 1000.0 / days
                if (kmPerDay < 1.0 || next.remainingKm <= 0f) null
                else Formatters.shortDate(
                    System.currentTimeMillis() + (next.remainingKm / kmPerDay * 86_400_000.0).toLong(),
                )
            }
            val overdue = next.remainingKm <= 0f
            val dueSoon = next.remainingKm <= 500f
            val nextLabel = serviceLabel(next.id)
            Text(
                text = nextLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = if (overdue) {
                    stringResource(
                        R.string.service_overdue,
                        nextLabel,
                        Formatters.milesNoDecimal(-next.remainingKm * 1000f),
                    )
                } else {
                    stringResource(
                        R.string.service_remaining,
                        nextLabel,
                        Formatters.milesNoDecimal(next.remainingKm * 1000f),
                    )
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (dueSoon) HnessColors.Red else MaterialTheme.colorScheme.onSurface,
            )
            if (estDate != null) {
                Text(
                    text = stringResource(R.string.service_est, estDate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val soon = items.filter { it.remainingKm <= 500f }
            if (soon.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    soon.forEach { item ->
                        Text(
                            text = "${serviceLabel(item.id)} · ${stringResource(R.string.service_due_soon)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = HnessColors.Red,
                        )
                    }
                }
            }
        }
        TextButton(onClick = { showHistory = true }) {
            Text(stringResource(R.string.service_view_history))
        }
    }

    if (showHistory) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text(stringResource(R.string.service_history_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items.forEach { item ->
                        Column {
                            val itemLabel = serviceLabel(item.id)
                            Text(
                                text = itemLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(
                                    R.string.service_interval,
                                    Formatters.milesNoDecimal(item.intervalKm * 1000f),
                                ) + " · " + stringResource(
                                    R.string.service_at,
                                    Formatters.milesNoDecimal(item.doneKm * 1000f),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (item.remainingKm <= 0f) {
                                    stringResource(
                                        R.string.service_overdue,
                                        itemLabel,
                                        Formatters.milesNoDecimal(-item.remainingKm * 1000f),
                                    )
                                } else {
                                    stringResource(
                                        R.string.service_remaining,
                                        itemLabel,
                                        Formatters.milesNoDecimal(item.remainingKm * 1000f),
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (item.remainingKm <= 500f) {
                                    HnessColors.Red
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            if (item.remainingKm <= 500f) {
                                TextButton(onClick = { vm.markReminderDone(item.id) }) {
                                    Text(stringResource(R.string.service_mark_done))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistory = false }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }
}

@Composable
private fun serviceLabel(id: String): String = stringResource(
    when (id) {
        RideStatsManager.REMINDER_OIL -> R.string.service_oil
        RideStatsManager.REMINDER_CHAIN -> R.string.service_chain
        else -> R.string.service_brakes
    },
)

// ---------------------------------------------------------------------------
// Shared bits
// ---------------------------------------------------------------------------

@Composable
private fun ChipButton(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
