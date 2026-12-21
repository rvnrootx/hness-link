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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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

/** RoadSync-style message screen: sender, body and dismiss/reply tiles. */
@Composable
fun MessageScreen(vm: HnessViewModel) {
    val state by vm.mainState.collectAsStateWithLifecycle()
    val active = state.assist.activeMessage
    var dismissedKeys by remember { mutableStateOf(setOf<Long>()) }
    var replyTo by remember { mutableStateOf<String?>(null) }
    var showReplies by remember { mutableStateOf(false) }

    val shownSms = state.unreadMessages.firstOrNull { it.timeMs !in dismissedKeys }
    val smsMode = active == null && shownSms != null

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

        if (active != null || smsMode) {
            val sender = active?.sender ?: shownSms?.sender.orEmpty()
            val body = active?.text ?: shownSms?.body.orEmpty()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                RsAvatar(name = sender)
                Spacer(Modifier.height(24.dp))
                Text(
                    text = sender.ifBlank { stringResource(R.string.comm_unknown) },
                    fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.rs_message_tag),
                    fontSize = 21.sp,
                    color = HnessColors.TextSecondary,
                )
                Spacer(Modifier.height(18.dp))
                Text(
                    text = body,
                    fontSize = 20.sp,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RsActionTile(
                    onClick = {
                        if (active != null) {
                            vm.dismissActiveMessage()
                        } else if (shownSms != null) {
                            dismissedKeys = dismissedKeys + shownSms.timeMs
                        }
                    },
                    modifier = Modifier.weight(1f),
                    containerColor = HnessColors.Surface,
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(HnessColors.Red),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.common_close),
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                RsActionTile(
                    onClick = {
                        replyTo = active?.sender ?: shownSms?.address
                        showReplies = true
                    },
                    modifier = Modifier.weight(1f),
                    containerColor = HnessColors.Green,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_reply),
                        contentDescription = stringResource(R.string.comm_open_reply),
                        tint = Color.White,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            RsReturnTile(
                onClick = {
                    if (active != null) vm.dismissActiveMessage()
                    vm.back()
                },
            )
        } else {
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
                        .size(150.dp)
                        .clip(CircleShape)
                        .background(HnessColors.Surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_message),
                        contentDescription = null,
                        tint = HnessColors.Blue,
                        modifier = Modifier.size(64.dp),
                    )
                }
                Spacer(Modifier.height(24.dp))
                Text(
                    text = stringResource(R.string.comm_no_messages),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HnessColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
            }
            RsReturnTile(onClick = vm::back)
        }
        Spacer(Modifier.height(20.dp))
    }

    if (showReplies) {
        AlertDialog(
            onDismissRequest = { showReplies = false },
            title = { Text(stringResource(R.string.comm_quick_reply)) },
            text = {
                Column {
                    state.favorites.quickReplies.filter { it.isNotBlank() }.forEach { reply ->
                        Text(
                            text = reply,
                            fontSize = 17.sp,
                            color = HnessColors.TextPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.sendQuickReply(replyTo.orEmpty(), reply)
                                    if (active != null) vm.dismissActiveMessage()
                                    shownSms?.let { dismissedKeys = dismissedKeys + it.timeMs }
                                    showReplies = false
                                }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReplies = false }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }
}
