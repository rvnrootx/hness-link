package com.hnesslink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.FontSizeSetting
import com.hnesslink.MapApp
import com.hnesslink.R
import com.hnesslink.ui.theme.HnessColors

private enum class SettingsDialog { MUSIC, MAP, FONT, WHATS_NEW, ABOUT }

private const val SETTINGS_ROW_COUNT = 8

/** Settings screen: map app, music app, font, network, screen, bike connection and About. */
@Composable
fun SettingsScreen(vm: HnessViewModel) {
    val state by vm.settingsState.collectAsStateWithLifecycle()
    val settings = state.settings
    val compact = LocalConfiguration.current.screenHeightDp < 480
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    var dialogSel by remember { mutableIntStateOf(0) }
    var selectedRow by remember { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    val density = LocalDensity.current

    val musicLabel = when {
        settings.musicAppPackage.isBlank() -> stringResource(R.string.settings_music_auto)
        else -> state.musicApps.firstOrNull { it.packageName == settings.musicAppPackage }?.label
            ?: settings.musicAppPackage
    }
    val autoMusicLabel = stringResource(R.string.settings_music_auto)
    val musicOptions = listOf(autoMusicLabel to settings.musicAppPackage.isBlank()) +
        state.musicApps.map { it.label to (settings.musicAppPackage == it.packageName) }
    val mapOptions = MapApp.entries.map { it.label to (settings.mapApp == it) }
    val fontOptions = FontSizeSetting.entries.map { it.label to (settings.fontSize == it) }

    fun openRow(row: Int) {
        when (row) {
            0 -> {
                dialogSel = MapApp.entries.indexOf(settings.mapApp).coerceAtLeast(0)
                dialog = SettingsDialog.MAP
            }
            1 -> {
                dialogSel = if (settings.musicAppPackage.isBlank()) {
                    0
                } else {
                    state.musicApps.indexOfFirst { it.packageName == settings.musicAppPackage }
                        .let { if (it < 0) 0 else it + 1 }
                }
                dialog = SettingsDialog.MUSIC
            }
            2 -> {
                dialogSel = FontSizeSetting.entries.indexOf(settings.fontSize).coerceAtLeast(0)
                dialog = SettingsDialog.FONT
            }
            3 -> vm.setNetworkEnabled(!settings.networkEnabled)
            4 -> vm.setKeepScreenOn(!settings.keepScreenOn)
            5 -> vm.navigate(Route(AppScreen.CONNECTION))
            6 -> {
                dialogSel = 0
                dialog = SettingsDialog.WHATS_NEW
            }
            7 -> {
                dialogSel = 0
                dialog = SettingsDialog.ABOUT
            }
        }
    }

    fun selectDialogOption(index: Int) {
        when (dialog) {
            SettingsDialog.MUSIC -> {
                if (index == 0) {
                    vm.setMusicAppPackage("")
                } else {
                    state.musicApps.getOrNull(index - 1)?.let { vm.setMusicAppPackage(it.packageName) }
                }
                dialog = null
            }
            SettingsDialog.MAP -> {
                MapApp.entries.getOrNull(index)?.let { vm.setMapApp(it) }
                dialog = null
            }
            SettingsDialog.FONT -> {
                FontSizeSetting.entries.getOrNull(index)?.let { vm.setFontSize(it) }
                dialog = null
            }
            SettingsDialog.WHATS_NEW -> dialog = null
            SettingsDialog.ABOUT -> dialog = null
            null -> Unit
        }
    }

    fun optionCount(): Int = when (dialog) {
        SettingsDialog.MUSIC -> musicOptions.size
        SettingsDialog.MAP -> mapOptions.size
        SettingsDialog.FONT -> fontOptions.size
        SettingsDialog.WHATS_NEW -> 1
        SettingsDialog.ABOUT -> 1
        null -> 0
    }

    val currentOnKey = rememberUpdatedState<(ScreenKeyEvent) -> Unit> { key ->
        if (dialog != null) {
            val count = optionCount()
            when (key) {
                ScreenKeyEvent.UP -> if (count > 0) dialogSel = (dialogSel - 1 + count) % count
                ScreenKeyEvent.DOWN -> if (count > 0) dialogSel = (dialogSel + 1) % count
                ScreenKeyEvent.ENTER -> selectDialogOption(dialogSel)
                ScreenKeyEvent.BACK -> dialog = null
            }
        } else {
            when (key) {
                ScreenKeyEvent.UP ->
                    selectedRow = (selectedRow - 1 + SETTINGS_ROW_COUNT) % SETTINGS_ROW_COUNT
                ScreenKeyEvent.DOWN ->
                    selectedRow = (selectedRow + 1) % SETTINGS_ROW_COUNT
                ScreenKeyEvent.ENTER -> openRow(selectedRow)
                ScreenKeyEvent.BACK -> vm.back()
            }
        }
    }
    LaunchedEffect(Unit) {
        vm.screenKeyEvents.collect { currentOnKey.value(it) }
    }
    LaunchedEffect(selectedRow) {
        try {
            scrollState.animateScrollTo((selectedRow * 88 * density.density).toInt())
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
            title = stringResource(R.string.rs_settings),
            onBack = vm::back,
            compact = compact,
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp)
                .padding(top = if (compact) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HnSectionLabel(stringResource(R.string.rs_quick_settings))
            HnListRow(
                title = stringResource(R.string.settings_nav_app),
                subtitle = settings.mapApp.label,
                trailing = stringResource(R.string.rs_change),
                selected = selectedRow == 0,
                onClick = { openRow(0) },
            )

            Spacer(Modifier.height(2.dp))
            HnSectionLabel(stringResource(R.string.rs_advanced_settings))
            HnListRow(
                title = stringResource(R.string.rs_active_player),
                subtitle = musicLabel,
                trailing = stringResource(R.string.rs_change),
                selected = selectedRow == 1,
                onClick = { openRow(1) },
            )
            HnListRow(
                title = stringResource(R.string.settings_font_size),
                subtitle = settings.fontSize.label,
                trailing = stringResource(R.string.rs_change),
                selected = selectedRow == 2,
                onClick = { openRow(2) },
            )
            HnToggleRow(
                title = stringResource(R.string.settings_network_access),
                subtitle = stringResource(
                    if (settings.networkEnabled) R.string.settings_network_on else R.string.settings_network_off,
                ),
                checked = settings.networkEnabled,
                onToggle = { openRow(3) },
                selected = selectedRow == 3,
            )
            HnToggleRow(
                title = stringResource(R.string.settings_keep_screen_on),
                subtitle = stringResource(
                    if (settings.keepScreenOn) {
                        R.string.settings_keep_screen_on_desc
                    } else {
                        R.string.settings_off
                    },
                ),
                checked = settings.keepScreenOn,
                onToggle = { openRow(4) },
                selected = selectedRow == 4,
            )
            HnListRow(
                title = stringResource(R.string.rs_bike_connection),
                subtitle = stringResource(
                    if (state.connected) R.string.rs_connected else R.string.rs_not_connected,
                ),
                selected = selectedRow == 5,
                onClick = { openRow(5) },
            )
            HnListRow(
                title = stringResource(R.string.settings_whats_new),
                subtitle = stringResource(R.string.whats_new_title),
                selected = selectedRow == 6,
                onClick = { openRow(6) },
            )
            HnListRow(
                title = stringResource(R.string.settings_about),
                subtitle = stringResource(R.string.about_version),
                selected = selectedRow == 7,
                onClick = { openRow(7) },
            )
            Text(
                text = stringResource(R.string.settings_battery_hint),
                fontSize = 15.sp,
                color = HnessColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
            Text(
                text = stringResource(R.string.settings_creator),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = HnessColors.Accent,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }

        Spacer(Modifier.height(8.dp))
        HnBackTile(
            onClick = vm::back,
            modifier = Modifier.padding(horizontal = 20.dp),
            height = if (compact) 56 else 64,
        )
        Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
    }

    when (dialog) {
        SettingsDialog.MUSIC -> ChoiceDialog(
            title = stringResource(R.string.rs_active_player),
            options = musicOptions,
            selectedIndex = dialogSel,
            onDismiss = { dialog = null },
            onSelect = { index ->
                dialogSel = index
                selectDialogOption(index)
            },
        )

        SettingsDialog.MAP -> ChoiceDialog(
            title = stringResource(R.string.settings_nav_app),
            options = mapOptions,
            selectedIndex = dialogSel,
            onDismiss = { dialog = null },
            onSelect = { index ->
                dialogSel = index
                selectDialogOption(index)
            },
        )

        SettingsDialog.FONT -> ChoiceDialog(
            title = stringResource(R.string.settings_font_size),
            options = fontOptions,
            selectedIndex = dialogSel,
            onDismiss = { dialog = null },
            onSelect = { index ->
                dialogSel = index
                selectDialogOption(index)
            },
        )

        SettingsDialog.WHATS_NEW -> AlertDialog(
            onDismissRequest = { dialog = null },
            containerColor = HnessColors.Surface,
            titleContentColor = HnessColors.TextPrimary,
            textContentColor = HnessColors.TextPrimary,
            title = { Text(stringResource(R.string.whats_new_title)) },
            text = {
                Text(
                    text = stringResource(R.string.whats_new_body),
                    fontSize = 17.sp,
                    lineHeight = 26.sp,
                    color = HnessColors.TextPrimary,
                )
            },
            confirmButton = {
                TextButton(onClick = { dialog = null }) {
                    Text(stringResource(R.string.common_close), color = HnessColors.Accent)
                }
            },
        )

        SettingsDialog.ABOUT -> AlertDialog(
            onDismissRequest = { dialog = null },
            containerColor = HnessColors.Surface,
            titleContentColor = HnessColors.TextPrimary,
            textContentColor = HnessColors.TextPrimary,
            title = { Text(stringResource(R.string.settings_about)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = HnessColors.TextPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.about_version),
                        fontSize = 17.sp,
                        color = HnessColors.TextSecondary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.app_subtitle),
                        fontSize = 16.sp,
                        color = HnessColors.TextSecondary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.about_creator),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = HnessColors.Accent,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { dialog = null }) {
                    Text(stringResource(R.string.common_close), color = HnessColors.Accent)
                }
            },
        )

        null -> Unit
    }
}

@Composable
private fun ChoiceDialog(
    title: String,
    options: List<Pair<String, Boolean>>,
    selectedIndex: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HnessColors.Surface,
        titleContentColor = HnessColors.TextPrimary,
        textContentColor = HnessColors.TextPrimary,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                options.forEachIndexed { index, (label, selected) ->
                    val rowSelected = selectedIndex == index
                    val shape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(
                                if (rowSelected) HnessColors.SelectedSurface else Color.Transparent,
                            )
                            .then(
                                if (rowSelected) {
                                    Modifier.border(2.dp, HnessColors.Accent, shape)
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { onSelect(index) }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            fontSize = 18.sp,
                            fontWeight = if (rowSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = when {
                                rowSelected || selected -> HnessColors.Accent
                                else -> HnessColors.TextPrimary
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Text(text = "✓", fontSize = 19.sp, color = HnessColors.Accent)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close), color = HnessColors.Accent)
            }
        },
    )
}
