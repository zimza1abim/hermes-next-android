package com.hermeswebui.android.assistant

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R
import kotlinx.coroutines.launch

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
    /** Opens a bot's own page, by its profile. */
    val onBot: ((String) -> Unit)? = null,
    /** Downloads a file that went with a message; the last one is told how that goes. */
    val onFile: ((RoomMessage, RoomFile, (String) -> Unit) -> Unit)? = null,
    /** Lets the user pick photos, or files when it is not true, for the message; null where nothing can be picked. */
    val onPick: ((photos: Boolean) -> Unit)? = null,
    val onTakeOut: (String) -> Unit = {},
)

/** What the room pane shows: the rooms' state and the open room's unsent text. */
internal data class RoomScreenModel(val state: RoomState, val draft: String, val actions: RoomActions, val files: List<RoomUpload> = emptyList())

/**
 * One bot group chat: its log, newest at the bottom, and a field to write to every bot in it. The bots'
 * words may come from another machine: pictures and files are fetched only for the bots of this server.
 */
@Composable
internal fun RoomPane(
    model: RoomScreenModel,
    profiles: List<ProfileRow> = emptyList(),
    avatar: (String) -> ImageBitmap? = { null },
    pinned: Boolean = false,
    onPin: (Boolean) -> Unit = {},
) {
    val state = model.state
    val actions = model.actions
    val view = state.open
    var showMembers by remember { mutableStateOf(false) }
    val driverState = view?.driverState ?: RoomDriverState()
    val members = view?.room?.members.orEmpty()
    val everyone = stringResource(R.string.room_mention_all)
    val roster = remember(members, profiles, everyone) { RoomRoster.of(members, profiles, everyone) }
    // Adds somebody to what is being written, from their face or the list of members.
    val mention: (RoomFace) -> Unit = { face ->
        val draft = model.draft
        actions.onDraft(draft + (if (draft.isEmpty() || draft.last().isWhitespace()) "" else " ") + "@${face.name} ")
    }
    if (showMembers && view != null) {
        RoomMembersSheet(roster.faces, avatar, onMention = { showMembers = false; mention(it) }, onBot = model.actions.onBot?.let { open -> { name -> showMembers = false; open(name) } }, onDismiss = { showMembers = false })
    }
    val messages = view?.messages.orEmpty()
    val pending = state.pending
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val calm = LocalCalmMotion.current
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
    val work = driverState.work
    LaunchedEffect(total, work.size) {
        val last = total + work.size - 1
        if (last >= 0) {
            if (follow || previousCount == 0) {
                // A group just opened is at its end already; what is written then comes in from there.
                if (previousCount == 0) list.scrollToItem(last) else list.glideToEnd(calm, reading = true)
                unseen = false
            } else if (total > previousCount) {
                unseen = true
            }
        }
        previousCount = total
    }
    val waiting = pending.isNotEmpty()
    val noDriver = state.noDriver
    ConversationFrame(
        bar = { modifier ->
            ConversationBar(
                title = view?.room?.name ?: stringResource(R.string.room_title_default),
                link = state.link,
                onList = actions.onBack,
                modifier = modifier,
                face = { RoomFaces(roster.faces, avatar) },
                menu = if (view == null) null else ({ close ->
                    InkMenuRow(Icons.Rounded.PushPin, stringResource(if (pinned) R.string.chat_sheet_unpin else R.string.chat_sheet_pin)) { close(); onPin(!pinned) }
                    InkMenuRow(Icons.Rounded.Group, stringResource(R.string.room_members_cd)) { close(); showMembers = true }
                }),
            ) {
                if (view != null) RoundIcon(Icons.Rounded.Group, stringResource(R.string.room_members_cd), filled = true) { showMembers = true }
            }
        },
        footer = { modifier ->
            Column(modifier.fillMaxWidth()) {
                Banner(state.link, onOpenApp = actions.onOpenApp, onRetry = actions.onRetry, modifier = Modifier.padding(horizontal = 16.dp))
                Notice(state.notice, actions.onNoticeShown)
                if (view != null && (driverState.approvals.isNotEmpty() || driverState.retries.isNotEmpty() || view.pausedDiscussionEventId != null)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        driverState.approvals.forEach { approval ->
                            val memberName = roster.face(approval.memberId)?.name ?: approval.memberId
                            RoomApprovalCard(memberName, approval, actions.onApproveTask)
                        }
                        driverState.retries.forEach { retry ->
                            RoomPrompt(retry.label ?: stringResource(R.string.room_control_retry_title), stringResource(R.string.room_control_retry)) { actions.onRetryTask(retry) }
                        }
                        if (view.pausedDiscussionEventId != null) {
                            RoomPrompt(stringResource(R.string.room_control_continue_title), stringResource(R.string.room_control_continue), actions.onContinue)
                        }
                    }
                }
                if (noDriver) Text(stringResource(R.string.room_no_driver), style = InkType.Label, modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 6.dp))
                RoomComposer(model.draft, model.files, enabled = view != null && !noDriver, waiting = waiting, working = driverState.working, roster, avatar, actions)
            }
        },
    ) { padding, backdrop -> CompositionLocalProvider(LocalMentions provides remember(roster, avatar) { MentionBook(roster, avatar) }) {
        when {
            view == null -> Box(Modifier.padding(padding)) { EmptyState(stringResource(R.string.room_not_found)) }
            messages.isEmpty() && pending.isEmpty() && !view.loading -> Box(Modifier.padding(padding)) { EmptyState(stringResource(R.string.room_empty)) }
            else -> Arriving(view.room.id, here = messages.isNotEmpty() || pending.isNotEmpty(), waiting = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() } }) { LazyColumn(state = list, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxSize().backdropSource(backdrop)) {
                items(messages, key = { "m${it.seq}" }, contentType = { "message" }) { RoomMessageItem(it, roster, avatar, mention, actions.onFile) }
                items(pending, key = { "p${it.eventId}" }, contentType = { "pending" }) { PendingItem(it, actions) }
                items(work, key = { "w${it.memberId}" }, contentType = { "work" }) { WorkItem(it, roster, avatar) }
            } }
        }
        Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding()), contentAlignment = Alignment.BottomCenter) { AnimatedVisibility(!follow && total > 0, enter = Motion.rise(calm), exit = Motion.sink(calm)) {
            CompositionLocalProvider(LocalBackdrop provides backdrop) {
                JumpToLatest(stringResource(if (unseen) R.string.room_jump_latest else R.string.room_jump_bottom), unseen = unseen) {
                    follow = true
                    unseen = false
                    val last = total + work.size - 1
                    if (last >= 0) scope.launch { list.glideToEnd(calm, reading = true) }
                }
            }
        } }
    } }
}

