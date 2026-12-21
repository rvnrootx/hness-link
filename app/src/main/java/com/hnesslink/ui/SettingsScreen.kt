package com.hnesslink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.FontSizeSetting
import com.hnesslink.MapApp
import com.hnesslink.R
import com.hnesslink.ui.theme.HnessColors
import java.util.Locale

private enum class SettingsDialog { MUSIC, MAP, VOICE, FONT, ABOUT }

/** RoadSync-style settings: music source picker, map app, voice and app options. */
@Composable
fun SettingsScreen(vm: HnessViewModel) {
    val state by vm.settingsState.collectAsStateWithLifecycle()
    val settings = state.settings
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }

    val musicLabel = when {
        settings.musicAppPackage.isBlank() -> stringResource(R.string.settings_music_auto)
        else -> state.musicApps.firstOrNull { it.packageName == settings.musicAppPackage }?.label
            ?: settings.musicAppPackage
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
            Spacer(Modifier.padding(start = 14.dp))
            Text(
                text = stringResource(R.string.rs_settings),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = HnessColors.TextPrimary,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RsSectionLabel(stringResource(R.string.rs_quick_settings))
            RsListTile(
                title = stringResource(R.string.settings_nav_app),
                subtitle = settings.mapApp.label,
                trailing = stringResource(R.string.rs_change),
                onClick = { dialog = SettingsDialog.MAP },
            )
            RsListTile(
                title = stringResource(R.string.rs_voice_feedback),
                subtitle = String.format(Locale.US, "%.2fx", settings.voiceSpeed),
                trailing = stringResource(R.string.rs_change),
                onClick = { dialog = SettingsDialog.VOICE },
            )
            ToggleRow(
                title = stringResource(R.string.comm_read_messages),
                checked = settings.speakMessages,
                onCheckedChange = vm::setSpeakMessages,
            )
            ToggleRow(
                title = stringResource(R.string.comm_read_caller),
                checked = settings.speakCalls,
                onCheckedChange = vm::setSpeakCalls,
            )

            Spacer(Modifier.height(6.dp))
            RsSectionLabel(stringResource(R.string.rs_advanced_settings))
            RsListTile(
                title = stringResource(R.string.settings_music_app),
                subtitle = musicLabel,
                trailing = stringResource(R.string.rs_change),
                onClick = { dialog = SettingsDialog.MUSIC },
            )
            RsListTile(
                title = stringResource(R.string.settings_font_size),
                subtitle = settings.fontSize.label,
                trailing = stringResource(R.string.rs_change),
                onClick = { dialog = SettingsDialog.FONT },
            )
            RsListTile(
                title = stringResource(R.string.rs_bike_connection),
                subtitle = stringResource(
                    if (state.connected) R.string.rs_connected else R.string.rs_not_connected,
                ),
                onClick = { vm.navigate(Route(AppScreen.CONNECTION)) },
            )
            RsListTile(
                title = stringResource(R.string.settings_about),
                subtitle = stringResource(R.string.about_version),
                onClick = { dialog = SettingsDialog.ABOUT },
            )
        }

        Spacer(Modifier.height(12.dp))
        RsReturnTile(onClick = vm::back)
        Spacer(Modifier.height(20.dp))
    }

    when (dialog) {
        SettingsDialog.MUSIC -> ChoiceDialog(
            title = stringResource(R.string.settings_music_app),
            options = buildList {
                add(stringResource(R.string.settings_music_auto) to settings.musicAppPackage.isBlank())
                state.musicApps.forEach { app ->
                    add(app.label to (settings.musicAppPackage == app.packageName))
                }
            },
            onDismiss = { dialog = null },
            onSelect = { index ->
                if (index == 0) {
                    vm.setMusicAppPackage("")
                } else {
                    state.musicApps.getOrNull(index - 1)?.let { vm.setMusicAppPackage(it.packageName) }
                }
                dialog = null
            },
        )

        SettingsDialog.MAP -> ChoiceDialog(
            title = stringResource(R.string.settings_nav_app),
            options = MapApp.entries.map { it.label to (settings.mapApp == it) },
            onDismiss = { dialog = null },
            onSelect = { index ->
                MapApp.entries.getOrNull(index)?.let { vm.setMapApp(it) }
                dialog = null
            },
        )

        SettingsDialog.VOICE -> ChoiceDialog(
            title = stringResource(R.string.rs_voice_feedback),
            options = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).map { speed ->
                String.format(Locale.US, "%.2fx", speed) to (settings.voiceSpeed == speed)
            },
            onDismiss = { dialog = null },
            onSelect = { index ->
                listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).getOrNull(index)?.let { vm.setVoiceSpeed(it) }
                dialog = null
            },
        )

        SettingsDialog.FONT -> ChoiceDialog(
            title = stringResource(R.string.settings_font_size),
            options = FontSizeSetting.entries.map { it.label to (settings.fontSize == it) },
            onDismiss = { dialog = null },
            onSelect = { index ->
                FontSizeSetting.entries.getOrNull(index)?.let { vm.setFontSize(it) }
                dialog = null
            },
        )

        SettingsDialog.ABOUT -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.settings_about)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.about_version),
                        fontSize = 16.sp,
                        color = HnessColors.TextSecondary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.app_subtitle),
                        fontSize = 14.sp,
                        color = HnessColors.TextSecondary,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { dialog = null }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )

        null -> Unit
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(HnessColors.Surface)
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
            color = HnessColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF04140C),
                checkedTrackColor = HnessColors.Mint,
                uncheckedThumbColor = HnessColors.TextSecondary,
                uncheckedTrackColor = HnessColors.SurfaceVariant,
            ),
        )
    }
}

@Composable
private fun ChoiceDialog(
    title: String,
    options: List<Pair<String, Boolean>>,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { index, (label, selected) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(index) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            fontSize = 17.sp,
                            color = if (selected) HnessColors.Mint else HnessColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Text(text = "✓", fontSize = 18.sp, color = HnessColors.Mint)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        },
    )
}
