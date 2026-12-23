package com.hnesslink.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ui.theme.HnessColors

/** App root: switches between the HnessLink screens. */
@Composable
fun HnessLinkRoot(vm: HnessViewModel) {
    val route by vm.currentRoute.collectAsStateWithLifecycle()
    val routes by vm.routes.collectAsStateWithLifecycle()
    val main by vm.mainState.collectAsStateWithLifecycle()
    val settings by vm.settingsState.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current

    DisposableEffect(route.screen, settings.settings.keepScreenOn) {
        view.keepScreenOn = settings.settings.keepScreenOn && route.screen == AppScreen.NAVIGATION
        onDispose { view.keepScreenOn = false }
    }

    // While the app is open, retry the saved-bike auto connect now and then.
    LaunchedEffect(Unit) {
        while (true) {
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                vm.autoConnectIfSaved()
            }
            kotlinx.coroutines.delay(15_000)
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshSystemState()
                vm.refreshSettingsExtras()
                vm.autoConnectIfSaved()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Refresh recent calls/messages when a call or message notification arrives.
    LaunchedEffect(main.assist.activeCall?.key, main.assist.activeMessage?.key) {
        vm.refreshRecent()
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
            AppScreen.ASSISTANT -> MenuScreen(vm)
        }
    }
}

/** Banner shown at the top of the home screen when the bike link dropped. */
@Composable
fun DisconnectedBanner(onReconnect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(HnessColors.RedDark)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.topbar_disconnected_banner),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onReconnect) {
            Text(
                text = stringResource(R.string.topbar_reconnect),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
    }
}