/** Something the group waits for, in one line with the button that answers it. */
@Composable
private fun RoomPrompt(text: String, action: String, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Ink.Fill).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = InkType.Row.copy(fontSize = 15.sp), modifier = Modifier.weight(1f).padding(end = 8.dp))
        PillButton(action, filled = true, onClick = onAction)
    }
}

@Composable
private fun RoomApprovalCard(memberName: String, approval: RoomApprovalAction, onApprove: (RoomApprovalAction, Boolean) -> Unit) {
    Column(
        Modifier.fillMaxWidth().floating(RoundedCornerShape(26.dp), 14.dp).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("@$memberName · ${stringResource(R.string.assistant_approval_title)}", style = InkType.Row.copy(fontWeight = FontWeight.SemiBold, color = Ink.Strong))
        if (approval.command != null && approval.description != null) Text(approval.description, style = InkType.Label)
        (approval.command ?: approval.description ?: approval.toolName)?.let { CommandBox(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.assistant_approval_deny), filled = false, modifier = Modifier.weight(1f)) { onApprove(approval, false) }
            PillButton(stringResource(if (RoomProtocol.allowance(approval.choices) == "session") R.string.approval_allow_session else R.string.assistant_approval_allow_once), filled = true, modifier = Modifier.weight(1f)) { onApprove(approval, true) }
        }
    }
}

/** The first members' faces, side by side and a little over each other. */
@Composable
private fun RoomFaces(faces: List<RoomFace>, avatar: (String) -> ImageBitmap?) {
    Row(horizontalArrangement = Arrangement.spacedBy((-14).dp)) {
        if (faces.isEmpty()) HermesMark(null, 54.dp)
        faces.take(3).forEachIndexed { index, face ->
            // Where one picture lies over the last, a thin edge keeps them apart.
            val edge = index > 0 && face.profile?.let(avatar) != null
            FaceAvatar(face, avatar, 54.dp, if (edge) Modifier.clip(CircleShape).background(Ink.Canvas).padding(2.dp) else Modifier)
        }
    }
}

