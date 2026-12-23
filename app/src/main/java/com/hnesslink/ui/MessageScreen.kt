package com.hnesslink.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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

/** Message screen: one unread message at a time, with Dismiss and Reply. */
@Composable
fun MessageScreen(vm: HnessViewModel) {
    val state by vm.mainState.collectAsStateWithLifecycle()
    val active = state.assist.activeMessage
    var dismissedKeys by remember { mutableStateOf(setOf<Long>()) }
    var smsSelected by remember { mutableIntStateOf(0) }
    var replyTo by remember { mutableStateOf<String?>(null) }
    var showReplies by remember { mutableStateOf(false) }
    var replySel by remember { mutableIntStateOf(0) }
    val compact = LocalConfiguration.current.screenHeightDp < 480

    val visibleSms = state.unreadMessages.filter { it.timeMs !in dismissedKeys }
    val smsMode = active == null && visibleSms.isNotEmpty()
    val safeSmsIndex = if (visibleSms.isEmpty()) 0 else smsSelected.coerceIn(0, visibleSms.size - 1)
    val shownSms = visibleSms.getOrNull(safeSmsIndex)
    val replies = state.favorites.quickReplies.filter { it.isNotBlank() }
    val safeReplyIndex = if (replies.isEmpty()) 0 else replySel.coerceIn(0, replies.size - 1)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { vm.refreshSystemState() }

    LaunchedEffect(Unit) {
        val missing = listOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
        ).filter { !vm.hasPermission(it) }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
        vm.refreshRecent()
    }

    fun openReplyPicker(to: String?) {
        replyTo = to
        replySel = 0
        showReplies = true
    }

    fun dismissCurrent() {
        if (active != null) {
            vm.dismissActiveMessage()
        } else if (shownSms != null) {
            dismissedKeys = dismissedKeys + shownSms.timeMs
            smsSelected = 0
        }
    }

    fun sendSelectedReply() {
        val reply = replies.getOrNull(safeReplyIndex) ?: return
        vm.sendQuickReply(replyTo.orEmpty(), reply)
        if (active != null) vm.dismissActiveMessage()
        shownSms?.let { dismissedKeys = dismissedKeys + it.timeMs }
        showReplies = false
    }

    val currentOnKey = rememberUpdatedState<(ScreenKeyEvent) -> Unit> { key ->
        when {
            showReplies -> when (key) {
                ScreenKeyEvent.UP -> if (replies.isNotEmpty()) {
                    replySel = (safeReplyIndex - 1 + replies.size) % replies.size
                }
                ScreenKeyEvent.DOWN -> if (replies.isNotEmpty()) {
                    replySel = (safeReplyIndex + 1) % replies.size
                }
                ScreenKeyEvent.ENTER -> sendSelectedReply()
                ScreenKeyEvent.BACK -> showReplies = false
            }

            active != null -> when (key) {
                ScreenKeyEvent.ENTER -> openReplyPicker(active.sender)
                ScreenKeyEvent.BACK -> vm.dismissActiveMessage()
                else -> Unit
            }

            smsMode -> when (key) {
                ScreenKeyEvent.UP -> if (visibleSms.size > 1) {
                    smsSelected = (safeSmsIndex - 1 + visibleSms.size) % visibleSms.size
                }
                ScreenKeyEvent.DOWN -> if (visibleSms.size > 1) {
                    smsSelected = (safeSmsIndex + 1) % visibleSms.size
                }
                ScreenKeyEvent.ENTER -> openReplyPicker(shownSms?.address)
                ScreenKeyEvent.BACK -> {
                    shownSms?.let { dismissedKeys = dismissedKeys + it.timeMs }
                    smsSelected = 0
                }
            }

            else -> if (key == ScreenKeyEvent.BACK) vm.back()
        }
    }
    LaunchedEffect(Unit) {
        vm.screenKeyEvents.collect { currentOnKey.value(it) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HnessColors.Background)
            .statusBarsPadding(),
    ) {
        HnHeader(
            title = stringResource(R.string.rs_message),
            onBack = vm::back,
            compact = compact,
        )

        if (active != null || smsMode) {
            val sender = active?.sender ?: shownSms?.sender.orEmpty()
            val body = active?.text ?: shownSms?.body.orEmpty()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                HnAvatar(name = sender, size = if (compact) 80 else 108)
                Spacer(Modifier.height(if (compact) 8.dp else 18.dp))
                Text(
                    text = sender.ifBlank { stringResource(R.string.comm_unknown) },
                    fontSize = if (compact) 25.sp else 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.rs_message_tag) +
                        if (visibleSms.size > 1) "  ${safeSmsIndex + 1}/${visibleSms.size}" else "",
                    fontSize = 18.sp,
                    color = HnessColors.TextSecondary,
                )
                Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
                Text(
                    text = body,
                    fontSize = if (compact) 19.sp else 21.sp,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HnActionButton(
                    onClick = { dismissCurrent() },
                    modifier = Modifier.weight(1f),
                    containerColor = HnessColors.SurfaceVariant,
                    height = if (compact) 72 else 92,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = null,
                            tint = HnessColors.TextPrimary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.comm_dismiss),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = HnessColors.TextPrimary,
                        )
                    }
                }
                HnActionButton(
                    onClick = { openReplyPicker(active?.sender ?: shownSms?.address) },
                    modifier = Modifier.weight(1f),
                    containerColor = HnessColors.Accent,
                    height = if (compact) 72 else 92,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_reply),
                            contentDescription = null,
                            tint = HnessColors.OnAccent,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.comm_open_reply),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = HnessColors.OnAccent,
                        )
                    }
                }
            }
            Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
            HnBackTile(
                onClick = {
                    if (active != null) vm.dismissActiveMessage()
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(if (compact) 84.dp else 108.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(HnessColors.Surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_message),
                        contentDescription = null,
                        tint = HnessColors.Accent,
                        modifier = Modifier.size(if (compact) 42.dp else 54.dp),
                    )
                }
                Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
                Text(
                    text = stringResource(R.string.comm_no_messages),
                    fontSize = if (compact) 24.sp else 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
            }
            HnBackTile(
                onClick = vm::back,
                modifier = Modifier.padding(horizontal = 20.dp),
                height = if (compact) 56 else 64,
            )
        }
        Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
    }

    if (showReplies) {
        AlertDialog(
            onDismissRequest = { showReplies = false },
            containerColor = HnessColors.Surface,
            titleContentColor = HnessColors.TextPrimary,
            textContentColor = HnessColors.TextPrimary,
            title = { Text(stringResource(R.string.comm_quick_reply)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    replies.forEachIndexed { index, reply ->
                        Text(
                            text = reply,
                            fontSize = 18.sp,
                            color = if (index == safeReplyIndex) HnessColors.Accent else HnessColors.TextPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (index == safeReplyIndex) HnessColors.SelectedSurface else Color.Transparent,
                                )
                                .clickable {
                                    vm.sendQuickReply(replyTo.orEmpty(), reply)
                                    if (active != null) vm.dismissActiveMessage()
                                    shownSms?.let { dismissedKeys = dismissedKeys + it.timeMs }
                                    showReplies = false
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReplies = false }) {
                    Text(stringResource(R.string.common_close), color = HnessColors.Accent)
                }
            },
        )
    }
}
