package com.hnesslink.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ble.BlePermissions
import com.hnesslink.ble.ConnectionPhase
import com.hnesslink.ui.theme.HnessColors
import kotlinx.coroutines.delay
import java.util.Locale

/** Connection screen: scan, test the link, grant permissions and forget the saved bike. */
@Composable
fun ConnectionScreen(vm: HnessViewModel) {
    val context = LocalContext.current
    val state by vm.connectionState.collectAsStateWithLifecycle()
    val routes by vm.routes.collectAsStateWithLifecycle()
    val compact = LocalConfiguration.current.screenHeightDp < 480
    var pendingScan by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(state.connected) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    val bleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        vm.refreshSystemState()
        if (pendingScan) {
            pendingScan = false
            if (BlePermissions.hasBle(context)) vm.startScan()
        }
    }
    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        vm.refreshSystemState()
        vm.refreshWeather()
    }
    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        vm.refreshSystemState()
    }

    val requestScan: () -> Unit = {
        if (BlePermissions.hasBle(context)) {
            vm.startScan()
        } else {
            pendingScan = true
            bleLauncher.launch(BlePermissions.bleRequestable())
        }
    }

    val statusText = when (state.phase) {
        ConnectionPhase.Scanning -> stringResource(R.string.conn_searching)
        ConnectionPhase.Connecting,
        ConnectionPhase.Discovering,
        ConnectionPhase.Connected,
        -> if (state.connected) {
            stringResource(R.string.conn_connected)
        } else {
            stringResource(R.string.conn_found, state.deviceName ?: stringResource(R.string.conn_bike_name))
        }

        ConnectionPhase.Reconnecting -> stringResource(R.string.conn_reconnecting)
        ConnectionPhase.Idle, ConnectionPhase.Disconnected -> stringResource(R.string.conn_idle)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HnessColors.Background)
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (routes.size > 1) {
                HnHeader(
                    title = stringResource(R.string.conn_title),
                    onBack = vm::back,
                    compact = compact,
                )
            } else {
                Spacer(Modifier.height(if (compact) 8.dp else 24.dp))
                Box(
                    modifier = Modifier
                        .size(if (compact) 60.dp else 76.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(HnessColors.Surface)
                        .border(1.dp, HnessColors.Outline, RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_brand_mark),
                        contentDescription = stringResource(R.string.conn_title),
                        tint = Color.Unspecified,
                        modifier = Modifier.size(if (compact) 38.dp else 48.dp),
                    )
                }
                Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
                Text(
                    text = stringResource(R.string.conn_title),
                    fontSize = if (compact) 28.sp else 34.sp,
                    fontWeight = FontWeight.Bold,
                    color = HnessColors.TextPrimary,
                )
            }
            Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
            if (state.isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.5.dp,
                    color = HnessColors.Accent,
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                text = statusText,
                fontSize = if (compact) 18.sp else 20.sp,
                color = HnessColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(if (compact) 12.dp else 20.dp))
            HnButton(
                text = stringResource(if (state.isActive) R.string.conn_stop else R.string.conn_scan),
                onClick = { if (state.isActive) vm.stopSession() else requestScan() },
                containerColor = if (state.isActive) HnessColors.SurfaceVariant else HnessColors.Accent,
                contentColor = if (state.isActive) HnessColors.TextPrimary else HnessColors.OnAccent,
                height = if (compact) 68 else 80,
            )
            Spacer(Modifier.height(if (compact) 12.dp else 16.dp))
            HnListRow(
                title = stringResource(R.string.conn_test_connection),
                subtitle = if (state.connected) null else stringResource(R.string.conn_test_hint),
                onClick = vm::testConnection,
                iconRes = R.drawable.ic_settings,
            )
            Spacer(Modifier.height(8.dp))
            val rssiText = state.rssi?.let { "$it dBm" } ?: "–"
            val lastDataText = if (state.lastDataAtMs > 0L) {
                val clock = String.format(Locale.US, "%tT", state.lastDataAtMs)
                val seconds = ((nowMs - state.lastDataAtMs).coerceAtLeast(0L)) / 1000L
                stringResource(R.string.conn_last_data_ago, clock, seconds)
            } else {
                stringResource(R.string.conn_no_data)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HnessColors.Surface)
                    .border(1.dp, HnessColors.Outline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.conn_signal_strength),
                        fontSize = 17.sp,
                        color = HnessColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = rssiText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = HnessColors.TextPrimary,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.conn_last_data),
                        fontSize = 17.sp,
                        color = HnessColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = lastDataText,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        color = HnessColors.TextPrimary,
                        textAlign = TextAlign.End,
                        maxLines = 2,
                    )
                }
            }
            Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
            HnSectionLabel(
                text = stringResource(R.string.conn_perm_title),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PermissionRow(
                    title = stringResource(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            R.string.perm_bluetooth_12
                        } else {
                            R.string.perm_bluetooth
                        },
                    ),
                    granted = state.hasBlePermission,
                    onGrant = { bleLauncher.launch(BlePermissions.bleRequestable()) },
                )
                PermissionRow(
                    title = stringResource(R.string.perm_location),
                    subtitle = stringResource(R.string.perm_location_hint),
                    granted = state.hasLocationPermission,
                    onGrant = { locationLauncher.launch(BlePermissions.locationRequestable()) },
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    PermissionRow(
                        title = stringResource(R.string.perm_background_location),
                        subtitle = stringResource(R.string.perm_background_location_hint),
                        granted = state.hasBackgroundLocationPermission,
                        onGrant = {
                            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                                backgroundLocationLauncher.launch(BlePermissions.backgroundLocationRequestable())
                            } else {
                                vm.openAppSettings()
                            }
                        },
                    )
                }
                PermissionRow(
                    title = stringResource(R.string.perm_notification),
                    subtitle = stringResource(R.string.perm_notification_hint),
                    granted = state.notificationAccess,
                    onGrant = vm::openNotificationAccessSettings,
                )
            }
            val savedName = state.savedBikeName
            if (!savedName.isNullOrBlank()) {
                Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
                HnListRow(
                    title = stringResource(R.string.conn_forget_bike),
                    subtitle = savedName,
                    trailing = stringResource(R.string.conn_forget_action),
                    destructive = true,
                    onClick = vm::forgetSavedBike,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.conn_forget_hint),
                    fontSize = 14.sp,
                    color = HnessColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
            HnListRow(
                title = stringResource(R.string.rs_settings),
                iconRes = R.drawable.ic_settings,
                onClick = { vm.navigate(Route(AppScreen.SETTINGS)) },
            )
            Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    onGrant: () -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HnessColors.Surface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.TextPrimary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 14.sp,
                    color = HnessColors.TextSecondary,
                )
            }
        }
        if (granted) {
            Text(
                text = stringResource(R.string.perm_granted),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.Accent,
            )
        } else {
            Text(
                text = stringResource(R.string.perm_grant),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = HnessColors.Accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(HnessColors.SurfaceVariant)
                    .border(1.dp, HnessColors.Accent, RoundedCornerShape(20.dp))
                    .clickable(onClick = onGrant)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}
