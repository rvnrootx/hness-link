package com.hnesslink.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ble.BlePermissions
import com.hnesslink.ble.ConnectionPhase
import com.hnesslink.ui.theme.HnessColors
import android.os.Build

/** Full-screen connection screen with per-Android-version permission grants. */
@Composable
fun ConnectionScreen(vm: HnessViewModel) {
    val context = LocalContext.current
    val state by vm.connectionState.collectAsStateWithLifecycle()
    var pendingScan by remember { mutableStateOf(false) }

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
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(110.dp)
                    .clip(CircleShape)
                    .background(HnessColors.Surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_honda_h),
                    contentDescription = stringResource(R.string.conn_title),
                    tint = HnessColors.TextPrimary,
                    modifier = Modifier.size(64.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.conn_title),
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                color = HnessColors.TextPrimary,
            )
            Spacer(Modifier.height(6.dp))
            if (state.isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = HnessColors.Mint,
                )
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = statusText,
                fontSize = 18.sp,
                color = HnessColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (state.isActive) HnessColors.SurfaceVariant else HnessColors.Mint,
                    )
                    .clickable {
                        if (state.isActive) vm.stopSession() else requestScan()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(if (state.isActive) R.string.conn_stop else R.string.conn_scan),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.isActive) HnessColors.TextPrimary else Color(0xFF04140C),
                )
            }
            Spacer(Modifier.height(18.dp))
            RsSectionLabel(stringResource(R.string.conn_perm_title))
            Spacer(Modifier.height(8.dp))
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
            Spacer(Modifier.height(8.dp))
            PermissionRow(
                title = stringResource(R.string.perm_location),
                subtitle = stringResource(R.string.perm_location_hint),
                granted = state.hasLocationPermission,
                onGrant = { locationLauncher.launch(BlePermissions.locationRequestable()) },
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Spacer(Modifier.height(8.dp))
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
            Spacer(Modifier.height(8.dp))
            PermissionRow(
                title = stringResource(R.string.perm_notification),
                subtitle = stringResource(R.string.perm_notification_hint),
                granted = state.notificationAccess,
                onGrant = vm::openNotificationAccessSettings,
            )
            Spacer(Modifier.height(18.dp))
            RsReturnTile(
                onClick = { vm.navigate(Route(AppScreen.SETTINGS)) },
                label = stringResource(R.string.rs_settings),
            )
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
            .clip(RoundedCornerShape(14.dp))
            .background(HnessColors.Surface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = HnessColors.TextPrimary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 13.sp,
                    color = HnessColors.TextSecondary,
                )
            }
        }
        if (granted) {
            Text(
                text = stringResource(R.string.perm_granted),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = HnessColors.Mint,
            )
        } else {
            Text(
                text = stringResource(R.string.perm_grant),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.Mint,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(HnessColors.SurfaceVariant)
                    .clickable(onClick = onGrant)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
