package com.hermeswebui.android.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R

internal class RoomActions(
    val onBack: () -> Unit,
    val onDraft: (String) -> Unit,
    val onSend: () -> Unit,
    val onResend: (String) -> Unit,
    val onWithdraw: (String) -> Unit,
    val onRetry: () -> Unit,
    val onOpenApp: () -> Unit,
    val onStop: () -> Unit = {},
    val onContinue: () -> Unit = {},
    val onRetryTask: (RoomRetryAction) -> Unit = {},
    val onApproveTask: (RoomApprovalAction, Boolean) -> Unit = { _, _ -> },
    val onNoticeShown: () -> Unit,
)

/** What the room pane shows: the rooms' state and the open room's unsent text. */
internal data class RoomScreenModel(val state: RoomState, val draft: String, val actions: RoomActions)

/**
 * One bot group chat: its log, newest at the bottom, and a field to write to every bot in it. The bots'
 * words may come from another machine, so pictures and files they name are not fetched.
 */
@Composable
internal fun ColumnScope.RoomPane(model: RoomScreenModel) {
    val state = model.state
    val actions = model.actions
    val view = state.open
    var showMembers by remember { mutableStateOf(false) }
    val driverState = view?.driverState ?: RoomDriverState()
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 14.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.chat_list_cd), onClick = actions.onBack)
        Column(Modifier.padding(start = 4.dp).weight(1f)) {
            Text(view?.room?.name ?: stringResource(R.string.room_title_default), style = RoseType.Body.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (label, color) = linkLabel(state.link)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(color, blinking = AssistantCommon.isLinkConnecting(state.link))
                Text(listOfNotNull(label, view?.room?.members?.joinToString(", ") { it.name }?.takeIf { it.isNotEmpty() }).joinToString(" · "),
                    style = RoseType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
            }
        }
        if (driverState.working) {
            PillButton(stringResource(R.string.room_control_stop), filled = false, modifier = Modifier.padding(end = 4.dp), onClick = actions.onStop)
        }
        if (view != null) {
            RoundIcon(Icons.Rounded.Group, stringResource(R.string.room_members_cd)) { showMembers = true }
        }
    }
    if (showMembers && view != null) {
        RoomMembersSheet(members = view.room.members, onDismiss = { showMembers = false })
    }
    Banner(state.link, onOpenApp = actions.onOpenApp, onRetry = actions.onRetry, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp))
    Notice(state.notice, actions.onNoticeShown)
    val messages = view?.messages.orEmpty()
    val pending = state.pending
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var follow by remember(view?.room?.id) { mutableStateOf(true) }
    var unseen by remember(view?.room?.id) { mutableStateOf(false) }
    var previousCount by remember(view?.room?.id) { mutableIntStateOf(0) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress to list.canScrollForward }.collect { (dragging, canForward) ->
            if (dragging && canForward) follow = false
            else if (!canForward) {
                follow = true
                unseen = false
            }
        }
    }
    // Only auto-scroll when the user is following the bottom (or on initial load).
    val total = messages.size + pending.size
    LaunchedEffect(total) {
        val last = total - 1
        if (last >= 0) {
            if (follow || previousCount == 0) {
                list.animateScrollToItem(last)
                unseen = false
            } else if (total > previousCount) {
                unseen = true
            }
        }
        previousCount = total
    }
    Box(Modifier.weight(1f).padding(horizontal = 20.dp)) {
        when {
            view == null -> EmptyState(stringResource(R.string.room_not_found))
            messages.isEmpty() && pending.isEmpty() && view.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ThinkingIndicator() }
            messages.isEmpty() && pending.isEmpty() -> EmptyState(stringResource(R.string.room_empty))
            else -> LazyColumn(state = list, contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxSize()) {
                items(messages, key = { "m${it.seq}" }, contentType = { "message" }) { RoomMessageItem(it) }
                items(pending, key = { "p${it.eventId}" }, contentType = { "pending" }) { PendingItem(it, actions) }
            }
        }
        if (!follow && total > 0) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)) {
                PillButton(
                    label = stringResource(if (unseen) R.string.room_jump_latest else R.string.room_jump_bottom),
                    filled = unseen,
                    icon = Icons.Rounded.KeyboardArrowDown,
                ) {
                    follow = true
                    unseen = false
                    val last = total - 1
                    if (last >= 0) scope.launch { list.animateScrollToItem(last) }
                }
            }
        }
    }
    val waiting = pending.isNotEmpty()
    val noDriver = state.driver == false
    if (view != null && (driverState.approvals.isNotEmpty() || driverState.retries.isNotEmpty() || view.pausedDiscussionEventId != null)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            driverState.approvals.forEach { approval ->
                val memberName = view.room.members.firstOrNull { it.id == approval.memberId }?.name ?: approval.memberId
                RoomApprovalCard(memberName, approval, actions.onApproveTask)
            }
            driverState.retries.forEach { retry ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Rose.Soft)
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        retry.label ?: stringResource(R.string.room_control_retry_title),
                        style = RoseType.Body.copy(fontSize = 14.sp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    PillButton(stringResource(R.string.room_control_retry), filled = true) { actions.onRetryTask(retry) }
                }
            }
            if (view.pausedDiscussionEventId != null) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Rose.Soft)
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.room_control_continue_title),
                        style = RoseType.Body.copy(fontSize = 14.sp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    PillButton(stringResource(R.string.room_control_continue), filled = true, onClick = actions.onContinue)
                }
            }
        }
    }
    if (noDriver) Text(stringResource(R.string.room_no_driver), style = RoseType.Label,
        modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 6.dp))
    RoomComposer(model.draft, enabled = view != null && !waiting && !noDriver, actions)
}

