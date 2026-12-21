package com.hnesslink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.AppSettings
import com.hnesslink.CrashSensitivity
import com.hnesslink.FontSizeSetting
import com.hnesslink.MapApp
import com.hnesslink.R
import com.hnesslink.ble.ConnectionPhase
import com.hnesslink.crash.SosSender
import com.hnesslink.data.FavoriteContact
import com.hnesslink.data.FavoritePlace
import com.hnesslink.data.FavoritesState
import com.hnesslink.ui.theme.HnessColors
import java.util.Locale

/** RoadSync-style sectioned settings screen. */
@Composable
fun SettingsScreen(vm: HnessViewModel) {
    val state by vm.settingsState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val s = state.settings

    LaunchedEffect(Unit) { vm.refreshSettingsExtras() }

    var status by remember { mutableStateOf<String?>(null) }
    var editPlace by remember { mutableStateOf<FavoritePlace?>(null) }
    var addingPlace by remember { mutableStateOf(false) }
    var editContact by remember { mutableStateOf<FavoriteContact?>(null) }
    var addingContact by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    val resetDone = stringResource(R.string.settings_reset_done)
    val maxReached = stringResource(R.string.settings_max_reached)
    val clearedText = stringResource(R.string.settings_cleared)
    val exportDoneFmt = stringResource(R.string.settings_export_all_done, state.totalTrips)
    val exportNone = stringResource(R.string.settings_export_all_none)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        HnessTopBar(
            title = stringResource(R.string.settings_title),
            connected = state.connected,
            onBack = vm::back,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            status?.let { text ->
                item(key = "status") {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = HnessColors.Connected,
                    )
                }
            }

            // --------------------------------------------------------- Bike
            item(key = "bike") {
                SettingsCard(R.string.settings_bike) {
                    SettingValueRow(
                        label = stringResource(R.string.settings_connection_status),
                        value = connectionLabel(state.phase),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                vm.stopSession()
                                vm.resetTo(Route(AppScreen.CONNECTION))
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.settings_repair), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                vm.resetPairing()
                                status = resetDone
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.settings_reset), maxLines = 1)
                        }
                    }
                }
            }

            // --------------------------------------------------- Navigation
            item(key = "navigation") {
                SettingsCard(R.string.settings_navigation) {
                    SectionLabel(stringResource(R.string.settings_nav_app))
                    MapApp.entries.forEach { option ->
                        RadioRow(
                            label = option.label,
                            selected = s.mapApp == option,
                            onClick = { vm.setMapApp(option) },
                        )
                    }
                    SectionLabel(
                        stringResource(R.string.settings_voice_speed) + "  " +
                            String.format(Locale.US, "%.1fx", s.voiceSpeed),
                    )
                    Slider(
                        value = s.voiceSpeed,
                        onValueChange = vm::setVoiceSpeed,
                        valueRange = 0.5f..2.0f,
                        steps = 14,
                    )
                    SectionLabel(
                        stringResource(R.string.settings_turn_threshold) + "  ${s.turnThresholdM} m",
                    )
                    Slider(
                        value = s.turnThresholdM.toFloat(),
                        onValueChange = { vm.setTurnThreshold(it.toInt()) },
                        valueRange = 50f..1000f,
                        steps = 18,
                    )
                }
            }

            // -------------------------------------------- Favorites: places
            item(key = "places") {
                SettingsCard(R.string.settings_places) {
                    state.favorites.places.forEach { place ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = place.name.ifBlank { place.address },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val detail = when {
                                    place.lat != null && place.lon != null && place.address.isBlank() ->
                                        "${place.lat}, ${place.lon}"
                                    place.name.isNotBlank() -> place.address
                                    else -> ""
                                }
                                if (detail.isNotBlank()) {
                                    Text(
                                        text = detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            IconButton(onClick = { editPlace = place }) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = stringResource(R.string.common_edit),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(onClick = {
                                vm.updatePlaces(state.favorites.places.filterNot { it.id == place.id })
                            }) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.common_remove),
                                    tint = HnessColors.Disconnected,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    if (state.favorites.places.size < FavoritesState.MAX_PLACES) {
                        TextButton(onClick = { addingPlace = true }) {
                            Text(stringResource(R.string.settings_add_place))
                        }
                    } else {
                        Text(
                            text = maxReached,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // ------------------------------------------ Favorites: contacts
            item(key = "contacts") {
                SettingsCard(R.string.settings_contacts) {
                    if (state.favorites.contacts.isEmpty()) {
                        Text(
                            text = stringResource(R.string.safety_contact_none),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.favorites.contacts.forEach { contact ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = contact.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = contact.phone,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { editContact = contact }) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = stringResource(R.string.common_edit),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(onClick = {
                                vm.updateContacts(state.favorites.contacts.filterNot { it.id == contact.id })
                            }) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.common_remove),
                                    tint = HnessColors.Disconnected,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    if (state.favorites.contacts.size < FavoritesState.MAX_CONTACTS) {
                        TextButton(onClick = { addingContact = true }) {
                            Text(stringResource(R.string.settings_add_contact))
                        }
                    } else {
                        Text(
                            text = maxReached,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // ---------------------------------------------- Quick replies
            item(key = "quick_replies") {
                SettingsCard(R.string.settings_quick_replies) {
                    for (i in 0 until 5) {
                        val value = state.favorites.quickReplies.getOrElse(i) { "" }
                        OutlinedTextField(
                            value = value,
                            onValueChange = { newText ->
                                val list = MutableList(5) { idx ->
                                    state.favorites.quickReplies.getOrElse(idx) { "" }
                                }
                                list[i] = newText
                                vm.updateQuickReplies(list)
                            },
                            label = { Text((i + 1).toString()) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // ------------------------------------------------------- Music
            item(key = "music") {
                SettingsCard(R.string.settings_music) {
                    SectionLabel(stringResource(R.string.settings_music_app))
                    RadioRow(
                        label = stringResource(R.string.settings_music_auto),
                        selected = s.musicAppPackage.isBlank(),
                        onClick = { vm.setMusicAppPackage("") },
                    )
                    state.musicApps.forEach { app ->
                        RadioRow(
                            label = "${app.label} (${app.packageName})",
                            selected = s.musicAppPackage == app.packageName,
                            onClick = { vm.setMusicAppPackage(app.packageName) },
                        )
                    }
                }
            }

            // ------------------------------------------------------ Volume
            item(key = "volume") {
                SettingsCard(R.string.settings_volume) {
                    var volume by remember { mutableStateOf(vm.mediaVolume()) }
                    val maxVolume = volume.second.coerceAtLeast(1)
                    SectionLabel(
                        stringResource(R.string.settings_volume_level) + ": ${volume.first} / $maxVolume",
                    )
                    Slider(
                        value = volume.first.toFloat(),
                        onValueChange = { value ->
                            val level = value.toInt()
                            volume = level to volume.second
                            vm.setMediaVolume(level)
                        },
                        valueRange = 0f..maxVolume.toFloat(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.settings_mute),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = s.muteVolume,
                            onCheckedChange = { muted ->
                                vm.applyMute(muted)
                                volume = vm.mediaVolume()
                            },
                        )
                    }
                }
            }

            // ------------------------------------------------------ Safety
            item(key = "safety") {
                SettingsCard(R.string.settings_safety) {
                    var contactText by remember(s.emergencyContact) {
                        mutableStateOf(s.emergencyContact)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = contactText,
                            onValueChange = { contactText = it },
                            label = { Text(stringResource(R.string.safety_phone_hint)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { vm.setEmergencyContact(contactText) },
                            enabled = contactText.isBlank() || SosSender.isValidPhoneNumber(contactText),
                        ) {
                            Text(stringResource(R.string.common_save))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.safety_crash),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = s.crashDetectionEnabled,
                            onCheckedChange = vm::setCrashDetection,
                        )
                    }
                    SectionLabel(stringResource(R.string.settings_sensitivity))
                    CrashSensitivity.entries.forEach { option ->
                        RadioRow(
                            label = option.label,
                            selected = s.crashSensitivity == option,
                            onClick = { vm.setCrashSensitivity(option) },
                        )
                    }
                }
            }

            // --------------------------------------------------------- OBD
            item(key = "obd") {
                SettingsCard(R.string.settings_obd) {
                    SectionLabel(stringResource(R.string.settings_obd_device))
                    RadioRow(
                        label = stringResource(R.string.settings_obd_none),
                        selected = s.obdDeviceAddress.isBlank(),
                        onClick = { vm.setObdDeviceAddress("") },
                    )
                    if (state.pairedDevices.isEmpty()) {
                        Text(
                            text = stringResource(R.string.settings_no_paired),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.pairedDevices.forEach { device ->
                        RadioRow(
                            label = "${device.name} (${device.address})",
                            selected = s.obdDeviceAddress == device.address,
                            onClick = { vm.setObdDeviceAddress(device.address) },
                        )
                    }
                    SectionLabel(stringResource(R.string.settings_obd_poll))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1000, 2000, 5000).forEach { ms ->
                            SelectChip(
                                label = "${ms / 1000}s",
                                selected = s.obdPollMs == ms,
                                onClick = { vm.setObdPollMs(ms) },
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.settings_obd_auto),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = s.obdAutoScan,
                            onCheckedChange = vm::setObdAutoScan,
                        )
                    }
                }
            }

            // ----------------------------------------------------- Display
            item(key = "display") {
                SettingsCard(R.string.settings_display) {
                    SettingValueRow(
                        label = stringResource(R.string.settings_theme),
                        value = stringResource(R.string.settings_theme_dark),
                    )
                    SectionLabel(stringResource(R.string.settings_font_size))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            FontSizeSetting.SMALL to R.string.settings_font_small,
                            FontSizeSetting.NORMAL to R.string.settings_font_normal,
                            FontSizeSetting.LARGE to R.string.settings_font_large,
                        ).forEach { (option, labelRes) ->
                            SelectChip(
                                label = stringResource(labelRes),
                                selected = s.fontSize == option,
                                onClick = { vm.setFontSize(option) },
                            )
                        }
                    }
                    SectionLabel(stringResource(R.string.settings_card_order))
                    s.cardOrder.forEachIndexed { index, id ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = cardTitle(id),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { vm.moveCard(id, -1) },
                                enabled = index > 0,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowUp,
                                    contentDescription = stringResource(R.string.settings_card_up),
                                )
                            }
                            IconButton(
                                onClick = { vm.moveCard(id, 1) },
                                enabled = index < s.cardOrder.lastIndex,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowDown,
                                    contentDescription = stringResource(R.string.settings_card_down),
                                )
                            }
                        }
                    }
                }
            }

            // -------------------------------------------------------- Data
            item(key = "data") {
                SettingsCard(R.string.settings_data) {
                    Button(
                        onClick = {
                            vm.exportAllTrips()
                            status = if (state.totalTrips > 0) exportDoneFmt else exportNone
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.settings_export_all))
                    }
                    OutlinedButton(
                        onClick = { showClearDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_clear_all),
                            color = HnessColors.Disconnected,
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.settings_storage,
                            Formatters.storage(state.storageBytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // ------------------------------------------------------- About
            item(key = "about") {
                SettingsCard(R.string.settings_about) {
                    SettingValueRow(
                        label = stringResource(R.string.app_name),
                        value = stringResource(R.string.about_version),
                    )
                    Text(
                        text = stringResource(R.string.app_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { vm.navigate(Route(AppScreen.DEBUG)) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.settings_debug_log))
                    }
                }
            }
        }
    }

    // ------------------------------------------------------ Place dialog
    if (addingPlace || editPlace != null) {
        val original = editPlace
        var name by remember(original, addingPlace) { mutableStateOf(original?.name.orEmpty()) }
        var address by remember(original, addingPlace) {
            mutableStateOf(
                original?.let {
                    if (it.lat != null && it.lon != null) "${it.lat}, ${it.lon}" else it.address
                }.orEmpty(),
            )
        }
        AlertDialog(
            onDismissRequest = {
                addingPlace = false
                editPlace = null
            },
            title = {
                Text(stringResource(if (original == null) R.string.settings_add_place else R.string.common_edit))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.settings_place_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text(stringResource(R.string.settings_place_address)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = address.trim()
                        val coords = parseCoords(trimmed)
                        val place = if (original != null) {
                            original.copy(
                                name = name.trim(),
                                address = if (coords != null) "" else trimmed,
                                lat = coords?.first,
                                lon = coords?.second,
                            )
                        } else {
                            FavoritePlace(
                                id = "p" + System.currentTimeMillis(),
                                name = name.trim(),
                                address = if (coords != null) "" else trimmed,
                                lat = coords?.first,
                                lon = coords?.second,
                            )
                        }
                        val list = state.favorites.places.toMutableList()
                        val index = list.indexOfFirst { it.id == place.id }
                        if (index >= 0) {
                            list[index] = place
                        } else if (list.size < FavoritesState.MAX_PLACES) {
                            list.add(place)
                        }
                        vm.updatePlaces(list)
                        addingPlace = false
                        editPlace = null
                    },
                    enabled = name.isNotBlank() || address.isNotBlank(),
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    addingPlace = false
                    editPlace = null
                }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    // ---------------------------------------------------- Contact dialog
    if (addingContact || editContact != null) {
        val original = editContact
        var name by remember(original, addingContact) { mutableStateOf(original?.name.orEmpty()) }
        var phone by remember(original, addingContact) { mutableStateOf(original?.phone.orEmpty()) }
        AlertDialog(
            onDismissRequest = {
                addingContact = false
                editContact = null
            },
            title = {
                Text(
                    stringResource(
                        if (original == null) R.string.settings_add_contact else R.string.common_edit,
                    ),
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.settings_contact_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text(stringResource(R.string.settings_contact_phone)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val contact = if (original != null) {
                            original.copy(name = name.trim(), phone = phone.trim())
                        } else {
                            FavoriteContact(
                                id = "c" + System.currentTimeMillis(),
                                name = name.trim(),
                                phone = phone.trim(),
                            )
                        }
                        val list = state.favorites.contacts.toMutableList()
                        val index = list.indexOfFirst { it.id == contact.id }
                        if (index >= 0) {
                            list[index] = contact
                        } else if (list.size < FavoritesState.MAX_CONTACTS) {
                            list.add(contact)
                        }
                        vm.updateContacts(list)
                        addingContact = false
                        editContact = null
                    },
                    enabled = name.isNotBlank() && phone.isNotBlank(),
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    addingContact = false
                    editContact = null
                }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.settings_clear_title)) },
            text = { Text(stringResource(R.string.settings_clear_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearDialog = false
                    vm.clearAllData()
                    status = clearedText
                }) {
                    Text(
                        text = stringResource(R.string.settings_clear_all),
                        color = HnessColors.Disconnected,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun SettingsCard(titleRes: Int, content: @Composable ColumnScope.() -> Unit) {
    HnessCard {
        CardHeader(title = stringResource(titleRes))
        content()
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SelectChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = HnessColors.Red,
            selectedLabelColor = Color.White,
        ),
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

@Composable
private fun SettingValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun connectionLabel(phase: ConnectionPhase): String = stringResource(
    when (phase) {
        ConnectionPhase.Idle -> R.string.conn_idle
        ConnectionPhase.Scanning -> R.string.conn_searching
        ConnectionPhase.Connecting -> R.string.conn_connecting
        ConnectionPhase.Discovering -> R.string.conn_setup
        ConnectionPhase.Connected -> R.string.conn_connected
        ConnectionPhase.Reconnecting -> R.string.conn_reconnecting
        ConnectionPhase.Disconnected -> R.string.conn_idle
    },
)

@Composable
private fun cardTitle(id: String): String = stringResource(
    when (id) {
        AppSettings.CARD_NAV -> R.string.card_nav
        AppSettings.CARD_MUSIC -> R.string.card_music
        AppSettings.CARD_WEATHER -> R.string.card_weather
        AppSettings.CARD_COMM -> R.string.card_comm
        AppSettings.CARD_RIDE -> R.string.card_ride
        AppSettings.CARD_OBD -> R.string.card_obd
        AppSettings.CARD_SAFETY -> R.string.card_safety
        AppSettings.CARD_SERVICE -> R.string.card_service
        else -> R.string.app_name
    },
)

/** Parses "lat, lon" into a coordinate pair, or returns null for plain addresses. */
private fun parseCoords(text: String): Pair<Double, Double>? {
    val match = Regex("^\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)\\s*$").find(text)
        ?: return null
    val lat = match.groupValues[1].toDoubleOrNull() ?: return null
    val lon = match.groupValues[2].toDoubleOrNull() ?: return null
    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
    return lat to lon
}