@Composable
private fun RoomMembersSheet(faces: List<RoomFace>, avatar: (String) -> ImageBitmap?, onMention: (RoomFace) -> Unit, onBot: ((String) -> Unit)?, onDismiss: () -> Unit) {
    InkSheet(onDismiss) {
        Text(stringResource(R.string.room_members_title, faces.size), style = InkType.Title, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
        if (faces.isEmpty()) Text(stringResource(R.string.room_members_empty), style = InkType.Label, modifier = Modifier.padding(start = 4.dp))
        else InkGroup {
            faces.forEach { face ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { FaceRow(face.name, stringResource(R.string.room_mention_cd, face.name), onClick = { onMention(face) }.takeIf { face.handle != null }) { FaceAvatar(face, avatar, 42.dp) } }
                    // Only a bot of this server has settings here.
                    if (onBot != null && face.profile != null) Box(Modifier.padding(end = 6.dp)) { RoundIcon(Icons.Rounded.Tune, stringResource(R.string.bot_open_page_cd, face.name)) { onBot(face.profile) } }
                }
            }
        }
        Text(stringResource(R.string.room_members_readonly_note), style = InkType.Meta, modifier = Modifier.padding(start = 4.dp, top = 12.dp))
    }
}

/** Somebody to pick, by picture and name. */
@Composable
private fun FaceRow(name: String, label: String, detail: String? = null, onClick: (() -> Unit)?, face: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClickLabel = label, role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 58.dp).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        face()
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(name, style = InkType.Row, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RoomMessageItem(message: RoomMessage, roster: RoomRoster, avatar: (String) -> ImageBitmap?, onMention: (RoomFace) -> Unit, onFile: ((RoomMessage, RoomFile, (String) -> Unit) -> Unit)?) {
    if (message.mine) {
        val shown = remember(message.text, roster) { roster.toReader(FileRefs.shown(message.text)) }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (shown.isNotBlank()) Box(Modifier.widthIn(max = 320.dp)) { QuestionBubble(shown, maxLines = 12) }
            RoomFileCards(message, onFile, Modifier.padding(start = 56.dp))
        }
        return
    }
    // A bot that left the group is still known by the name its message carries.
    val known = roster.face(message.memberId)
    val face = known ?: RoomFace(message.memberId.orEmpty(), message.author ?: stringResource(R.string.room_author_default), null, null)
    Row {
        val label = stringResource(R.string.room_mention_cd, face.name)
        FaceAvatar(face, avatar, 40.dp, if (known?.handle != null) Modifier.clip(CircleShape).clickable(onClickLabel = label, role = Role.Button) { onMention(face) } else Modifier)
        Column(Modifier.padding(start = 6.dp).weight(1f)) {
            // Who speaks is the first thing to read in a group.
            SpeakerName(face.name)
            FilesOf(face.profile) { Answer(message.text, writing = false, away = face.profile == null) }
            RoomFileCards(message, onFile, Modifier.padding(top = 8.dp, end = 28.dp))
        }
    }
}

/** The files that went with [message], each to be downloaded with a tap. */
@Composable
private fun RoomFileCards(message: RoomMessage, onFile: ((RoomMessage, RoomFile, (String) -> Unit) -> Unit)?, modifier: Modifier) {
    if (message.files.isEmpty()) return
    // By their place: two files can have one name.
    val saver: FileSaver? = remember(message, onFile) { onFile?.let { get -> { place, said -> get(message, message.files[place.toInt()], said) } } }
    CompositionLocalProvider(LocalFileSaver provides saver) { FileCards(message.files.indices.map(Int::toString), modifier) { message.files[it.toInt()].name } }
}

/** A bot that is about to speak: writing, in a tool, or waiting for its turn. */
@Composable
private fun WorkItem(work: RoomWork, roster: RoomRoster, avatar: (String) -> ImageBitmap?) {
    val face = roster.face(work.memberId) ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        FaceAvatar(face, avatar, 40.dp, Modifier.alpha(if (work.queued) 0.5f else 1f), working = !work.queued)
        Text(
            when {
                work.queued -> stringResource(R.string.room_work_queued, face.name)
                work.tool != null -> stringResource(R.string.room_work_tool, face.name, work.tool.replace('_', ' '))
                else -> stringResource(R.string.room_work_writing, face.name)
            },
            style = InkType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp, end = 10.dp).weight(1f, fill = false),
        )
        if (!work.queued) TypingDots(color = Ink.Muted, dot = 5.dp)
    }
}

