package com.hnesslink.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ui.theme.HnessColors

/** Call screen: one clear incoming call, or the short recent call and favorite list. */
@Composable
fun CallScreen(vm: HnessViewModel) {
    val state by vm.mainState.collectAsStateWithLifecycle()
    val call = state.assist.activeCall
    var selected by remember { mutableIntStateOf(0) }
    val listScroll = rememberScrollState()
    val density = LocalDensity.current
    val compact = LocalConfiguration.current.screenHeightDp < 480

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { vm.refreshSystemState() }

    LaunchedEffect(Unit) {
        val missing = listOf(
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
        ).filter { !vm.hasPermission(it) }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
        vm.refreshRecent()
    }

    val items: List<Triple<String, String, String?>> =
        state.recentCalls.map { Triple(it.name, it.number, Formatters.shortTime(it.timeMs) as String?) } +
            state.favorites.contacts.map { Triple(it.name, it.phone, null as String?) }
    val safeSelected = if (items.isEmpty()) 0 else selected.coerceIn(0, items.size - 1)

    val currentOnKey = rememberUpdatedState<(ScreenKeyEvent) -> Unit> { key ->
        when (key) {
            ScreenKeyEvent.UP -> if (items.isNotEmpty()) {
                selected = (safeSelected - 1 + items.size) % items.size
            }
            ScreenKeyEvent.DOWN -> if (items.isNotEmpty()) {
                selected = (safeSelected + 1) % items.size
            }
            ScreenKeyEvent.ENTER -> items.getOrNull(safeSelected)?.let { vm.callNumber(it.second) }
            ScreenKeyEvent.BACK -> vm.back()
        }
    }
    LaunchedEffect(Unit) {
        vm.screenKeyEvents.collect { currentOnKey.value(it) }
    }
    LaunchedEffect(safeSelected) {
        try {
            listScroll.animateScrollTo((safeSelected * 84 * density.density).toInt())
        } catch (_: Exception) {
            // Ignore scroll errors on a short screen.
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HnessColors.Background)
            .statusBarsPadding(),
    ) {
        HnHeader(
            title = stringResource(if (call != null) R.string.rs_incoming_call else R.string.home_calls),
            onBack = vm::back,
            compact = compact,
        )

        if (call != null) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                HnAvatar(name = call.caller, size = if (compact) 86 else 118)
                Spacer(Modifier.height(if (compact) 10.dp else 22.dp))
                Text(
                    text = call.caller,
                    fontSize = if (compact) 26.sp else 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.rs_incoming_call),
                    fontSize = 19.sp,
                    color = HnessColors.TextSecondary,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val declineColor = Color(0xFF1B0505)
                HnActionButton(
                    onClick = vm::declineActiveCall,
                    modifier = Modifier.weight(1f),
                    containerColor = HnessColors.Red,
                    height = if (compact) 72 else 92,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = null,
                            tint = declineColor,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.call_decline),
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = declineColor,
                        )
                    }
                }
                val answerColor = Color(0xFF04140C)
                HnActionButton(
                    onClick = vm::answerActiveCall,
                    modifier = Modifier.weight(1f),
                    containerColor = HnessColors.Green,
                    height = if (compact) 72 else 92,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_call),
                            contentDescription = null,
                            tint = answerColor,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.rs_answer),
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = answerColor,
                        )
                    }
                }
            }
            Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
            HnBackTile(
                onClick = {
                    vm.declineActiveCall()
                    vm.back()
                },
                modifier = Modifier.padding(horizontal = 20.dp),
                height = if (compact) 56 else 64,
            )
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(listScroll)
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Spacer(Modifier.height(4.dp))
                HnSectionLabel(stringResource(R.string.comm_recent_calls))
                if (state.recentCalls.isEmpty()) {
                    Text(
                        text = stringResource(R.string.comm_no_calls),
                        fontSize = 20.sp,
                        color = HnessColors.TextSecondary,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
                state.recentCalls.forEachIndexed { index, recent ->
                    HnListRow(
                        title = recent.name,
                        subtitle = recent.number,
                        trailing = Formatters.shortTime(recent.timeMs),
                        iconRes = R.drawable.ic_call,
                        selected = safeSelected == index,
                        onClick = { vm.callNumber(recent.number) },
                    )
                }
                if (state.favorites.contacts.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    HnSectionLabel(stringResource(R.string.rs_favorites))
                    state.favorites.contacts.forEachIndexed { index, contact ->
                        HnListRow(
                            title = contact.name,
                            subtitle = contact.phone,
                            iconRes = R.drawable.ic_call,
                            selected = safeSelected == state.recentCalls.size + index,
                            onClick = { vm.callNumber(contact.phone) },
                        )
                    }
                }
            }
            HnBackTile(
                onClick = vm::back,
                modifier = Modifier.padding(horizontal = 20.dp),
                height = if (compact) 56 else 64,
            )
        }
        Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
    }
}
