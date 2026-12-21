package com.hnesslink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.data.TripSummary
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ui.theme.HnessColors
import java.util.Locale

/** Trip history list ("Rides"), with summary header, date filter and map thumbnails. */
@Composable
fun RidesScreen(vm: HnessViewModel) {
    val main by vm.mainState.collectAsStateWithLifecycle()
    val state by vm.ridesState.collectAsStateWithLifecycle()
    var showFilter by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        HnessTopBar(
            title = stringResource(R.string.rides_title),
            connected = main.connected,
            onBack = vm::back,
            actions = {
                IconButton(
                    onClick = { showFilter = true },
                    modifier = Modifier.height(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DateRange,
                        contentDescription = stringResource(R.string.rides_filter),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            },
        )

        if (state.trips.isNotEmpty()) {
            Text(
                text = stringResource(
                    R.string.rides_total,
                    state.totalRides,
                    String.format(Locale.US, "%.0f", state.totalMiles),
                    Formatters.durationShort(state.totalDurationMs),
                    state.avgMpg?.let { String.format(Locale.US, "%.1f", it) } ?: "–",
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        if (state.trips.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.rides_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.trips, key = { it.id }) { summary ->
                    TripCard(
                        summary = summary,
                        track = state.tracks[summary.id].orEmpty(),
                        onClick = { vm.navigate(Route(AppScreen.TRIP, summary.id)) },
                    )
                }
            }
        }
    }

    if (showFilter) {
        val options = listOf(
            null to R.string.rides_filter_all,
            7 to R.string.rides_filter_7,
            30 to R.string.rides_filter_30,
            365 to R.string.rides_filter_year,
        )
        AlertDialog(
            onDismissRequest = { showFilter = false },
            title = { Text(stringResource(R.string.rides_filter)) },
            text = {
                Column {
                    options.forEach { (days, labelRes) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clickable {
                                    vm.setRidesFilter(days)
                                    showFilter = false
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (state.filterDays == days) {
                                    HnessColors.Red
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFilter = false }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }
}

@Composable
private fun TripCard(summary: TripSummary, track: List<TrackPoint>, onClick: () -> Unit) {
    HnessCard(onClick = onClick) {
        Text(
            text = Formatters.dateTime(summary.startedAt),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${Formatters.miles(summary.distanceMeters)} ${stringResource(R.string.ride_unit_mi)}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = Formatters.durationShort(summary.durationMs),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "${Formatters.mph(summary.avgSpeedKmh)} ${stringResource(R.string.ride_unit_mph)}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = if (summary.economyKmPerLitre != null) {
                    "${Formatters.mpg(summary.economyKmPerLitre)} mpg"
                } else {
                    stringResource(R.string.rides_no_fuel)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(100.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (track.size >= 2) {
                TrackThumbnail(
                    track = track,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                )
            } else {
                Text(
                    text = stringResource(R.string.rides_no_track),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Simple normalised track drawing for the list thumbnail. */
@Composable
private fun TrackThumbnail(track: List<TrackPoint>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val minLat = track.minOf { it.latitude }
        val maxLat = track.maxOf { it.latitude }
        val minLon = track.minOf { it.longitude }
        val maxLon = track.maxOf { it.longitude }
        val latRange = (maxLat - minLat).takeIf { it > 1e-9 } ?: 1e-9
        val lonRange = (maxLon - minLon).takeIf { it > 1e-9 } ?: 1e-9
        val scale = minOf(size.width / lonRange.toFloat(), size.height / latRange.toFloat())
        val offsetX = (size.width - lonRange.toFloat() * scale) / 2f
        val offsetY = (size.height - latRange.toFloat() * scale) / 2f
        fun project(p: TrackPoint): Offset = Offset(
            x = offsetX + ((p.longitude - minLon) / lonRange).toFloat() * lonRange.toFloat() * scale,
            y = offsetY + (1f - ((p.latitude - minLat) / latRange).toFloat()) * latRange.toFloat() * scale,
        )
        val path = Path()
        val start = project(track.first())
        path.moveTo(start.x, start.y)
        for (i in 1 until track.size) {
            val point = project(track[i])
            path.lineTo(point.x, point.y)
        }
        drawPath(
            path = path,
            color = HnessColors.Red,
            style = Stroke(width = 4f, cap = StrokeCap.Round),
        )
        drawCircle(color = HnessColors.Connected, radius = 6f, center = start)
        drawCircle(color = HnessColors.Disconnected, radius = 6f, center = project(track.last()))
    }
}