/** A message of this phone the log does not show yet: sending, or unconfirmed with Retry. */
@Composable
private fun PendingItem(outgoing: RoomOutgoing, actions: RoomActions) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (outgoing.text.isNotEmpty()) Box(Modifier.widthIn(max = 320.dp).alpha(0.6f)) { QuestionBubble(outgoing.text, maxLines = 12) }
        outgoing.fileNames.forEach { Text("\uD83D\uDCCE $it", style = InkType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (outgoing.sending) Text(stringResource(R.string.room_outgoing_sending), style = InkType.Meta)
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.room_outgoing_unconfirmed), style = InkType.Meta)
            PillButton(stringResource(R.string.room_outgoing_resend), filled = true) { actions.onResend(outgoing.eventId) }
            PillButton(stringResource(R.string.room_outgoing_withdraw), filled = false) { actions.onWithdraw(outgoing.eventId) }
        }
    }
}

/** Who the `@` being typed can mean. Picking one completes the name; the server gets the handle behind it. */
@Composable
private fun MentionMenu(faces: List<RoomFace?>, avatar: (String) -> ImageBitmap?, onPick: (RoomFace?) -> Unit) {
    // The last rows stay drawn while the menu folds away.
    var shown by remember { mutableStateOf(faces) }
    LaunchedEffect(faces) { if (faces.isNotEmpty()) shown = faces }
    val calm = LocalCalmMotion.current
    AnimatedVisibility(
        visible = faces.isNotEmpty(),
        enter = Motion.unfold(calm),
        exit = Motion.fold(calm),
    ) {
        Column(
            Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 6.dp).fillMaxWidth().floating(BlockShape)
                .heightIn(max = 300.dp).verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
        ) {
            faces.ifEmpty { shown }.forEach { face ->
                val name = face?.name ?: stringResource(R.string.room_mention_all)
                FaceRow(name, stringResource(R.string.room_mention_cd, name), detail = if (face == null) stringResource(R.string.room_mention_all_detail) else null, onClick = { onPick(face) }) {
                    if (face != null) FaceAvatar(face, avatar, 40.dp)
                    else Box(Modifier.size(40.dp).clip(CircleShape).background(Ink.Fill), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Group, null, tint = Ink.Text, modifier = Modifier.size(20.dp)) }
                }
            }
        }
    }
}

/** Puts each name after an `@` on its bot's colour while it is typed; the text itself stays as it is. */
private class MentionColour(private val roster: RoomRoster, private val tints: Map<RoomFace?, Color>) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText = TransformedText(
        buildAnnotatedString {
            append(text)
            roster.spots(text.text).forEach { spot ->
                addStyle(SpanStyle(background = (tints[spot.face] ?: Color.Gray).copy(alpha = 0.28f), fontWeight = FontWeight.SemiBold), spot.range.first, spot.range.last + 1)
            }
        },
        OffsetMapping.Identity,
    )
    override fun equals(other: Any?) = other is MentionColour && other.roster === roster && other.tints == tints
    override fun hashCode() = roster.hashCode() * 31 + tints.hashCode()
}

