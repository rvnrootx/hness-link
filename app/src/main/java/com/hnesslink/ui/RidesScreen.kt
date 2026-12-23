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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

/** Trip History: a short trip list, then map and stats for one trip. */
@Composable
fun RidesScreen(vm: HnessViewModel) {
    val state by vm.ridesState.collectAsStateWithLifecycle()
    val trips = state.trips
    var selectedTripId by remember { mutableStateOf<Long?>(null) }
    var listSel by remember { mutableIntStateOf(0) }
    var detailSel by remember { mutableIntStateOf(0) }
    var deleteTarget by remember { mutableStateOf<Trip?>(null) }
    var deleteSel by remember { mutableIntStateOf(0) }

    val selectedTrip = trips.firstOrNull { it.id == selectedTripId }
    LaunchedEffect(trips, selectedTripId) {
        if (selectedTripId != null && selectedTrip == null) {
            selectedTripId = null
            detailSel = 0
            deleteTarget = null
        }
    }

    val listCount = if (trips.isEmpty()) 0 else LIST_EXPORT_ROWS + trips.size
    val safeListSel = if (listCount == 0) 0 else listSel.coerceIn(0, listCount - 1)

    val currentOnKey = rememberUpdatedState<(ScreenKeyEvent) -> Unit> { keyEvent ->
        val target = deleteTarget
        when {
            target != null -> when (keyEvent) {
                ScreenKeyEvent.UP, ScreenKeyEvent.DOWN -> deleteSel = if (deleteSel == 0) 1 else 0
                ScreenKeyEvent.ENTER -> {
                    if (deleteSel == 1) {
                        vm.deleteTrip(target.id)
                        if (selectedTripId == target.id) {
                            selectedTripId = null
                            detailSel = 0
                        }
                        listSel = 0
                    }
                    deleteTarget = null
                }
                ScreenKeyEvent.BACK -> deleteTarget = null
            }
            selectedTrip != null -> when (keyEvent) {
                ScreenKeyEvent.UP -> detailSel = (detailSel - 1 + DETAIL_ACTIONS) % DETAIL_ACTIONS
                ScreenKeyEvent.DOWN -> detailSel = (detailSel + 1) % DETAIL_ACTIONS
                ScreenKeyEvent.ENTER -> when (detailSel) {
                    0 -> vm.shareTrip(selectedTrip.id, ExportFormat.GPX)
                    1 -> vm.shareTrip(selectedTrip.id, ExportFormat.CSV)
                    2 -> {
                        deleteSel = 0
                        deleteTarget = selectedTrip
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
                    deleteTarget = selectedTrip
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
                onDeleteTrip = { trip ->
                    deleteSel = 0
                    deleteTarget = trip
                },
            )
        }
    }

    val target = deleteTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = HnessColors.Surface,
            titleContentColor = HnessColors.TextPrimary,
            textContentColor = HnessColors.TextPrimary,
            title = { Text(stringResource(R.string.trip_delete_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.trip_delete_body),
                        fontSize = 17.sp,
                        color = HnessColors.TextPrimary,
                    )
                    Spacer(Modifier.height(14.dp))
                    DialogChoiceRow(
                        label = stringResource(R.string.common_cancel),
                        selected = deleteSel == 0,
                        color = HnessColors.TextPrimary,
                    ) { deleteTarget = null }
                    Spacer(Modifier.height(8.dp))
                    DialogChoiceRow(
                        label = stringResource(R.string.trip_delete),
                        selected = deleteSel == 1,
                        color = HnessColors.Red,
                    ) {
                        vm.deleteTrip(target.id)
                        if (selectedTripId == target.id) {
                            selectedTripId = null
                            detailSel = 0
                        }
                        listSel = 0
                        deleteTarget = null
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.common_close), color = HnessColors.Accent)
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
        fontSize = 19.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) HnessColors.SelectedSurface else Color.Transparent)
            .then(if (selected) Modifier.border(2.dp, HnessColors.Accent, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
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
    onDeleteTrip: (Trip) -> Unit,
) {
    val compact = LocalConfiguration.current.screenHeightDp < 480
    Column(modifier = Modifier.fillMaxSize()) {
        HnHeader(
            title = stringResource(R.string.rs_trip_history),
            onBack = onBack,
            compact = compact,
        )
        if (activeKm != null) {
            Text(
                text = stringResource(
                    R.string.trip_recording_stats,
                    String.format(Locale.US, "%.1f", activeKm),
                ),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.Accent,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp),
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
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.trip_no_trips_hint),
                    fontSize = 17.sp,
                    color = HnessColors.TextSecondary,
                    textAlign = TextAlign.Center,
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
                    top = 6.dp,
                    bottom = 20.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    HnListRow(
                        title = stringResource(R.string.trip_export_all_gpx),
                        selected = selected == 0,
                        onClick = onExportAllGpx,
                    )
                }
                item {
                    HnListRow(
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
                        onDelete = { onDeleteTrip(trip) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TripRow(
    trip: Trip,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tileColor(selected))
            .selectedBorder(selected, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = Formatters.longDate(trip.startedAt),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.TextPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.trip_delete),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.Red,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(HnessColors.SurfaceVariant)
                    .clickable(onClick = onDelete)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
            Spacer(Modifier.size(8.dp))
            Text(
                text = Formatters.shortTime(trip.startedAt),
                fontSize = 16.sp,
                color = HnessColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${placeLabel(trip.startPlace, trip.startLat, trip.startLon)} → " +
                placeLabel(trip.endPlace, trip.endLat, trip.endLon),
            fontSize = 16.sp,
            color = HnessColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = String.format(
                Locale.US,
                "%.1f km · %s · %.0f km/h avg",
                trip.distanceMeters / 1000f,
                Formatters.durationHm(trip.durationMs),
                trip.avgSpeedKmh,
            ),
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = HnessColors.TextPrimary,
        )
        if (trip.endedOnPowerOff) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.trip_ended_power_off),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = HnessColors.Warning,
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
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val track by produceState(initialValue = emptyList<TrackPoint>(), key1 = trip.id) {
        value = withContext(Dispatchers.IO) { vm.tripTrack(trip.id) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        HnHeader(
            title = Formatters.longDate(trip.startedAt),
            subtitle = Formatters.clockTime(trip.startedAt),
            onBack = onBack,
            compact = compact,
        )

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
                    .height(if (compact) 150.dp else 220.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(HnessColors.Surface)
                    .border(1.dp, HnessColors.Outline, RoundedCornerShape(18.dp)),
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
                        fontSize = 17.sp,
                        color = HnessColors.TextSecondary,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HnessColors.Surface)
                    .border(1.dp, HnessColors.Outline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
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
            Spacer(Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HnessColors.Surface)
                    .border(1.dp, HnessColors.Outline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = HnessColors.Warning,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HnListRow(
                    title = stringResource(R.string.trip_export),
                    selected = detailSel == 0,
                    onClick = onExportGpx,
                )
                HnListRow(
                    title = stringResource(R.string.trip_export_csv),
                    selected = detailSel == 1,
                    onClick = onExportCsv,
                )
                HnListRow(
                    title = stringResource(R.string.trip_delete),
                    selected = detailSel == 2,
                    destructive = true,
                    onClick = onDelete,
                )
                HnListRow(
                    title = stringResource(R.string.common_back),
                    selected = detailSel == 3,
                    onClick = onBack,
                )
            }
            Spacer(Modifier.height(20.dp))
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
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            color = HnessColors.TextPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            fontSize = 14.sp,
            color = HnessColors.TextSecondary,
            textAlign = TextAlign.Center,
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
            fontSize = 16.sp,
            color = HnessColors.TextSecondary,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            fontSize = 17.sp,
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