@Composable
private fun RoomApprovalCard(memberName: String, approval: RoomApprovalAction, onApprove: (RoomApprovalAction, Boolean) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Rose.Field)
            .border(1.dp, Rose.Rose, RoundedCornerShape(24.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("@$memberName · ${stringResource(R.string.assistant_approval_title)}", style = RoseType.Body.copy(fontWeight = FontWeight.Bold, fontSize = 14.5.sp))
        (approval.command ?: approval.description ?: approval.toolName)?.let { detail ->
            Text(
                detail,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = Rose.Text,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Rose.Soft).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.assistant_approval_deny), filled = false, modifier = Modifier.weight(1f)) { onApprove(approval, false) }
            PillButton(stringResource(R.string.assistant_approval_allow_once), filled = true, modifier = Modifier.weight(1f)) { onApprove(approval, true) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoomMembersSheet(members: List<RoomMember>, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        containerColor = Rose.Panel,
        scrimColor = Rose.Scrim,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.room_members_title, members.size), style = RoseType.Body.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
            if (members.isEmpty()) {
                Text(stringResource(R.string.room_members_empty), style = RoseType.Label)
            } else {
                members.forEach { member ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
                            .background(Rose.Soft).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(member.name, style = RoseType.Body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            member.profile?.takeIf { it != member.name }?.let { profile ->
                                Text("@$profile", style = RoseType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Text(stringResource(R.string.room_members_readonly_note), style = RoseType.Meta, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun RoomMessageItem(message: RoomMessage) {
    if (message.mine) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            Box(Modifier.widthIn(max = 320.dp)) { QuestionBubble(message.text, maxLines = 12) }
        }
        return
    }
    Column {
        Text(message.author ?: stringResource(R.string.room_author_default), style = RoseType.Label.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Rose.ChipText),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
        Answer(message.text, writing = false, showMedia = false)
    }
}

/** A message of this phone the log does not show yet: sending, or unconfirmed with Retry. */
@Composable
private fun PendingItem(outgoing: RoomOutgoing, actions: RoomActions) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.widthIn(max = 320.dp).alpha(0.6f)) { QuestionBubble(outgoing.text, maxLines = 12) }
        if (outgoing.sending) Text(stringResource(R.string.room_outgoing_sending), style = RoseType.Meta)
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.room_outgoing_unconfirmed), style = RoseType.Meta)
            PillButton(stringResource(R.string.room_outgoing_resend), filled = true) { actions.onResend(outgoing.eventId) }
            PillButton(stringResource(R.string.room_outgoing_withdraw), filled = false) { actions.onWithdraw(outgoing.eventId) }
        }
    }
}

@Composable
private fun RoomComposer(draft: String, enabled: Boolean, actions: RoomActions) {
    val ready = enabled && draft.isNotBlank()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).clip(RoundedCornerShape(26.dp)).background(Rose.Field)
            .border(1.dp, Rose.Border, RoundedCornerShape(26.dp)).padding(start = 18.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).heightIn(min = 40.dp).padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (draft.isEmpty()) Text(stringResource(R.string.room_composer_hint), style = RoseType.Body.copy(fontSize = 15.5.sp, color = Rose.Muted))
            BasicTextField(
                draft, actions.onDraft, enabled = enabled, maxLines = 6,
                textStyle = RoseType.Body.copy(fontSize = 15.5.sp), cursorBrush = SolidColor(Rose.Deep),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Box(Modifier.alpha(if (ready) 1f else 0.4f)) {
            RoundIcon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.room_send_cd), primary = true) { if (ready) actions.onSend() }
        }
    }
}
