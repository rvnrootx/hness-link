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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ble.BlePermissions
import com.hnesslink.ui.theme.HnessColors
import java.util.Locale

/** RoadSync-style main menu: weather strip, then the big menu tiles. */
@Composable
fun MenuScreen(vm: HnessViewModel) {
    val context = LocalContext.current
    val state by vm.mainState.collectAsStateWithLifecycle()

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        vm.refreshWeather()
    }

    LaunchedEffect(Unit) {
        if (state.hasLocation && state.weather.current == null) vm.refreshWeather()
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
                .padding(horizontal = 22.dp, vertical = 14.dp),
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
                    fontSize = 16.sp,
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
                    fontSize = 13.sp,
                    color = HnessColors.TextSecondary,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RsMenuTile(
                label = stringResource(R.string.rs_navigation),
                iconRes = R.drawable.ic_nav_arrow,
                iconTint = HnessColors.Mint,
                outlined = true,
                onClick = { vm.navigate(Route(AppScreen.NAVIGATION)) },
            )
            RsMenuTile(
                label = stringResource(R.string.rs_call),
                iconRes = R.drawable.ic_call,
                iconTint = HnessColors.Purple,
                onClick = { vm.navigate(Route(AppScreen.CALL)) },
            )
            RsMenuTile(
                label = stringResource(R.string.rs_message),
                iconRes = R.drawable.ic_message,
                iconTint = HnessColors.Blue,
                onClick = { vm.navigate(Route(AppScreen.MESSAGE)) },
            )
            RsMenuTile(
                label = stringResource(R.string.rs_music),
                iconRes = R.drawable.ic_music_note,
                iconTint = HnessColors.Orange,
                onClick = { vm.navigate(Route(AppScreen.MUSIC)) },
            )
            RsMenuTile(
                label = stringResource(R.string.rs_volume),
                iconRes = R.drawable.ic_volume,
                iconTint = HnessColors.TextPrimary,
                onClick = { vm.navigate(Route(AppScreen.VOLUME)) },
            )
            RsMenuTile(
                label = stringResource(R.string.rs_trip_history),
                iconRes = R.drawable.ic_history,
                iconTint = HnessColors.Mint,
                onClick = { vm.navigate(Route(AppScreen.RIDES)) },
            )
            RsMenuTile(
                label = stringResource(R.string.rs_settings),
                iconRes = R.drawable.ic_settings,
                iconTint = HnessColors.TextSecondary,
                onClick = { vm.navigate(Route(AppScreen.SETTINGS)) },
            )
        }
    }
}
