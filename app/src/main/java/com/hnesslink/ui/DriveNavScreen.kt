package com.hnesslink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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

/** RoadSync-style navigation screen: live map, big turn arrow and destination choices. */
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
            scrollState.animateScrollTo((safeSelected * 108 * density.density).toInt())
        } catch (_: Exception) {
            // Ignore scroll errors on a short screen.
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HnessColors.Background)
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (compact) 4.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RsBackButton(onClick = vm::back)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (compact) 6.dp else 12.dp)
                .height((if (compact) 116 else 200).dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HnessColors.Surface),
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
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xCC0B100F))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            } else if (!live.tracking) {
                Text(
                    text = stringResource(R.string.nav_waiting_gps),
                    fontSize = 18.sp,
                    color = HnessColors.TextSecondary,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xCC0B100F))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(if (compact) 6.dp else 12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (info != null && !info.voiceOnly) {
                Icon(
                    painter = painterResource(turnIcon(info.instruction)),
                    contentDescription = null,
                    tint = HnessColors.TextPrimary,
                    modifier = Modifier.size((if (compact) 72 else 110).dp),
                )
                Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
                Text(
                    text = info.instruction,
                    fontSize = if (compact) 26.sp else 32.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                if (info.distance.isNotBlank()) {
                    Text(
                        text = info.distance,
                        fontSize = if (compact) 22.sp else 28.sp,
                        color = HnessColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
                if (info.eta.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.nav_eta, info.eta),
                        fontSize = 20.sp,
                        color = HnessColors.TextSecondary,
                    )
                }
            } else {
                Spacer(Modifier.height(6.dp))
                Icon(
                    painter = painterResource(R.drawable.ic_nav_arrow),
                    contentDescription = null,
                    tint = HnessColors.Mint,
                    modifier = Modifier.size((if (compact) 56 else 84).dp),
                )
                Spacer(Modifier.height(if (compact) 4.dp else 10.dp))
                Text(
                    text = stringResource(if (info?.voiceOnly == true) R.string.nav_voice_only else R.string.rs_no_navigation),
                    fontSize = if (compact) 22.sp else 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.rs_choose_destination),
                    fontSize = 20.sp,
                    color = HnessColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(if (compact) 10.dp else 20.dp))
            if (info == null) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RsSectionLabel(stringResource(R.string.nav_favorites))
                    places.forEachIndexed { index, place ->
                        RsListTile(
                            title = place.name,
                            subtitle = place.address.ifBlank { null },
                            selected = safeSelected == index,
                            onClick = { vm.startNavigationTo(place) },
                        )
                    }
                    RsListTile(
                        title = stringResource(R.string.rs_search_destination),
                        subtitle = stringResource(R.string.rs_open_map_app),
                        selected = safeSelected == places.size,
                        onClick = vm::startNavigationApp,
                    )
                    RsListTile(
                        title = stringResource(R.string.rs_ask_assistant),
                        subtitle = stringResource(R.string.rs_assistant),
                        selected = safeSelected == places.size + 1,
                        onClick = vm::openGoogleAssistant,
                    )
                }
                Spacer(Modifier.height(18.dp))
                RsSectionLabel(stringResource(R.string.nav_nearby))
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    nearbyLabels.forEachIndexed { index, label ->
                        val isSelected = safeSelected == places.size + 2 + index
                        val shape = RoundedCornerShape(24.dp)
                        Box(
                            modifier = Modifier
                                .clip(shape)
                                .background(tileColor(isSelected))
                                .selectedBorder(isSelected, shape)
                                .clickable { vm.searchNearby(label) }
                                .padding(horizontal = 22.dp, vertical = 16.dp),
                        ) {
                            Text(
                                text = label,
                                fontSize = 20.sp,
                                color = HnessColors.TextPrimary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            } else {
                RsActionTile(
                    onClick = vm::cancelNavigation,
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = HnessColors.Red,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.size(12.dp))
                        Text(
                            text = stringResource(R.string.nav_cancel),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
        RsReturnTile(onClick = vm::back, height = if (compact) 76 else 96)
        Spacer(Modifier.height(if (compact) 8.dp else 20.dp))
    }
}
