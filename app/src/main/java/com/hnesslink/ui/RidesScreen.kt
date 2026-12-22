package com.hnesslink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.export.ExportFormat
import com.hnesslink.ride.PlaceResolver
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ride.Trip
import com.hnesslink.ui.theme.HnessColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private const val DETAIL_ACTIONS = 4
private const val LIST_EXPORT_ROWS = 2

/** RoadSync-style Trip History: list of automatic trips, then map and stats for one trip. */
@Composable
fun RidesScreen(vm: HnessViewModel) {
    val state by vm.ridesState.collectAsStateWithLifecycle()
    val trips = state.trips
    var selectedTripId by remember { mutableStateOf<Long?>(null) }
    var listSel by remember { mutableIntStateOf(0) }
    var detailSel by remember { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteSel by remember { mutableIntStateOf(0) }

    val selectedTrip = trips.firstOrNull { it.id == selectedTripId }
    LaunchedEffect(trips, selectedTripId) {
        if (selectedTripId != null && selectedTrip == null) {
            selectedTripId = null
            detailSel = 0
            confirmDelete = false
        }
    }

    val listCount = if (trips.isEmpty()) 0 else LIST_EXPORT_ROWS + trips.size
    val safeListSel = if (listCount == 0) 0 else listSel.coerceIn(0, listCount - 1)

    val currentOnKey = rememberUpdatedState<(ScreenKeyEvent) -> Unit> { keyEvent ->
        when {
            confirmDelete && selectedTrip != null -> when (keyEvent) {
                ScreenKeyEvent.UP, ScreenKeyEvent.DOWN -> deleteSel = if (deleteSel == 0) 1 else 0
                ScreenKeyEvent.ENTER -> {
                    if (deleteSel == 1) {
                        vm.deleteTrip(selectedTrip.id)
                        selectedTripId = null
                        detailSel = 0
                        listSel = 0
                    }
                    confirmDelete = false
                }
                ScreenKeyEvent.BACK -> confirmDelete = false
            }
            selectedTrip != null -> when (keyEvent) {
                ScreenKeyEvent.UP -> detailSel = (detailSel - 1 + DETAIL_ACTIONS) % DETAIL_ACTIONS
                ScreenKeyEvent.DOWN -> detailSel = (detailSel + 1) % DETAIL_ACTIONS
                ScreenKeyEvent.ENTER -> when (detailSel) {
                    0 -> vm.shareTrip(selectedTrip.id, ExportFormat.GPX)
                    1 -> vm.shareTrip(selectedTrip.id, ExportFormat.CSV)
                    2 -> {
                        deleteSel = 0
                        confirmDelete = true
                    }
                    3 -> {
                        selectedTripId = null
                        detailSel = 0
                    }
                }
                ScreenKeyEvent.BACK -> {
                    selectedTripId = null
                    detailSel = 0
                }
            }
            else -> when (keyEvent) {
                ScreenKeyEvent.UP -> if (listCount > 0) {
                    listSel = (safeListSel - 1 + listCount) % listCount
                }
                ScreenKeyEvent.DOWN -> if (listCount > 0) {
                    listSel = (safeListSel + 1) % listCount
                }
                ScreenKeyEvent.ENTER -> when {
                    safeListSel == 0 -> vm.shareAllTrips(ExportFormat.GPX)
                    safeListSel == 1 -> vm.shareAllTrips(ExportFormat.CSV)
                    else -> trips.getOrNull(safeListSel - LIST_EXPORT_ROWS)?.let { trip ->
                        selectedTripId = trip.id
                        detailSel = 0
                    }
                }
                ScreenKeyEvent.BACK -> vm.back()
            }
        }
    }
    LaunchedEffect(Unit) {
        vm.screenKeyEvents.collect { currentOnKey.value(it) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HnessColors.Background)
            .statusBarsPadding(),
    ) {
        if (selectedTrip != null) {
            TripDetail(
                vm = vm,
                trip = selectedTrip,
                detailSel = detailSel,
                onBack = {
                    selectedTripId = null
                    detailSel = 0
                },
                onExportGpx = { vm.shareTrip(selectedTrip.id, ExportFormat.GPX) },
                onExportCsv = { vm.shareTrip(selectedTrip.id, ExportFormat.CSV) },
                onDelete = {
                    deleteSel = 0
                    confirmDelete = true
                },
            )
        } else {
            TripList(
                trips = trips,
                activeKm = state.active?.takeIf { it.isActive }?.distanceMeters?.div(1000f),
                selected = safeListSel,
                onBack = vm::back,
                onExportAllGpx = { vm.shareAllTrips(ExportFormat.GPX) },
                onExportAllCsv = { vm.shareAllTrips(ExportFormat.CSV) },
                onOpenTrip = { trip ->
                    selectedTripId = trip.id
                    detailSel = 0
                },
            )
        }
    }

    if (confirmDelete && selectedTrip != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.trip_delete_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.trip_delete_body))
                    Spacer(Modifier.height(14.dp))
                    DialogChoiceRow(
                        label = stringResource(R.string.common_cancel),
                        selected = deleteSel == 0,
                        color = HnessColors.TextPrimary,
                    ) { confirmDelete = false }
                    Spacer(Modifier.height(8.dp))
                    DialogChoiceRow(
                        label = stringResource(R.string.trip_delete),
                        selected = deleteSel == 1,
                        color = HnessColors.Red,
                    ) {
                        vm.deleteTrip(selectedTrip.id)
                        selectedTripId = null
                        detailSel = 0
                        listSel = 0
                        confirmDelete = false
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }
}

