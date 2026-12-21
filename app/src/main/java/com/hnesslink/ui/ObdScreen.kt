package com.hnesslink.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.HnessLinkApp
import com.hnesslink.ble.BlePermissions
import com.hnesslink.model.Dtc
import com.hnesslink.obd.ObdDevice
import com.hnesslink.obd.ObdState
import java.util.Locale

/** Feature 2: OBD tab. Live data, DTC scan and clear over a paired ELM327. */
@Composable
fun ObdScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { HnessLinkApp.from(context) }
    val manager = app.obdManager
    val state by manager.state.collectAsStateWithLifecycle()

    var hasBle by remember { mutableStateOf(BlePermissions.hasBle(context)) }
    var paired by remember { mutableStateOf(manager.listPairedDevices()) }
    var showClearDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasBle = BlePermissions.hasBle(context)
        paired = manager.listPairedDevices()
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "obd-connect") {
            ObdCard(title = "OBD-II scan") {
                Text(
                    text = "Needs a 6-pin Honda to 16-pin CAN adapter cable under the seat and a " +
                        "Bluetooth ELM327 adapter (pair PIN 1234). This link is separate from the bike Bluetooth link.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!hasBle) {
                    Button(
                        onClick = { permissionLauncher.launch(BlePermissions.requestable()) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Allow Bluetooth")
                    }
                }
                ObdInfoRow("Status", state.status)
                state.protocol?.let { ObdInfoRow("Protocol", it) }
                state.deviceName?.let { name ->
                    ObdInfoRow("Adapter", listOfNotNull(name, state.deviceAddress).joinToString(" | "))
                }
                if (state.connected) {
                    OutlinedButton(
                        onClick = manager::disconnect,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Disconnect OBD")
                    }
                } else {
                    Button(
                        onClick = {
                            if (!hasBle) {
                                permissionLauncher.launch(BlePermissions.requestable())
                            } else {
                                paired = manager.listPairedDevices()
                                val first = paired.firstOrNull()
                                if (first != null) {
                                    manager.connect(first.address)
                                } else {
                                    app.bikeBleManager.logNavigation(
                                        "OBD: no paired Bluetooth devices. Pair the ELM327 in Android settings first.",
                                    )
                                }
                            }
                        },
                        enabled = !state.connecting && hasBle,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.connecting) "Connecting OBD..." else "Connect OBD")
                    }
                    OutlinedButton(
                        onClick = { paired = manager.listPairedDevices() },
                        enabled = hasBle,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Refresh paired devices")
                    }
                }
            }
        }

        if (!state.connected) {
            item(key = "obd-devices") {
                ObdCard(title = "Paired Bluetooth devices") {
                    if (!hasBle) {
                        Text(
                            text = "Allow Nearby devices to see paired Bluetooth devices.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else if (paired.isEmpty()) {
                        Text(
                            text = "No paired devices. Pair the ELM327 adapter in Android Bluetooth settings first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        paired.forEach { device ->
                            ObdDeviceRow(
                                device = device,
                                connecting = state.connecting,
                                onConnect = { manager.connect(device.address) },
                            )
                        }
                    }
                }
            }
        }

        item(key = "obd-live") {
            LiveDataCard(state)
        }

        item(key = "obd-dtcs") {
            DtcCard(
                state = state,
                onScan = manager::scanDtcs,
                onAskClear = { showClearDialog = true },
            )
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear DTCs?") },
            text = {
                Text(
                    "This sends OBD mode 04 and erases stored and pending trouble codes and freeze frame data. " +
                        "Readiness monitors may reset. Do this only when the bike is parked.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        manager.clearDtcs()
                    },
                ) {
                    Text("Clear DTCs")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun ObdDeviceRow(device: ObdDevice, connecting: Boolean, onConnect: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = device.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = device.address,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(onClick = onConnect, enabled = !connecting) {
            Text(if (connecting) "Wait..." else "Connect")
        }
    }
}

@Composable
private fun LiveDataCard(state: ObdState) {
    val snapshot = state.snapshot
    ObdCard(title = "Live data") {
        Text(
            text = if (state.connected) {
                "Updates at 2 Hz while connected."
            } else {
                "Connect the OBD adapter to see live data."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ObdInfoRow(
            "RPM",
            snapshot.rpm?.let { String.format(Locale.US, "%.0f rpm", it) } ?: "--",
        )
        ObdInfoRow(
            "Speed",
            snapshot.speedKmh?.let { String.format(Locale.US, "%.0f km/h", it) } ?: "--",
        )
        ObdInfoRow(
            "Battery",
            snapshot.voltage?.let { String.format(Locale.US, "%.2f V", it) } ?: "--",
        )
        ObdInfoRow(
            "Coolant",
            snapshot.coolantC?.let { String.format(Locale.US, "%.0f °C", it) } ?: "--",
        )
        ObdInfoRow(
            "Fuel level",
            snapshot.fuelPercent?.let { String.format(Locale.US, "%.0f %%", it) } ?: "--",
        )
    }
}

@Composable
private fun DtcCard(state: ObdState, onScan: () -> Unit, onAskClear: () -> Unit) {
    ObdCard(title = "Trouble codes (DTC)") {
        Text(
            text = "Reads stored (mode 03) and pending (mode 07) codes. Clear sends mode 04.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onScan,
            enabled = state.connected && !state.busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.busy) "Working..." else "Scan DTCs")
        }
        if (state.dtcScanDone) {
            val all = state.storedDtcs + state.pendingDtcs
            if (all.isEmpty()) {
                Text(
                    text = "No stored or pending trouble codes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (state.storedDtcs.isNotEmpty()) {
                    Text(
                        text = "Stored codes",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.storedDtcs.forEach { DtcRow(it) }
                }
                if (state.pendingDtcs.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = "Pending codes",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.pendingDtcs.forEach { DtcRow(it) }
                }
            }
            OutlinedButton(
                onClick = onAskClear,
                enabled = state.connected && !state.busy && all.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Clear DTCs")
            }
        }
    }
}

@Composable
private fun DtcRow(dtc: Dtc) {
    Column {
        Text(
            text = dtc.code,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = dtc.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ObdCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

@Composable
private fun ObdInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
