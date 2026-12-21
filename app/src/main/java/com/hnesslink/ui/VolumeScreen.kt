package com.hnesslink.ui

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
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hnesslink.R
import com.hnesslink.ui.theme.HnessColors
import kotlin.math.roundToInt

/** RoadSync-style volume screen with one big slider. */
@Composable
fun VolumeScreen(vm: HnessViewModel) {
    var volume by remember { mutableStateOf(vm.mediaVolume()) }
    val max = volume.second.coerceAtLeast(1)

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
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_volume),
                contentDescription = null,
                tint = HnessColors.TextPrimary,
                modifier = Modifier.size(110.dp),
            )
            Spacer(Modifier.height(22.dp))
            Text(
                text = stringResource(R.string.rs_volume),
                fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.TextPrimary,
            )
            Spacer(Modifier.height(36.dp))
            Slider(
                value = volume.first.toFloat(),
                onValueChange = { value ->
                    vm.setMediaVolume(value.roundToInt())
                    volume = vm.mediaVolume()
                },
                valueRange = 0f..max.toFloat(),
                steps = (max - 1).coerceAtLeast(0),
                colors = SliderDefaults.colors(
                    thumbColor = HnessColors.Mint,
                    activeTrackColor = HnessColors.Mint,
                    inactiveTrackColor = HnessColors.SurfaceVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${volume.first * 100 / max}%",
                fontSize = 22.sp,
                color = HnessColors.TextSecondary,
            )
        }

        RsReturnTile(onClick = vm::back)
        Spacer(Modifier.height(20.dp))
    }
}
