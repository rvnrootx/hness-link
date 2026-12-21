package com.hnesslink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ui.theme.HnessColors
import java.util.Locale

/** RoadSync-style Rides screen: full-screen map, bottom ride sheet and Rides/Garage tabs. */
@Composable
fun RidesScreen(vm: HnessViewModel) {
    val context = LocalContext.current
    val main by vm.mainState.collectAsStateWithLifecycle()
    val state by vm.ridesState.collectAsStateWithLifecycle()
    val trips = state.trips
    var index by remember { mutableIntStateOf(0) }
    var showMore by remember { mutableStateOf(false) }
    var showGarage by remember { mutableStateOf(false) }

    val safeIndex = if (trips.isEmpty()) 0 else index.coerceIn(0, trips.size - 1)
    val summary = trips.getOrNull(safeIndex)
    val track = summary?.let { state.tracks[it.id] }.orEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HnessColors.BackgroundDeep),
    ) {
        if (summary != null && track.size >= 2) {
            androidx.compose.runtime.key(summary.id) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { buildRideMap(it, track, summary.id) },
                    onRelease = { it.onDetach() },
                )
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RsBackButton(onClick = vm::back)
            Spacer(Modifier.weight(1f))
            if (summary != null) {
                RsCircleButton(
                    onClick = { showMore = true },
                    contentDescription = stringResource(R.string.rs_ride_options),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more),
                        contentDescription = null,
                        tint = HnessColors.TextPrimary,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(Color(0xFF232423)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 44.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFF6A6B6A)),
                )
            }

            if (summary == null) {
                Text(
                    text = stringResource(R.string.rs_no_rides),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (trips.size > 1) {
                        ChevronButton(left = true) {
                            index = (safeIndex - 1 + trips.size) % trips.size
                        }
                    }
                    Text(
                        text = Formatters.longDate(summary.startedAt),
                        fontSize = 23.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = HnessColors.TextPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = if (trips.size > 1) 8.dp else 4.dp),
                    )
                    Text(
                        text = stringResource(R.string.rs_bike_model),
                        fontSize = 16.sp,
                        color = HnessColors.TextSecondary,
                    )
                    if (trips.size > 1) {
                        ChevronButton(left = false) {
                            index = (safeIndex + 1) % trips.size
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    RideStat(
                        value = String.format(Locale.US, "%.0f", summary.distanceMeters / 1000f),
                        label = stringResource(R.string.rs_ride_distance_unit),
                    )
                    RideStat(
                        value = Formatters.durationHm(summary.durationMs),
                        label = stringResource(R.string.rs_ride_time_label),
                    )
                    RideStat(
                        value = String.format(Locale.US, "%.0f", summary.avgSpeedKmh),
                        label = stringResource(R.string.rs_ride_avg_label),
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_history),
                        contentDescription = null,
                        tint = HnessColors.Mint,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = stringResource(R.string.rs_trip_history),
                        fontSize = 13.sp,
                        color = HnessColors.Mint,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showGarage = true }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_engine),
                        contentDescription = null,
                        tint = HnessColors.TextSecondary,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = stringResource(R.string.rs_garage),
                        fontSize = 13.sp,
                        color = HnessColors.TextSecondary,
                    )
                }
            }
        }
    }

    if (showMore && summary != null) {
        AlertDialog(
            onDismissRequest = { showMore = false },
            title = { Text(stringResource(R.string.rs_ride_options)) },
            text = {
                Text(
                    text = stringResource(R.string.rs_delete_ride),
                    fontSize = 18.sp,
                    color = HnessColors.Red,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            vm.deleteTrip(summary.id)
                            index = 0
                            showMore = false
                        }
                        .padding(vertical = 12.dp),
                )
            },
            confirmButton = {
                TextButton(onClick = { showMore = false }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }

    if (showGarage) {
        AlertDialog(
            onDismissRequest = { showGarage = false },
            title = { Text(stringResource(R.string.rs_garage)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.rs_bike_model),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = HnessColors.TextPrimary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(
                            if (main.connected) R.string.rs_bike_connected else R.string.rs_bike_disconnected,
                        ),
                        fontSize = 16.sp,
                        color = if (main.connected) HnessColors.Mint else HnessColors.TextSecondary,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showGarage = false }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }
}

@Composable
private fun RideStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = HnessColors.TextPrimary,
        )
        Text(
            text = label,
            fontSize = 15.sp,
            color = HnessColors.TextSecondary,
        )
    }
}

@Composable
private fun ChevronButton(left: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(HnessColors.Surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (left) Icons.Filled.KeyboardArrowLeft else Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = HnessColors.TextPrimary,
            modifier = Modifier.size(24.dp),
        )
    }
}
