package com.hnesslink.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.R
import com.hnesslink.ui.theme.HnessColors

/** RoadSync-style music screen with pause/next tiles and a music app picker. */
@Composable
fun MusicScreen(vm: HnessViewModel) {
    val state by vm.mainState.collectAsStateWithLifecycle()
    val settingsState by vm.settingsState.collectAsStateWithLifecycle()
    val music = state.music
    val apps = settingsState.musicApps
    val selectedPackage = settingsState.settings.musicAppPackage
    val activePackage = music.activePackage
    val activeLabel = activePackage?.let { pkg ->
        apps.firstOrNull { it.packageName == pkg }?.label ?: pkg
    }
    val selectedLabel = when {
        selectedPackage.isNotBlank() -> apps.firstOrNull { it.packageName == selectedPackage }?.label ?: selectedPackage
        activeLabel != null -> activeLabel
        else -> stringResource(R.string.settings_music_auto)
    }
    var showPicker by remember { mutableStateOf(false) }
    val compact = LocalConfiguration.current.screenHeightDp < 480

    LaunchedEffect(Unit) {
        vm.refreshSettingsExtras()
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
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RsBackButton(onClick = vm::back)
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(HnessColors.Surface)
                    .clickable { showPicker = true }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.rs_active_player_label, selectedLabel),
                    fontSize = 17.sp,
                    color = HnessColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(6.dp))
                Text(text = "▾", fontSize = 17.sp, color = HnessColors.Mint)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size((if (compact) 88 else 220).dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(HnessColors.Surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_music_note),
                    contentDescription = null,
                    tint = HnessColors.Orange,
                    modifier = Modifier.size((if (compact) 46 else 92).dp),
                )
            }
            Spacer(Modifier.height(if (compact) 4.dp else 26.dp))
            Text(
                text = music.title ?: stringResource(R.string.music_no_music),
                fontSize = if (compact) 22.sp else 30.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = music.artist ?: stringResource(R.string.rs_music_hint),
                fontSize = if (compact) 16.sp else 22.sp,
                color = HnessColors.TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        RsReturnTile(onClick = vm::back, height = if (compact) 76 else 96)
        Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RsActionTile(
                onClick = vm::togglePlayPause,
                modifier = Modifier.weight(1f),
                containerColor = HnessColors.Orange,
                height = if (compact) 80 else 108,
            ) {
                if (music.playing) {
                    Icon(
                        painter = painterResource(R.drawable.ic_pause),
                        contentDescription = stringResource(R.string.music_pause),
                        tint = Color.White,
                        modifier = Modifier.size(46.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.music_play),
                        tint = Color.White,
                        modifier = Modifier.size(50.dp),
                    )
                }
            }
            RsActionTile(
                onClick = vm::nextTrack,
                modifier = Modifier.weight(1f),
                containerColor = HnessColors.Orange,
                height = if (compact) 80 else 108,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_next),
                    contentDescription = stringResource(R.string.music_next),
                    tint = Color.White,
                    modifier = Modifier.size(46.dp),
                )
            }
        }
        Spacer(Modifier.height(if (compact) 8.dp else 20.dp))
    }

    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text(stringResource(R.string.rs_active_player)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    MusicAppRow(
                        label = stringResource(R.string.settings_music_auto),
                        selected = selectedPackage.isBlank(),
                        onClick = {
                            vm.setMusicAppPackage("")
                            showPicker = false
                        },
                    )
                    apps.forEach { app ->
                        val label = if (app.packageName == activePackage) {
                            "${app.label} (${stringResource(R.string.rs_playing)})"
                        } else {
                            app.label
                        }
                        MusicAppRow(
                            label = label,
                            selected = selectedPackage == app.packageName,
                            onClick = {
                                vm.setMusicAppPackage(app.packageName)
                                showPicker = false
                            },
                        )
                    }
                    if (apps.isEmpty()) {
                        Text(
                            text = stringResource(R.string.rs_no_music_apps),
                            fontSize = 16.sp,
                            color = HnessColors.TextSecondary,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }
}

@Composable
private fun MusicAppRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 19.sp,
            color = if (selected) HnessColors.Mint else HnessColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Text(text = "✓", fontSize = 18.sp, color = HnessColors.Mint)
        }
    }
}