@Composable
private fun DialogChoiceRow(
    label: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        text = label,
        fontSize = 20.sp,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) HnessColors.SelectedSurface else Color.Transparent)
            .selectedBorder(selected, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
    )
}

@Composable
private fun TripList(
    trips: List<Trip>,
    activeKm: Float?,
    selected: Int,
    onBack: () -> Unit,
    onExportAllGpx: () -> Unit,
    onExportAllCsv: () -> Unit,
    onOpenTrip: (Trip) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RsBackButton(onClick = onBack)
            Spacer(Modifier.size(14.dp))
            Text(
                text = stringResource(R.string.rs_trip_history),
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = HnessColors.TextPrimary,
            )
        }
        if (activeKm != null) {
            Text(
                text = stringResource(
                    R.string.trip_recording_stats,
                    String.format(Locale.US, "%.1f", activeKm),
                ),
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = HnessColors.Mint,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        if (trips.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.rs_no_rides),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HnessColors.TextPrimary,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.trip_no_trips_hint),
                    fontSize = 18.sp,
                    color = HnessColors.TextSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 8.dp,
                    bottom = 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    RsListTile(
                        title = stringResource(R.string.trip_export_all_gpx),
                        selected = selected == 0,
                        onClick = onExportAllGpx,
                    )
                }
                item {
                    RsListTile(
                        title = stringResource(R.string.trip_export_all_csv),
                        selected = selected == 1,
                        onClick = onExportAllCsv,
                    )
                }
                itemsIndexed(trips, key = { _, trip -> trip.id }) { index, trip ->
                    TripRow(
                        trip = trip,
                        selected = selected == LIST_EXPORT_ROWS + index,
                        onClick = { onOpenTrip(trip) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TripRow(trip: Trip, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tileColor(selected))
            .selectedBorder(selected, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = Formatters.longDate(trip.startedAt),
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = Formatters.shortTime(trip.startedAt),
                fontSize = 17.sp,
                color = HnessColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${placeLabel(trip.startPlace, trip.startLat, trip.startLon)} → " +
                placeLabel(trip.endPlace, trip.endLat, trip.endLon),
            fontSize = 17.sp,
            color = HnessColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = String.format(
                Locale.US,
                "%.1f km · %s · %.0f km/h avg",
                trip.distanceMeters / 1000f,
                Formatters.durationHm(trip.durationMs),
                trip.avgSpeedKmh,
            ),
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            color = HnessColors.TextPrimary,
        )
        if (trip.endedOnPowerOff) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.trip_ended_power_off),
                fontSize = 15.sp,
                color = HnessColors.Yellow,
            )
        }
    }
}

