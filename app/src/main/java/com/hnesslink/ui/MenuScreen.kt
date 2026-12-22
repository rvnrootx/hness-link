package com.hnesslink.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ble.BlePermissions
import com.hnesslink.ui.theme.HnessColors
import java.util.Locale

private data class MenuTile(
    val labelRes: Int,
    val iconRes: Int,
    val tint: Color,
    val screen: AppScreen,
)

private val MENU_TILES = listOf(
    MenuTile(R.string.rs_navigation, R.drawable.ic_nav_arrow, HnessColors.Mint, AppScreen.NAVIGATION),
    MenuTile(R.string.rs_call, R.drawable.ic_call, HnessColors.Purple, AppScreen.CALL),
    MenuTile(R.string.rs_message, R.drawable.ic_message, HnessColors.Blue, AppScreen.MESSAGE),
    MenuTile(R.string.rs_music, R.drawable.ic_music_note, HnessColors.Orange, AppScreen.MUSIC),
    MenuTile(R.string.rs_volume, R.drawable.ic_volume, HnessColors.TextPrimary, AppScreen.VOLUME),
    MenuTile(R.string.rs_trip_history, R.drawable.ic_history, HnessColors.Mint, AppScreen.RIDES),
    MenuTile(R.string.rs_settings, R.drawable.ic_settings, HnessColors.TextSecondary, AppScreen.SETTINGS),
    MenuTile(R.string.rs_assistant, R.drawable.ic_mic, HnessColors.Yellow, AppScreen.ASSISTANT),
)

/** RoadSync-style main menu: weather strip, then the big menu tiles. */
@Composable
fun MenuScreen(vm: HnessViewModel) {
    val context = LocalContext.current
    val state by vm.mainState.collectAsStateWithLifecycle()
    val live by vm.liveMapState.collectAsStateWithLifecycle()
    val selected by vm.menuSelection.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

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
            listState.animateScrollToItem(selected)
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
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .clickable {
                        if (BlePermissions.hasLocation(context)) {
                            vm.refreshWeather()
                        } else {
                            locationLauncher.launch(BlePermissions.locationRequestable())
                        }
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(HnessColors.Yellow),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = weatherText,
                    fontSize = 18.sp,
                    color = HnessColors.TextPrimary,
                    maxLines = 1,
                )
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { vm.navigate(Route(AppScreen.CONNECTION)) }
                    .padding(8.dp),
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
                    color = HnessColors.TextSecondary,
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(MENU_TILES) { index, tile ->
                val onClick = {
                    vm.selectMenuTile(index)
                    if (tile.screen == AppScreen.ASSISTANT) {
                        vm.openGoogleAssistant()
                    } else {
                        vm.navigate(Route(tile.screen))
                    }
                }
                if (tile.screen == AppScreen.NAVIGATION) {
                    val nav = state.navigationInfo
                    val detail = when {
                        nav == null -> when {
                            live.hasFix -> String.format(
                                Locale.US,
                                "%.0f km/h · %s",
                                live.speedKmh,
                                compassLabel(live.headingDeg),
                            )
                            else -> stringResource(R.string.nav_waiting_gps)
                        }
                        nav.voiceOnly -> stringResource(R.string.nav_voice_only)
                        nav.distance.isNotBlank() -> "${nav.instruction} · ${nav.distance}"
                        else -> nav.instruction
                    }
                    RsNavMenuTile(
                        label = stringResource(tile.labelRes),
                        iconRes = tile.iconRes,
                        iconTint = tile.tint,
                        selected = index == selected,
                        detail = detail,
                        onClick = onClick,
                        mapContent = { LiveMapPreview(vm, Modifier.fillMaxSize(), mini = true) },
                    )
                } else {
                    RsMenuTile(
                        label = stringResource(tile.labelRes),
                        iconRes = tile.iconRes,
                        iconTint = tile.tint,
                        selected = index == selected,
                        onClick = onClick,
                    )
                }
            }
        }
    }
}
