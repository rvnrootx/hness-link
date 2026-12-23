package com.hnesslink.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ble.BlePermissions
import com.hnesslink.ui.theme.HnessColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class HomeTile(
    val labelRes: Int,
    val iconRes: Int,
    val screen: AppScreen,
)

// Same order as HnessViewModel.MENU_TILES so the bike keys cycle in this order.
private val HOME_TILES = listOf(
    HomeTile(R.string.home_maps, R.drawable.ic_nav_arrow, AppScreen.NAVIGATION),
    HomeTile(R.string.home_calls, R.drawable.ic_call, AppScreen.CALL),
    HomeTile(R.string.rs_message, R.drawable.ic_message, AppScreen.MESSAGE),
    HomeTile(R.string.rs_music, R.drawable.ic_music_note, AppScreen.MUSIC),
    HomeTile(R.string.rs_volume, R.drawable.ic_volume, AppScreen.VOLUME),
    HomeTile(R.string.rs_trip_history, R.drawable.ic_history, AppScreen.RIDES),
    HomeTile(R.string.rs_settings, R.drawable.ic_settings, AppScreen.SETTINGS),
    HomeTile(R.string.rs_assistant, R.drawable.ic_mic, AppScreen.ASSISTANT),
)

/** HnessLink home: large clock, bike state, Maps/Calls/Music cards and the other tools. */
@Composable
fun MenuScreen(vm: HnessViewModel) {
    val context = LocalContext.current
    val state by vm.mainState.collectAsStateWithLifecycle()
    val live by vm.liveMapState.collectAsStateWithLifecycle()
    val selected by vm.menuSelection.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val configuration = LocalConfiguration.current
    val compact = configuration.screenHeightDp < 480
    val narrow = configuration.screenWidthDp < 380

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        vm.refreshSystemState()
        vm.refreshWeather()
    }

    LaunchedEffect(Unit) {
        if (state.hasLocation && state.weather.current == null) vm.refreshWeather()
    }

    LaunchedEffect(selected) {
        try {
            listState.animateScrollToItem(selected.coerceIn(0, HOME_TILES.size - 1))
        } catch (_: Exception) {
            // Ignore scroll errors on a short screen.
        }
    }

    val weather = state.weather.current
    val weatherText = if (weather != null) {
        String.format(Locale.US, "%.0f°C %s", weather.temperatureC, weather.condition)
    } else {
        stringResource(R.string.rs_tap_for_weather)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HnessColors.Background)
            .statusBarsPadding(),
    ) {
        if (state.showDisconnectedBanner) {
            DisconnectedBanner(onReconnect = { vm.navigate(Route(AppScreen.CONNECTION)) })
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = if (compact) 4.dp else 10.dp,
                    bottom = if (compact) 4.dp else 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HomeClock(compact = compact, modifier = Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                val pillShape = RoundedCornerShape(24.dp)
                Row(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(HnessColors.Surface)
                        .border(1.dp, HnessColors.Outline, pillShape)
                        .clickable { vm.navigate(Route(AppScreen.CONNECTION)) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                if (state.connected) HnessColors.Connected else HnessColors.Disconnected,
                            ),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (state.connected) R.string.rs_bike_connected else R.string.rs_bike_disconnected,
                        ),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = HnessColors.TextPrimary,
                        maxLines = 1,
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            if (BlePermissions.hasLocation(context)) {
                                vm.refreshWeather()
                            } else {
                                locationLauncher.launch(BlePermissions.locationRequestable())
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = weatherText,
                        fontSize = 14.sp,
                        color = HnessColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 6.dp,
                bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
        ) {
            itemsIndexed(HOME_TILES) { index, tile ->
                val isSelected = index == selected
                val onClick = {
                    vm.selectMenuTile(index)
                    if (tile.screen == AppScreen.ASSISTANT) {
                        vm.openGoogleAssistant()
                    } else {
                        vm.navigate(Route(tile.screen))
                    }
                }
                when (tile.screen) {
                    AppScreen.NAVIGATION -> {
                        val nav = state.navigationInfo
                        val detail = when {
                            nav == null && live.hasFix -> String.format(
                                Locale.US,
                                "%.0f km/h · %s",
                                live.speedKmh,
                                compassLabel(live.headingDeg),
                            )
                            nav == null -> stringResource(R.string.home_maps_hint)
                            nav.voiceOnly -> stringResource(R.string.nav_voice_only)
                            nav.distance.isNotBlank() -> "${nav.instruction} · ${nav.distance}"
                            else -> nav.instruction
                        }
                        HnFeatureCard(
                            label = stringResource(tile.labelRes),
                            detail = detail,
                            iconRes = tile.iconRes,
                            selected = isSelected,
                            onClick = onClick,
                            height = if (compact) 106 else 136,
                            trailing = {
                                Box(
                                    modifier = Modifier
                                        .width(if (compact) 84.dp else if (narrow) 88.dp else 112.dp)
                                        .height(if (compact) 60.dp else if (narrow) 68.dp else 88.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(HnessColors.SurfaceVariant),
                                ) {
                                    LiveMapPreview(vm, Modifier.fillMaxSize(), mini = true)
                                }
                            },
                        )
                    }

                    AppScreen.CALL -> {
                        val firstCall = state.recentCalls.firstOrNull()
                        val detail = if (firstCall != null) {
                            "${firstCall.name} · ${Formatters.shortTime(firstCall.timeMs)}"
                        } else {
                            stringResource(R.string.home_calls_hint)
                        }
                        HnFeatureCard(
                            label = stringResource(tile.labelRes),
                            detail = detail,
                            iconRes = tile.iconRes,
                            selected = isSelected,
                            onClick = onClick,
                            height = if (compact) 106 else 136,
                        )
                    }

                    AppScreen.MUSIC -> {
                        val title = state.music.title
                        val detail = if (title != null) {
                            listOfNotNull(title, state.music.artist).joinToString(" · ")
                        } else {
                            stringResource(R.string.music_no_music)
                        }
                        HnFeatureCard(
                            label = stringResource(tile.labelRes),
                            detail = detail,
                            iconRes = tile.iconRes,
                            selected = isSelected,
                            onClick = onClick,
                            height = if (compact) 106 else 136,
                        )
                    }

                    else -> {
                        HnListRow(
                            title = stringResource(tile.labelRes),
                            iconRes = tile.iconRes,
                            selected = isSelected,
                            onClick = onClick,
                        )
                    }
                }
            }
        }
    }
}

/** Large clock with its own state so only this header redraws when the minute changes. */
@Composable
private fun HomeClock(compact: Boolean, modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateFormat = remember { SimpleDateFormat("EEE, d MMM", Locale.getDefault()) }

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(10_000)
        }
    }

    Column(modifier = modifier) {
        Text(
            text = timeFormat.format(Date(now)),
            fontSize = if (compact) 36.sp else 52.sp,
            lineHeight = if (compact) 40.sp else 56.sp,
            fontWeight = FontWeight.Bold,
            color = HnessColors.TextPrimary,
            maxLines = 1,
        )
        Text(
            text = dateFormat.format(Date(now)),
            fontSize = if (compact) 14.sp else 15.sp,
            color = HnessColors.TextSecondary,
            maxLines = 1,
        )
    }
}
