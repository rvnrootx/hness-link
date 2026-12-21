package com.hnesslink.ui

import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ui.theme.HnessColors

private fun turnIcon(instruction: String): Int = when (turnTypeFor(instruction)) {
    TurnType.LEFT -> R.drawable.ic_turn_left
    TurnType.RIGHT -> R.drawable.ic_turn_right
    TurnType.UTURN -> R.drawable.ic_turn_uturn
    TurnType.ROUNDABOUT -> R.drawable.ic_turn_roundabout
    TurnType.STRAIGHT -> R.drawable.ic_turn_straight
}

/** RoadSync-style navigation screen: big turn arrow and destination choices. */
@Composable
fun DriveNavScreen(vm: HnessViewModel) {
    val state by vm.mainState.collectAsStateWithLifecycle()
    val info = state.navigationInfo
    val nearby = listOf(
        R.string.nav_search_gas,
        R.string.nav_search_parking,
        R.string.nav_search_store,
        R.string.nav_search_atm,
        R.string.nav_search_repair,
    )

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
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RsBackButton(onClick = vm::back)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(28.dp))
            if (info != null && !info.voiceOnly) {
                Icon(
                    painter = painterResource(turnIcon(info.instruction)),
                    contentDescription = null,
                    tint = HnessColors.TextPrimary,
                    modifier = Modifier.size(140.dp),
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    text = info.instruction,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                if (info.distance.isNotBlank()) {
                    Text(
                        text = info.distance,
                        fontSize = 24.sp,
                        color = HnessColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
                if (info.eta.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.nav_eta, info.eta),
                        fontSize = 18.sp,
                        color = HnessColors.TextSecondary,
                    )
                }
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_nav_arrow),
                    contentDescription = null,
                    tint = HnessColors.Mint,
                    modifier = Modifier.size(120.dp),
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    text = stringResource(if (info?.voiceOnly == true) R.string.nav_voice_only else R.string.rs_no_navigation),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.rs_choose_destination),
                    fontSize = 19.sp,
                    color = HnessColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(30.dp))
            if (info == null) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RsSectionLabel(stringResource(R.string.nav_favorites))
                    state.favorites.places.forEach { place ->
                        RsListTile(
                            title = place.name,
                            subtitle = place.address.ifBlank { null },
                            onClick = { vm.startNavigationTo(place) },
                        )
                    }
                    RsListTile(
                        title = stringResource(R.string.rs_search_destination),
                        subtitle = stringResource(R.string.rs_open_map_app),
                        onClick = vm::startNavigationApp,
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
                    nearby.forEach { labelRes ->
                        val label = stringResource(labelRes)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(24.dp))
                                .background(HnessColors.Surface)
                                .clickable { vm.searchNearby(label) }
                                .padding(horizontal = 22.dp, vertical = 14.dp),
                        ) {
                            Text(
                                text = label,
                                fontSize = 18.sp,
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
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        RsReturnTile(
            onClick = {
                if (info != null) vm.cancelNavigation()
                vm.back()
            },
        )
        Spacer(Modifier.height(20.dp))
    }
}