/** What goes with the message: each on its way, there, or not taken, and it can be taken out again. */
@Composable
private fun UploadRow(files: List<RoomUpload>, onTakeOut: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        files.forEach { file ->
            Row(Modifier.glass(RoundedCornerShape(18.dp)).heightIn(min = 48.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (file.thumbnail != null) PhotoThumb(file.thumbnail, 34.dp) else Icon(Icons.Rounded.AttachFile, null, tint = Ink.Muted, modifier = Modifier.padding(start = 4.dp).size(20.dp))
                Column(Modifier.padding(start = 8.dp).widthIn(max = 130.dp)) {
                    Text(file.name, style = InkType.Label.copy(color = Ink.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!file.ready) Text(stringResource(if (file.failed) R.string.room_attach_failed else R.string.room_attach_sending), style = InkType.Meta.copy(color = if (file.failed) Ink.Red else Ink.Muted), maxLines = 1)
                }
                RoundIcon(Icons.Rounded.Close, stringResource(R.string.room_attach_remove, file.name)) { onTakeOut(file.id) }
            }
        }
    }
}

@Composable
private fun RoomComposer(draft: String, files: List<RoomUpload>, enabled: Boolean, waiting: Boolean, working: Boolean, roster: RoomRoster, avatar: (String) -> ImageBitmap?, actions: RoomActions) {
    val ready = enabled && !waiting && (draft.isNotBlank() || files.isNotEmpty()) && files.all { it.ready }
    val turn = rememberMessageField()
    val view = LocalView.current
    // The field keeps its own cursor; a draft set from outside puts it at the end.
    var field by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
    LaunchedEffect(draft) { if (field.text != draft) field = TextFieldValue(draft, TextRange(draft.length)) }
    val put = { text: String, cursor: Int ->
        field = TextFieldValue(text, TextRange(cursor))
        actions.onDraft(text)
    }
    val query = if (enabled && field.selection.collapsed) roster.query(field.text, field.selection.start) else null
    val matches = remember(query?.typed, roster) { query?.let { roster.suggest(it.typed) }.orEmpty() }
    MentionMenu(matches, avatar) { face ->
        query?.let { typing -> roster.complete(field.text, typing, face).let { (text, cursor) -> put(text, cursor) } }
    }
    if (files.isNotEmpty()) UploadRow(files, actions.onTakeOut)
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp).heightIn(min = 54.dp)
            .glass(RoundedCornerShape(27.dp)).padding(horizontal = 1.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        actions.onPick?.let { pick ->
            Box {
                var menu by remember { mutableStateOf(false) }
                InputAction(stringResource(R.string.room_attach), Color.Transparent, enabled, onClick = { menu = true }) { Icon(Icons.Rounded.Add, null, tint = if (enabled) Ink.Text else Ink.Muted, modifier = Modifier.size(24.dp)) }
                InkMenu(menu, onDismiss = { menu = false }) {
                    InkMenuRow(Icons.Rounded.PhotoLibrary, stringResource(R.string.room_attach_photo)) { menu = false; pick(true) }
                    InkMenuRow(Icons.Rounded.AttachFile, stringResource(R.string.room_attach_file)) { menu = false; pick(false) }
                }
            }
        }
        InputAction(stringResource(R.string.room_mention_start_cd), Color.Transparent, enabled, onClick = {
            val at = field.selection.end
            val gap = if (at == 0 || field.text[at - 1].isWhitespace()) "" else " "
            put(field.text.substring(0, at) + gap + "@" + field.text.substring(at), at + gap.length + 1)
            runCatching { turn.focus.requestFocus() }
        }) { Icon(Icons.Rounded.AlternateEmail, null, tint = if (enabled) Ink.Text else Ink.Muted, modifier = Modifier.size(23.dp)) }
        Box(Modifier.weight(1f).padding(vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
            if (draft.isEmpty()) Text(stringResource(R.string.room_composer_hint), style = InkType.Body.copy(color = Ink.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val tints = (roster.faces + null).associateWith { faceTint(it, avatar) }
            val colour = remember(roster, tints) { MentionColour(roster, tints) }
            val hint = stringResource(R.string.room_composer_hint)
            turn.Field { mine ->
                BasicTextField(
                    field,
                    {
                        if (mine()) {
                            field = it
                            if (it.text != draft) actions.onDraft(it.text)
                        }
                    },
                    enabled = enabled, maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    textStyle = InkType.Body, cursorBrush = SolidColor(Ink.Accent), visualTransformation = colour,
                    modifier = Modifier.fillMaxWidth().focusRequester(turn.focus).semantics { contentDescription = hint },
                )
            }
        }
        // The bots are talking and nothing is typed: the button stops them, as in a chat of one's own.
        if (working && draft.isBlank() && files.isEmpty()) InputAction(stringResource(R.string.room_control_stop), Ink.Primary, onClick = actions.onStop) {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(Ink.OnPrimary))
        } else InputAction(stringResource(R.string.room_send_cd), if (ready) Ink.Primary else Ink.FillStrong, ready, onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            turn.sent(typing = true)
            field = TextFieldValue()
            actions.onSend()
        }) {
            Icon(Icons.Rounded.ArrowUpward, null, tint = if (ready) Ink.OnPrimary else Ink.Muted, modifier = Modifier.size(21.dp))
        }
    }
}
