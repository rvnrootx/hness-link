package com.hnesslink.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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

/** Full-screen connection screen shown when the bike is not connected. */
@Composable
fun ConnectionScreen(vm: HnessViewModel) {
    val context = LocalContext.current
    val state by vm.connectionState.collectAsStateWithLifecycle()
    var pendingScan by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (pendingScan) {
            pendingScan = false
            vm.startScan()
        }
    }

    val requestScan: () -> Unit = {
        if (BlePermissions.hasBle(context)) {
            vm.startScan()
        } else {
            pendingScan = true
            permissionLauncher.launch(BlePermissions.requestable())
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HnessColors.Background)
            .statusBarsPadding()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(128.dp)
                .clip(CircleShape)
                .background(HnessColors.Surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_honda_h),
                contentDescription = stringResource(R.string.conn_title),
                tint = HnessColors.TextPrimary,
                modifier = Modifier.size(76.dp),
            )
        }
        Spacer(Modifier.height(26.dp))
        Text(
            text = stringResource(R.string.conn_title),
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = HnessColors.TextPrimary,
        )
        Spacer(Modifier.height(8.dp))
        if (state.isBusy) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                strokeWidth = 2.5.dp,
                color = HnessColors.Mint,
            )
            Spacer(Modifier.height(10.dp))
        }
        Text(
            text = statusText,
            fontSize = 18.sp,
            color = HnessColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(44.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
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
        if (!state.hasBlePermission) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.conn_permission_hint),
                fontSize = 14.sp,
                color = HnessColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(24.dp))
        RsReturnTile(
            onClick = { vm.navigate(Route(AppScreen.SETTINGS)) },
            label = stringResource(R.string.rs_settings),
        )
    }
}
