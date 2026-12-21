package com.hnesslink.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.AppSettings
import com.hnesslink.R
import com.hnesslink.ble.BlePermissions

/** Riding dashboard: one scrollable column of cards, no tabs or bottom nav. */
@Composable
fun MainScreen(vm: HnessViewModel) {
    val state by vm.mainState.collectAsStateWithLifecycle()
    var aboutVisible by remember { mutableStateOf(false) }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        vm.refreshSystemState()
        vm.refreshWeather()
    }

    val commLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        vm.refreshSystemState()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        HnessTopBar(
            title = stringResource(R.string.conn_title),
            connected = state.connected,
            onStatusClick = { vm.navigate(Route(AppScreen.CONNECTION)) },
            onRides = { vm.navigate(Route(AppScreen.RIDES)) },
            onSettings = { vm.navigate(Route(AppScreen.SETTINGS)) },
        )

        if (state.showDisconnectedBanner) {
            DisconnectedBanner(onReconnect = { vm.navigate(Route(AppScreen.CONNECTION)) })
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.settings.cardOrder, key = { it }) { id ->
                Box(modifier = Modifier.animateItem()) {
                    when (id) {
                        AppSettings.CARD_NAV -> NavCard(vm, state)
                        AppSettings.CARD_MUSIC -> MusicCard(vm, state)
                        AppSettings.CARD_WEATHER -> WeatherCard(
                            vm = vm,
                            state = state,
                            onRequestLocation = {
                                locationLauncher.launch(BlePermissions.locationRequestable())
                            },
                        )
                        AppSettings.CARD_COMM -> CommCard(
                            vm = vm,
                            state = state,
                            onRequestPermissions = {
                                commLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.READ_CALL_LOG,
                                        Manifest.permission.READ_SMS,
                                        Manifest.permission.SEND_SMS,
                                    ),
                                )
                            },
                        )
                        AppSettings.CARD_RIDE -> RideStatsCard(
                            vm = vm,
                            state = state,
                            onRequestLocation = {
                                locationLauncher.launch(BlePermissions.locationRequestable())
                            },
                        )
                        AppSettings.CARD_OBD -> ObdCard(vm, state)
                        AppSettings.CARD_SAFETY -> SafetyCard(vm, state)
                        AppSettings.CARD_SERVICE -> ServiceCard(vm, state)
                    }
                }
            }
            item(key = "footer") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { vm.navigate(Route(AppScreen.SETTINGS)) }) {
                        Text(
                            text = stringResource(R.string.main_settings),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "·",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { aboutVisible = true }) {
                        Text(
                            text = stringResource(R.string.main_about),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (aboutVisible) {
        AboutDialog(
            onDismiss = { aboutVisible = false },
            onDebugLog = {
                aboutVisible = false
                vm.navigate(Route(AppScreen.DEBUG))
            },
        )
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit, onDebugLog: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.about_version),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.app_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDebugLog) {
                Text(stringResource(R.string.settings_debug_log))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        },
    )
}
