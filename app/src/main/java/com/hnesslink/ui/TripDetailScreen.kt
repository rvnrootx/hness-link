package com.hnesslink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ride.TrackPoint
import com.hnesslink.ui.theme.HnessColors

/** Trip detail: speed-coloured map, stats grid, elevation profile and actions. */
@Composable
fun TripDetailScreen(vm: HnessViewModel, tripId: Long) {
    val main by vm.mainState.collectAsStateWithLifecycle()
    val detail by vm.tripDetailState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showDelete by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val summary = detail.summary
    val exportedFmt = stringResource(R.string.trip_exported, "")
    val exportFailed = stringResource(R.string.trip_export_failed)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        HnessTopBar(
            title = if (summary != null) Formatters.shortDate(summary.startedAt) else stringResource(R.string.trip_title),
            connected = main.connected,
            onBack = vm::back,
        )

        if (summary == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.trip_not_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }

        val track = detail.track
        val trip = remember(summary, track) { summary.toTrip(track) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Full map with speed-coloured track and start/end pins.
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp),
            ) {
                if (track.size >= 2) {
                    AndroidView(
                        factory = { ctx -> buildTripMap(ctx, trip) },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { map ->
                            try {
                                map.onDetach()
                            } catch (_: Exception) {
                                // Map was already detached.
                            }
                        },
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.trip_no_map_data),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendDot(Color(TripMapColors.SLOW_COLOR), stringResource(R.string.trip_legend_slow))
                LegendDot(Color(TripMapColors.MEDIUM_COLOR), stringResource(R.string.trip_legend_medium))
                LegendDot(Color(TripMapColors.FAST_COLOR), stringResource(R.string.trip_legend_fast))
            }

            HnessCard {
                Text(
                    text = Formatters.dateTime(summary.startedAt),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
                val stats = listOf(
                    stringResource(R.string.trip_distance) to
                        "${Formatters.miles(summary.distanceMeters)} ${stringResource(R.string.ride_unit_mi)}",
                    stringResource(R.string.trip_duration) to Formatters.durationHms(summary.durationMs),
                    stringResource(R.string.trip_avg) to
                        "${Formatters.mph(summary.avgSpeedKmh)} ${stringResource(R.string.ride_unit_mph)}",
                    stringResource(R.string.trip_max) to
                        "${Formatters.mph(summary.maxSpeedKmh)} ${stringResource(R.string.ride_unit_mph)}",
                    stringResource(R.string.trip_fuel) to
                        "${Formatters.litres(summary.fuelUsedLitres)} ${stringResource(R.string.ride_unit_l)}",
                    stringResource(R.string.trip_economy) to "${Formatters.mpg(summary.economyKmPerLitre)} mpg",
                )
                stats.chunked(3).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        row.forEach { (label, value) ->
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium,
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
                    }
                }
            }

            HnessCard {
                Text(
                    text = stringResource(R.string.trip_elevation),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
                val hasElevation = track.size >= 2 && track.any { it.altitudeMeters != 0.0 }
                if (hasElevation) {
                    ElevationChart(
                        track = track,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.trip_no_elevation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        val location = vm.exportTrip(trip)
                        status = if (location != null) {
                            exportedFmt + location
                        } else {
                            exportFailed
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(stringResource(R.string.trip_export), maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        vm.shareTrip(trip, context.getString(R.string.trip_share_title))
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(stringResource(R.string.trip_share), maxLines = 1)
                }
                OutlinedButton(
                    onClick = { showDelete = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.trip_delete),
                        color = HnessColors.Disconnected,
                        maxLines = 1,
                    )
                }
            }

            status?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.trip_delete_title)) },
            text = { Text(stringResource(R.string.trip_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    vm.deleteTrip(tripId)
                    vm.back()
                }) {
                    Text(
                        text = stringResource(R.string.trip_delete),
                        color = HnessColors.Disconnected,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, CircleShape),
        )
        Text(
            text = "  $label",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Simple line chart of altitude over the ride. */
@Composable
private fun ElevationChart(track: List<TrackPoint>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val alts = track.map { it.altitudeMeters }
        val minAlt = alts.min()
        val maxAlt = alts.max()
        val range = (maxAlt - minAlt).takeIf { it > 0.5 } ?: 1.0
        val padding = 8f
        val usableHeight = size.height - padding * 2f
        val usableWidth = size.width
        val path = Path()
        for (i in track.indices) {
            val x = if (track.size == 1) 0f else usableWidth * i / (track.size - 1).toFloat()
            val y = padding + usableHeight * (1f - ((alts[i] - minAlt) / range).toFloat())
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = HnessColors.Red,
            style = Stroke(width = 4f, cap = StrokeCap.Round),
        )
        drawLine(
            start = Offset(0f, size.height - 1f),
            end = Offset(size.width, size.height - 1f),
            color = Color(0xFF444444),
            strokeWidth = 2f,
        )
    }
}