@Composable
private fun TripDetail(
    vm: HnessViewModel,
    trip: Trip,
    detailSel: Int,
    onBack: () -> Unit,
    onExportGpx: () -> Unit,
    onExportCsv: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val track by produceState(initialValue = emptyList<TrackPoint>(), key1 = trip.id) {
        value = withContext(Dispatchers.IO) { vm.tripTrack(trip.id) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RsBackButton(onClick = onBack)
            Spacer(Modifier.size(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = Formatters.longDate(trip.startedAt),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = HnessColors.TextPrimary,
                )
                Text(
                    text = Formatters.clockTime(trip.startedAt),
                    fontSize = 17.sp,
                    color = HnessColors.TextSecondary,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(HnessColors.Surface),
            ) {
                if (track.size >= 2) {
                    key(trip.id) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { buildTripMap(it, trip.copy(track = track)) },
                            onRelease = { it.onDetach() },
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.trip_no_map_data),
                        fontSize = 18.sp,
                        color = HnessColors.TextSecondary,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HnessColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    DetailStat(
                        value = String.format(Locale.US, "%.1f", trip.distanceMeters / 1000f),
                        label = stringResource(R.string.rs_ride_distance_unit),
                        modifier = Modifier.weight(1f),
                    )
                    DetailStat(
                        value = Formatters.durationHm(trip.durationMs),
                        label = stringResource(R.string.rs_ride_time_label),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    DetailStat(
                        value = String.format(Locale.US, "%.0f", trip.avgSpeedKmh),
                        label = stringResource(R.string.trip_avg),
                        modifier = Modifier.weight(1f),
                    )
                    DetailStat(
                        value = String.format(Locale.US, "%.0f", trip.maxSpeedKmh),
                        label = stringResource(R.string.trip_max),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HnessColors.Surface)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                PlaceLine(
                    label = stringResource(R.string.trip_start_place),
                    value = placeLabel(trip.startPlace, trip.startLat, trip.startLon),
                )
                Spacer(Modifier.height(8.dp))
                PlaceLine(
                    label = stringResource(R.string.trip_end_place),
                    value = placeLabel(trip.endPlace, trip.endLat, trip.endLon),
                )
                if (trip.endedOnPowerOff) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.trip_ended_power_off),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        color = HnessColors.Yellow,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            RsListTile(
                title = stringResource(R.string.trip_export),
                selected = detailSel == 0,
                onClick = onExportGpx,
            )
            Spacer(Modifier.height(10.dp))
            RsListTile(
                title = stringResource(R.string.trip_export_csv),
                selected = detailSel == 1,
                onClick = onExportCsv,
            )
            Spacer(Modifier.height(10.dp))
            RsListTile(
                title = stringResource(R.string.trip_delete),
                selected = detailSel == 2,
                onClick = onDelete,
            )
            Spacer(Modifier.height(10.dp))
            RsListTile(
                title = stringResource(R.string.common_back),
                selected = detailSel == 3,
                onClick = onBack,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DetailStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            color = HnessColors.TextPrimary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            fontSize = 15.sp,
            color = HnessColors.TextSecondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlaceLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            fontSize = 17.sp,
            color = HnessColors.TextSecondary,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            color = HnessColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun placeLabel(place: String, lat: Double, lon: Double): String = when {
    place.isNotBlank() -> place
    lat != 0.0 || lon != 0.0 -> PlaceResolver.formatCoords(lat, lon)
    else -> "–"
}
