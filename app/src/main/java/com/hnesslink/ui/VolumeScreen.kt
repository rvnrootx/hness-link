package com.hnesslink.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ui.theme.HnessColors
import kotlin.math.roundToInt

/** Volume screen: one clear job with one big slider. */
@Composable
fun VolumeScreen(vm: HnessViewModel) {
    val volumeState by vm.mediaVolumeState.collectAsStateWithLifecycle()
    val current = volumeState.first
    val max = volumeState.second.coerceAtLeast(1)
    val compact = LocalConfiguration.current.screenHeightDp < 480

    LaunchedEffect(Unit) {
        vm.refreshMediaVolume()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HnessColors.Background)
            .statusBarsPadding(),
    ) {
        HnHeader(
            title = stringResource(R.string.rs_volume),
            onBack = vm::back,
            compact = compact,
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 74.dp else 104.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(HnessColors.Surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_volume),
                    contentDescription = null,
                    tint = HnessColors.Accent,
                    modifier = Modifier.size(if (compact) 40.dp else 52.dp),
                )
            }
            Spacer(Modifier.height(if (compact) 8.dp else 18.dp))
            Text(
                text = stringResource(R.string.settings_volume_level),
                fontSize = if (compact) 22.sp else 26.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.TextPrimary,
            )
            Spacer(Modifier.height(if (compact) 8.dp else 20.dp))
            Slider(
                value = current.toFloat(),
                onValueChange = { value -> vm.setMediaVolume(value.roundToInt()) },
                valueRange = 0f..max.toFloat(),
                steps = (max - 1).coerceAtLeast(0),
                colors = SliderDefaults.colors(
                    thumbColor = HnessColors.Accent,
                    activeTrackColor = HnessColors.Accent,
                    inactiveTrackColor = HnessColors.SurfaceVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${current * 100 / max}%",
                fontSize = if (compact) 28.sp else 36.sp,
                fontWeight = FontWeight.Bold,
                color = HnessColors.TextPrimary,
            )
        }

        HnBackTile(
            onClick = vm::back,
            modifier = Modifier.padding(horizontal = 20.dp),
            height = if (compact) 56 else 64,
        )
        Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
    }
}
