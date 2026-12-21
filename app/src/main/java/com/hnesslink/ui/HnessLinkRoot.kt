package com.hnesslink.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.crash.CrashPhase
import kotlinx.coroutines.delay

/**
 * App root: a small custom NavHost with the routes connection, main, rides,
 * trip/{id}, settings and debug. No bottom navigation bar.
 */
@Composable
fun HnessLinkRoot(vm: HnessViewModel) {
    val route by vm.currentRoute.collectAsStateWithLifecycle()
    val routes by vm.routes.collectAsStateWithLifecycle()
    val main by vm.mainState.collectAsStateWithLifecycle()
    val crash = main.crash

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshSystemState()
                vm.refreshSettingsExtras()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Refresh recent calls/messages when a call or message notification arrives.
    LaunchedEffect(main.assist.activeCall?.key, main.assist.activeMessage?.key) {
        vm.refreshRecent()
    }

    // A crash countdown that finishes without a cancel shows a brief "SOS Sent".
    var wasCountdown by remember { mutableStateOf(false) }
    var showSosSent by remember { mutableStateOf(false) }
    LaunchedEffect(crash.phase) {
        if (crash.phase == CrashPhase.COUNTDOWN) {
            wasCountdown = true
            showSosSent = false
        } else if (wasCountdown) {
            wasCountdown = false
            val event = crash.lastEvent
            if (event != null && !event.cancelled) {
                showSosSent = true
                delay(1500L)
                showSosSent = false
            }
        }
    }

    BackHandler(enabled = routes.size > 1) { vm.back() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        when (route.screen) {
            AppScreen.CONNECTION -> ConnectionScreen(vm)
            AppScreen.MENU -> MenuScreen(vm)
            AppScreen.NAVIGATION -> DriveNavScreen(vm)
            AppScreen.CALL -> CallScreen(vm)
            AppScreen.MESSAGE -> MessageScreen(vm)
            AppScreen.MUSIC -> MusicScreen(vm)
            AppScreen.VOLUME -> VolumeScreen(vm)
            AppScreen.RIDES -> RidesScreen(vm)
            AppScreen.SETTINGS -> SettingsScreen(vm)
        }

        if (crash.phase == CrashPhase.COUNTDOWN) {
            CrashCountdownOverlay(
                secondsLeft = crash.countdownSeconds,
                heading = crash.message ?: stringResource(R.string.crash_possible),
                onImOk = vm::cancelCrashCountdown,
            )
        }
        if (showSosSent) {
            SosSentOverlay()
        }
    }
}

/** Banner shown at the top of the main screen when the bike link dropped. */
@Composable
fun DisconnectedBanner(onReconnect: () -> Unit) {
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Text(
                text = stringResource(R.string.topbar_disconnected_banner),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.TextButton(onClick = onReconnect) {
                androidx.compose.material3.Text(stringResource(R.string.topbar_reconnect))
            }
        }
    }
}
