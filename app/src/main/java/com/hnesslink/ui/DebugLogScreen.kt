package com.hnesslink.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ble.DebugFormat
import com.hnesslink.ble.DebugLogEntry
import com.hnesslink.ble.LogDirection
import com.hnesslink.ui.theme.HnessColors

/** Live tail of the HnessLinkBle log with filter chips, Copy All and Clear. */
@Composable
fun DebugLogScreen(vm: HnessViewModel) {
    val main by vm.mainState.collectAsStateWithLifecycle()
    val state by vm.debugState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    val copiedText = stringResource(R.string.debug_copied)

    val filtered = remember(state.entries, state.filter) {
        if (state.filter == LogFilter.ALL) state.entries
        else state.entries.filter { logCategory(it) == state.filter }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(filtered.size, state.filter) {
        if (filtered.isNotEmpty()) {
            listState.scrollToItem(filtered.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        HnessTopBar(
            title = stringResource(R.string.debug_title),
            connected = main.connected,
            onBack = vm::back,
            actions = {
                TextButton(onClick = {
                    val text = filtered.joinToString("\n") { entry ->
                        buildString {
                            append(DebugFormat.timestamp(entry.timestampMs))
                            append(" [").append(entry.direction.name).append("] ")
                            append(entry.label)
                            entry.payload?.let { append("\n").append(DebugFormat.hexDump(it)) }
                        }
                    }
                    try {
                        val manager = context.getSystemService(ClipboardManager::class.java)
                        manager?.setPrimaryClip(ClipData.newPlainText("HnessLink log", text))
                        copied = true
                    } catch (_: Exception) {
                        copied = false
                    }
                }) {
                    Text(stringResource(R.string.debug_copy_all))
                }
                TextButton(onClick = vm::clearDebugLogs) {
                    Text(stringResource(R.string.debug_clear))
                }
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LogFilter.entries.forEach { filter ->
                FilterChipSmall(
                    label = stringResource(filterLabelRes(filter)),
                    selected = state.filter == filter,
                    onClick = { vm.setDebugFilter(filter) },
                )
            }
            if (copied) {
                Text(
                    text = copiedText,
                    style = MaterialTheme.typography.labelMedium,
                    color = HnessColors.Connected,
                )
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.debug_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(filtered, key = { it.id }) { entry ->
                    LogLine(entry)
                }
            }
        }
    }
}

@Composable
private fun LogLine(entry: DebugLogEntry) {
    val color = when (entry.direction) {
        LogDirection.ERROR -> HnessColors.Disconnected
        LogDirection.TX -> androidx.compose.ui.graphics.Color(0xFF7CC4FF)
        LogDirection.RX -> HnessColors.Connected
        LogDirection.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column {
        Text(
            text = "${DebugFormat.timestamp(entry.timestampMs)} [${entry.direction.name}] ${entry.label}",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = color,
        )
        entry.payload?.let { payload ->
            Text(
                text = DebugFormat.hexDump(payload),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            )
        }
    }
}

@Composable
private fun FilterChipSmall(label: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            selectedContainerColor = HnessColors.Red,
            selectedLabelColor = androidx.compose.ui.graphics.Color.White,
        ),
    )
}

private fun filterLabelRes(filter: LogFilter): Int = when (filter) {
    LogFilter.ALL -> R.string.debug_filter_all
    LogFilter.BLE -> R.string.debug_filter_ble
    LogFilter.OBD -> R.string.debug_filter_obd
    LogFilter.NAV -> R.string.debug_filter_nav
    LogFilter.CRASH -> R.string.debug_filter_crash
    LogFilter.MEDIA -> R.string.debug_filter_media
}
