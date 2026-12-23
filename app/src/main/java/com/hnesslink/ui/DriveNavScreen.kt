package com.hnesslink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.draw.clip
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
import java.util.Locale

private fun turnIcon(instruction: String): Int = when (turnTypeFor(instruction)) {
    TurnType.LEFT -> R.drawable.ic_turn_left
    TurnType.RIGHT -> R.drawable.ic_turn_right
    TurnType.UTURN -> R.drawable.ic_turn_uturn
    TurnType.ROUNDABOUT -> R.drawable.ic_turn_roundabout
    TurnType.STRAIGHT -> R.drawable.ic_turn_straight
}

/** Navigation screen: live map, big turn guidance, and a short destination list. */
@Composable
fun DriveNavScreen(vm: HnessViewModel) {
    val state by vm.mainState.collectAsStateWithLifecycle()
    val live by vm.liveMapState.collectAsStateWithLifecycle()
    val info = state.navigationInfo
    val nearby = listOf(
        R.string.nav_search_gas,
        R.string.nav_search_parking,
        R.string.nav_search_store,
        R.string.nav_search_atm,
        R.string.nav_search_repair,
    )
    val nearbyLabels = nearby.map { stringResource(it) }
    val places = state.favorites.places
    val compact = LocalConfiguration.current.screenHeightDp < 480

    // Items inside Navigation: favorite places, Search destination, Assistant, nearby chips.
    val total = places.size + 2 + nearbyLabels.size
    var selected by remember { mutableIntStateOf(0) }
    val safeSelected = if (total <= 0) 0 else selected.coerceIn(0, total - 1)
    val scrollState = rememberScrollState()
    val density = LocalDensity.current

    fun runAction(index: Int) {
        when {
            index < places.size -> vm.startNavigationTo(places[index])
            index == places.size -> vm.startNavigationApp()
            index == places.size + 1 -> vm.openGoogleAssistant()
            else -> nearbyLabels.getOrNull(index - places.size - 2)?.let { vm.searchNearby(it) }
        }
    }

    val currentOnKey = rememberUpdatedState<(ScreenKeyEvent) -> Unit> { key ->
        when (key) {
            ScreenKeyEvent.UP -> if (info == null && total > 0) {
                selected = (safeSelected - 1 + total) % total
            }
            ScreenKeyEvent.DOWN -> if (info == null && total > 0) {
                selected = (safeSelected + 1) % total
            }
            ScreenKeyEvent.ENTER -> if (info == null && total > 0) runAction(safeSelected)
            ScreenKeyEvent.BACK -> vm.back()
        }
    }
    LaunchedEffect(Unit) {
        vm.screenKeyEvents.collect { currentOnKey.value(it) }
    }
    LaunchedEffect(safeSelected) {
        try {
            scrollState.animateScrollTo(
                (safeSelected * (if (compact) 76 else 88) * density.density).toInt(),
            )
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
            title = stringResource(R.string.rs_navigation),
            onBack = vm::back,
            compact = compact,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .height((if (compact) 104 else 176).dp)
                .clip(RoundedCornerShape(18.dp))
                .background(HnessColors.Surface)
                .border(1.dp, HnessColors.Outline, RoundedCornerShape(18.dp)),
        ) {
            LiveMapPreview(vm, Modifier.fillMaxSize(), mini = false)
            if (live.hasFix) {
                Text(
                    text = String.format(
                        Locale.US,
                        "%.0f km/h · %s",
                        live.speedKmh,
                        compassLabel(live.headingDeg),
                    ),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HnessColors.TextPrimary,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(HnessColors.Background.copy(alpha = 0.85f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            } else if (!live.tracking) {
                Text(
                    text = stringResource(R.string.nav_waiting_gps),
                    fontSize = 17.sp,
                    color = HnessColors.TextSecondary,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(14.dp))
                        .background(HnessColors.Background.copy(alpha = 0.85f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(if (compact) 6.dp else 10.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (info != null && !info.voiceOnly) {
                Icon(
                    painter = painterResource(turnIcon(info.instruction)),
                    contentDescription = null,
                    tint = HnessColors.Accent,
                    modifier = Modifier.size((if (compact) 64 else 96).dp),
                )
                Spacer(Modifier.height(if (compact) 4.dp else 10.dp))
                Text(
                    text = info.instruction,
                    fontSize = if (compact) 24.sp else 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                if (info.distance.isNotBlank()) {
                    Text(
                        text = info.distance,
                        fontSize = if (compact) 20.sp else 24.sp,
                        color = HnessColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
                if (info.eta.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.nav_eta, info.eta),
                        fontSize = 18.sp,
                        color = HnessColors.TextSecondary,
                    )
                }
            } else {
                Spacer(Modifier.height(4.dp))
                Icon(
                    painter = painterResource(R.drawable.ic_nav_arrow),
                    contentDescription = null,
                    tint = HnessColors.Accent,
                    modifier = Modifier.size((if (compact) 52 else 72).dp),
                )
                Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
                Text(
                    text = stringResource(
                        if (info?.voiceOnly == true) R.string.nav_voice_only else R.string.rs_no_navigation,
                    ),
                    fontSize = if (compact) 22.sp else 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.rs_choose_destination),
                    fontSize = 18.sp,
                    color = HnessColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
            if (info == null) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HnSectionLabel(stringResource(R.string.nav_favorites))
                    places.forEachIndexed { index, place ->
                        HnListRow(
                            title = place.name,
                            subtitle = place.address.ifBlank { null },
                            selected = safeSelected == index,
                            onClick = { vm.startNavigationTo(place) },
                        )
                    }
                    HnListRow(
                        title = stringResource(R.string.rs_search_destination),
                        subtitle = stringResource(R.string.rs_open_map_app),
                        selected = safeSelected == places.size,
                        onClick = vm::startNavigationApp,
                    )
                    HnListRow(
                        title = stringResource(R.string.rs_ask_assistant),
                        subtitle = stringResource(R.string.rs_assistant),
                        selected = safeSelected == places.size + 1,
                        onClick = vm::openGoogleAssistant,
                    )
                }
                Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
                HnSectionLabel(stringResource(R.string.nav_nearby))
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    nearbyLabels.forEachIndexed { index, label ->
                        HnChip(
                            label = label,
                            selected = safeSelected == places.size + 2 + index,
                            onClick = { vm.searchNearby(label) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            } else {
                HnButton(
                    text = stringResource(R.string.nav_cancel),
                    onClick = vm::cancelNavigation,
                    containerColor = HnessColors.Red,
                    contentColor = Color(0xFF1B0505),
                    height = if (compact) 68 else 80,
                )
            }
        }

        Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
        HnBackTile(
            onClick = vm::back,
            modifier = Modifier.padding(horizontal = 20.dp),
            height = if (compact) 56 else 64,
        )
        Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
    }
}
