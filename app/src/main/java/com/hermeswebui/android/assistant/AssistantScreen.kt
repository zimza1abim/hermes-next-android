package com.hermeswebui.android.assistant

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ReportGmailerrorred
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermeswebui.android.R
import com.hermeswebui.android.assistant.voice.CallRecord
import com.hermeswebui.android.assistant.voice.Speaker
import com.hermeswebui.android.webapp.GatewayEvent
import com.hermeswebui.android.webapp.RpcId
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The panel is a side tool, so it stays small:
 *  - Greeting: header, IDLE_BODY, the mode chips and the input. This is the size it opens at.
 *  - Conversation: the chips step aside and the messages get CHAT_BODY, about a fifth more panel.
 *  - Expanded (the header button): the messages take the rest of the screen, at once.
 * The keyboard lifts the panel; it never squeezes the messages unless the screen itself is too short.
 */
private val IDLE_BODY = 117.dp
private val CHAT_BODY = 228.dp

internal class AssistantActions(
    val onDraft: (String) -> Unit,
    val onMode: (AssistantMode) -> Unit,
    val onModel: (AssistantModel?) -> Unit,
    val onEffort: (String?) -> Unit,
    val onBrowseModels: () -> Unit,
    val onSend: () -> Unit,
    val onStop: () -> Unit,
    val onAgain: (String) -> Unit,
    val onClose: () -> Unit,
    val onNewChat: () -> Unit,
    val onRetry: () -> Unit,
    val onApprove: (RpcId, Boolean) -> Unit,
    val onAnswerClarify: (RpcId, Map<String, String>) -> Unit = { _, _ -> },
    val onOpenApp: () -> Unit,
    val onReplace: (String) -> Unit,
    val onPickPhotos: () -> Unit,
    val onTakePhoto: () -> Unit,
    val onRemovePhoto: (String) -> Unit,
    val thumbnail: (String) -> ImageBitmap?,
    /** The slash menu opened: read its rows if they are not there yet. */
    val onSlash: () -> Unit = {},
    /** Loads the images messages name; null shows them as not loadable. */
    val loadImage: ImageLoader? = null,
    /** Saves an image to the gallery; null offers no save button. */
    val saveImage: ImageSaver? = null,
    /** Downloads a file of the Hermes machine that a bot handed over; null offers no download. */
    val saveFile: FileSaver? = null,
    /** Fetches files and pictures of the bots of a group or a board, each by its own profile. */
    val botFiles: BotFiles? = null,
    /** Starts a voice call in this conversation; null offers no voice button. */
    val onVoice: (() -> Unit)? = null,
    /** Sends the draft into the answer that is being written; null always sends it as the next question. */
    val onSendNow: (() -> Unit)? = null,
    /** Puts the waiting question with this id into the running answer. */
    val onSteer: (String) -> Unit = {},
)

@Composable
internal fun AssistantScreen(
    state: AssistantState,
    draft: String,
    mode: AssistantMode,
    photos: List<String>,
    preparing: Int,
    replaceable: Boolean,
    models: ModelChoice,
    actions: AssistantActions,
) {
    val calm = rememberCalmMotion()
    ChatTheme {
        CompositionLocalProvider(LocalCalmMotion provides calm, LocalImageLoader provides actions.loadImage, LocalImageSaver provides actions.saveImage, LocalFileSaver provides actions.saveFile) {
            Panel(state, draft, mode, photos, preparing, replaceable, models, actions)
        }
    }
}

@Composable
private fun Panel(
    state: AssistantState,
    draft: String,
    mode: AssistantMode,
    photos: List<String>,
    preparing: Int,
    replaceable: Boolean,
    models: ModelChoice,
    actions: AssistantActions,
) {
    val calm = LocalCalmMotion.current
    val appear = remember { Animatable(if (calm) 1f else 0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, Motion.glide(0.001f)) }
    val scope = rememberCoroutineScope()
    // It goes the way it came, and only then is the window closed.
    val leave: () -> Unit = { scope.launch { if (!calm) appear.animateTo(0f, Motion.glide(0.01f)); actions.onClose() } }
    val conversation = state.turns.isNotEmpty() || state.requests.isNotEmpty()
    var expanded by remember { mutableStateOf(false) }
    // Back steps down one level at a time: a large panel becomes small before the panel closes.
    BackHandler { if (expanded) expanded = false else leave() }

    // A quiet tick when an answer lands, for a panel that is often glanced at rather than watched.
    val view = LocalView.current
    val done = state.turns.count { it.status == TurnStatus.DONE }
    val seenDone = remember { intArrayOf(done) }
    LaunchedEffect(done) {
        if (done > seenDone[0] && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        seenDone[0] = done
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = appear.value }
                .background(Ink.Scrim)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = leave)
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .padding(top = 12.dp)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .graphicsLayer { translationY = (1f - appear.value) * size.height }
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(Ink.Canvas)
                // Swallows taps on the panel itself, so only the scrim closes it.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
        ) {
            Column(Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
                Header(state, expanded, onExpand = { expanded = !expanded }, onClose = leave, actions)
                // The body takes what the header, the input and the keyboard leave, up to its own height;
                // expanded, it takes all of it. Sized in layout, so nothing here recomposes with the keyboard.
                val own = animateDpAsState(if (conversation) CHAT_BODY else IDLE_BODY, if (calm) snap() else Motion.glide(), label = "body")
                val whole = animateFloatAsState(if (expanded) 1f else 0f, if (calm) snap() else Motion.glide(), label = "expanded")
                Box(
                    Modifier
                        .weight(1f, fill = false)
                        .layout { measurable, limits ->
                            val small = own.value.roundToPx().coerceAtMost(limits.maxHeight)
                            val height = (small + (limits.maxHeight - small) * whole.value).roundToInt().coerceIn(0, limits.maxHeight)
                            val placed = measurable.measure(limits.copy(minWidth = limits.maxWidth, minHeight = height, maxHeight = height))
                            layout(placed.width, height) { placed.place(0, 0) }
                        }
                        .padding(horizontal = 20.dp)
                ) {
                    if (conversation) Conversation(state, replaceable, actions) else Greeting(models, actions)
                }
                Footer(state, draft, mode, photos, preparing, conversation, actions)
            }
        }
    }
}

@Composable
private fun Header(state: AssistantState, expanded: Boolean, onExpand: () -> Unit, onClose: () -> Unit, actions: AssistantActions) {
    val turn = state.activeTurn
    val connecting = AssistantCommon.isLinkConnecting(state.link)
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        AssistantAvatar(working = turn != null || connecting, size = 40.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text("Hermes", style = InkType.Title.copy(fontSize = 17.sp, lineHeight = 22.sp), maxLines = 1)
            LinkStatus(state.link, turn?.id, turn?.work)
        }
        if (state.turns.isNotEmpty() && !state.busy) RoundIcon(Icons.Rounded.EditNote, stringResource(R.string.chat_action_new), onClick = actions.onNewChat)
        if (state.storedId != null) RoundIcon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.assistant_open_in_app_cd), onClick = actions.onOpenApp)
        RoundIcon(
            if (expanded) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
            stringResource(if (expanded) R.string.assistant_collapse_cd else R.string.assistant_expand_cd),
            onClick = onExpand,
        )
        RoundIcon(Icons.Rounded.Close, stringResource(R.string.media_close_cd), filled = true, onClick = onClose)
    }
}

/** What the gateway link is doing, in words and in the colour of its dot. */
internal fun linkLabel(link: AssistantLink): Pair<Int, Color> = when (link) {
    AssistantLink.Ready -> R.string.assistant_link_online to Ink.Green
    is AssistantLink.Minting, is AssistantLink.Connecting, is AssistantLink.Attaching -> R.string.assistant_link_connecting to Ink.Amber
    is AssistantLink.Backoff -> R.string.assistant_link_offline to Ink.Faint
    AssistantLink.SignedOut -> R.string.assistant_link_signed_out to Ink.Red
    AssistantLink.Unsupported -> R.string.assistant_link_unsupported to Ink.Red
    AssistantLink.Idle -> R.string.assistant_link_idle to Ink.Faint
}

/** The dot and the word under a name: the answer being written ([turnId]) or the [work] for it, else the link. */
@Composable
internal fun LinkStatus(link: AssistantLink, turnId: String? = null, work: BotWork? = null) {
    val (label, color) = if (turnId != null) (workLabel(work) ?: R.string.assistant_link_writing) to Ink.Accent else linkLabel(link)
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(color, blinking = turnId != null || AssistantCommon.isLinkConnecting(link))
        Text(stringResource(label), style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
        if (turnId != null) Elapsed(turnId)
    }
}

/** " · 00:12" beside the writing status: how long the answer has been running. */
@Composable
internal fun Elapsed(turnId: String) {
    val started = remember(turnId) { System.currentTimeMillis() }
    val now = remember(turnId) { mutableLongStateOf(started) }
    WhileShown(turnId) {
        while (true) {
            now.longValue = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val seconds = ((now.longValue - started) / 1_000).coerceAtLeast(0)
    Text(" · %02d:%02d".format(seconds / 60, seconds % 60), style = InkType.Meta, maxLines = 1)
}

/** The starred models, the full list as far as it was read, and what new chats are created with. */
internal data class ModelChoice(val favourites: List<AssistantModel>, val setup: ChatSetup, val catalog: Catalog)

@Composable
private fun Greeting(models: ModelChoice, actions: AssistantActions) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.chat_greeting_eyebrow), style = InkType.Label, modifier = Modifier.weight(1f))
            ModelChip(models, actions)
        }
        Text(stringResource(R.string.chat_greeting_prompt), style = InkType.Display, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
internal fun Conversation(
    state: AssistantState, replaceable: Boolean, actions: AssistantActions,
    padding: PaddingValues = PaddingValues(top = 14.dp, bottom = 12.dp),
    backdrop: Backdrop? = null,
) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val atBottom by remember { derivedStateOf { !list.canScrollForward } }
    // Follows the newest text until the user scrolls up to read; reaching the bottom again resumes it.
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(list.isScrollInProgress, atBottom) {
        if (atBottom) follow = true else if (list.isScrollInProgress) follow = false
    }
    val count = state.history.size + state.turns.size + state.requests.size
    LaunchedEffect(count) {
        if (count > 0) {
            follow = true
            list.scrollToItem(count - 1, Int.MAX_VALUE / 2)
        }
    }
    // The answer keeps growing on screen after its last chunk (see smoothReveal), and the panel can change
    // size: whenever the content outgrows the view while following, pin the bottom again.
    LaunchedEffect(list) {
        snapshotFlow { list.canScrollForward }.collect { more ->
            val last = list.layoutInfo.totalItemsCount - 1
            if (more && follow && !list.isScrollInProgress && last >= 0) list.scrollToItem(last, Int.MAX_VALUE / 2)
        }
    }
    val lastTurn = state.turns.lastOrNull()?.id
    val activeTurn = state.activeTurn?.id
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize().backdropSource(backdrop),
        ) {
            itemsIndexed(state.history, key = { index, _ -> "history-$index" }, contentType = { _, _ -> "history" }) { index, row ->
                Column {
                    DayStamp(row.at, state.history.getOrNull(index - 1)?.at, first = index == 0)
                    HistoryItem(row)
                }
            }
            itemsIndexed(state.turns, key = { _, turn -> turn.id }, contentType = { _, _ -> "turn" }) { index, turn ->
                // Fades in; no placement animation, which made the growing answer stutter.
                Column(Modifier.animateItem(Motion.quick(), placementSpec = null, Motion.quick())) {
                    val before = if (index > 0) state.turns[index - 1].askedAt else state.history.lastOrNull()?.at
                    DayStamp(turn.askedAt, before, first = index == 0 && state.history.isEmpty())
                    TurnItem(
                        turn,
                        canReplace = replaceable && turn.id == lastTurn && turn.mode == AssistantMode.TRANSLATE,
                        behindAnother = activeTurn != null && activeTurn != turn.id,
                        steerable = state.steerable,
                        actions = actions,
                    )
                }
            }
            items(state.requests, key = { it.rpcId.json }, contentType = { "request" }) { request ->
                Box(Modifier.animateItem(Motion.quick(), placementSpec = null, Motion.quick())) { RequestCard(request, actions) }
            }
        }
        val calm = LocalCalmMotion.current
        AnimatedVisibility(!follow && !atBottom, Modifier.align(Alignment.BottomCenter), enter = Motion.rise(calm), exit = Motion.sink(calm)) {
            CompositionLocalProvider(LocalBackdrop provides backdrop) { JumpToLatest(stringResource(R.string.assistant_jump_latest), Modifier.padding(bottom = padding.calculateBottomPadding())) {
                follow = true
                scope.launch { list.glideToEnd(calm) }
            } }
        }
    }
}

/** Floats over a conversation that was scrolled up. [unseen] marks that something came in meanwhile. */
@Composable
internal fun JumpToLatest(label: String, modifier: Modifier = Modifier, unseen: Boolean = false, onClick: () -> Unit) {
    Box(modifier.size(48.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp).glass(CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Ink.Text, modifier = Modifier.size(24.dp))
        }
        if (unseen) Box(Modifier.align(Alignment.TopEnd).padding(5.dp)) { StatusDot(Ink.Accent, blinking = false, size = 10.dp) }
    }
}

/** The day and time a stretch of conversation starts at, in the middle over it: at the top, and where a new day begins. */
@Composable
private fun DayStamp(at: Long?, before: Long?, first: Boolean) {
    if (at == null || (!first && !AssistantClock.newDay(before, at))) return
    val context = LocalContext.current
    val strings = rememberStringResolver()
    val label = remember(context, at) { AssistantClock.stamp(context, strings, at) }
    Text(label, style = InkType.Label.copy(fontSize = 13.sp), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp))
}

@Composable
private fun TurnItem(turn: AssistantTurn, canReplace: Boolean, behindAnother: Boolean, steerable: Boolean, actions: AssistantActions) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.align(Alignment.End).widthIn(max = 300.dp), horizontalAlignment = Alignment.End) {
            if (turn.mode != AssistantMode.ASK) Text(stringResource(modeLabelRes(turn.mode)), style = InkType.Meta, modifier = Modifier.padding(bottom = 4.dp, end = 4.dp))
            if (turn.images.isNotEmpty()) Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                turn.images.forEach { id -> PhotoThumb(actions.thumbnail(id), size = 74.dp) }
            }
            val call = remember(turn.question) { CallRecord.parse(turn.question) }
            if (call != null) CallBubble(call) else if (turn.question.isNotEmpty()) QuestionBubble(turn.question, maxLines = 8)
            if (turn.askedAt != null && (turn.question.isNotEmpty() || turn.images.isNotEmpty())) {
                ClockLabel(turn.askedAt, Modifier.padding(top = 4.dp, end = 4.dp))
            }
        }
        val answer = turn.answer
        val shown = smoothReveal(turn.id, answer)
        val writing = turn.status == TurnStatus.STREAMING || shown.length < answer.length
        // Waiting for the socket or the chat looks the same as waiting for the answer: one calm indicator.
        val thinking = shown.isEmpty() && (turn.status.active || (turn.status == TurnStatus.QUEUED && !behindAnother))
        val silent = shown.isEmpty() && !thinking && turn.status == TurnStatus.DONE && !turn.continued
        Spoken(Modifier.padding(top = 14.dp), named = shown.isNotEmpty() || thinking || silent, working = thinking || writing) {
            when {
                shown.isNotEmpty() -> {
                    val working = shown.length == answer.length && workLabel(turn.work) != null
                    // What was said before the bot went on to work is said: it does not trail off under a cursor meanwhile.
                    Answer(shown, writing && !working)
                    if (turn.status == TurnStatus.STREAMING && shown.length == answer.length) WorkLine(turn.work, answer)
                }
                thinking -> ThinkingIndicator(face = LocalBot.current == null, work = turn.work)
                silent -> Text(stringResource(R.string.assistant_empty_answer), style = InkType.Label, modifier = Modifier.padding(start = 8.dp))
            }
            val strings = rememberStringResolver()
            statusNote(turn, behindAnother, strings)?.let {
                Text(it, style = InkType.Label, color = if (turn.status == TurnStatus.FAILED) Ink.Red else Ink.Muted, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            }
            when {
                // A question that waits its turn can still be put into the answer before it.
                turn.status == TurnStatus.QUEUED && behindAnother && steerable && !turn.steer && !turn.command && turn.images.isEmpty() && turn.mode == AssistantMode.ASK ->
                    PillButton(stringResource(R.string.assistant_steer_now), filled = false, modifier = Modifier.padding(top = 10.dp)) { actions.onSteer(turn.id) }
                turn.status == TurnStatus.FAILED || turn.status == TurnStatus.STOPPED -> Row(
                    Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PillButton(stringResource(R.string.room_outgoing_resend), filled = false, icon = Icons.Rounded.Refresh) { actions.onAgain(turn.id) }
                    // What arrived before a stop is still worth keeping.
                    if (answer.isNotEmpty() && !writing) CopyButton(answer)
                }
                turn.status == TurnStatus.DONE && answer.isNotEmpty() && !writing && canReplace ->
                    PillButton(stringResource(R.string.assistant_replace_action), filled = true, modifier = Modifier.padding(top = 10.dp)) { actions.onReplace(answer) }
            }
            // The answer's completion time and a quiet copy, once its text has finished drawing.
            if (!writing && !(turn.continued && answer.isEmpty()) && (turn.answeredAt != null || (turn.status == TurnStatus.DONE && answer.isNotEmpty()))) {
                Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    turn.answeredAt?.let { ClockLabel(it) }
                    if (turn.status == TurnStatus.DONE && answer.isNotEmpty()) CopyIcon(answer)
                    WorkDone(turn.work)
                }
            }
        }
    }
}

/** Who answers in this conversation; null in the quick panel, which names nobody. [seed] picks its face when it has no picture. */
internal data class Bot(val name: String, val image: ImageBitmap?, val seed: String? = null)

internal val LocalBot = compositionLocalOf<Bot?> { null }

/** Opens the page of the conversation's bot. */
internal val LocalBotPage = compositionLocalOf<(() -> Unit)?> { null }

/** What the bot says, under its picture and name, the same as in a group. Not [named], it is only what there is to say about it. */
@Composable
private fun Spoken(modifier: Modifier = Modifier, named: Boolean = true, working: Boolean = false, content: @Composable () -> Unit) {
    val bot = LocalBot.current
    if (bot == null || !named) return Column(modifier) { content() }
    val page = LocalBotPage.current
    Row(modifier) {
        val label = stringResource(R.string.bot_open_page_cd, bot.name)
        BotAvatar(bot.image, 40.dp, if (page != null) Modifier.clip(CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = page) else Modifier, seed = bot.seed, working = working)
        Column(Modifier.padding(start = 6.dp).weight(1f)) {
            SpeakerName(bot.name)
            content()
        }
    }
}

/** Who speaks, over their words. */
@Composable
internal fun SpeakerName(name: String) = Text(
    name, style = InkType.Row.copy(fontSize = 15.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = Ink.Strong),
    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp, top = 1.dp, bottom = 6.dp),
)

/**
 * The user's own words. A tap opens its menu: copy the message or select part of it. A long one is cut at [maxLines] and opens in full from "전체 보기".
 */
@Composable
internal fun QuestionBubble(text: String, maxLines: Int) {
    var open by remember(text) { mutableStateOf(false) }
    var cut by remember(text) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val view = LocalView.current
    Column(horizontalAlignment = Alignment.End) {
        Box {
            val style = InkType.Body.copy(lineHeight = 23.sp, color = Ink.OnMine)
            val links = LocalUriHandler.current
            val named = pilled(remember(text, links) { AssistantMarkdown.written(text) { url -> runCatching { links.openUri(url) } } }, style, mine = true)
            Text(
                named.text,
                inlineContent = named.pills,
                style = style,
                maxLines = if (open) Int.MAX_VALUE else maxLines,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!open) cut = it.hasVisualOverflow },
                modifier = Modifier.clip(BlockShape).background(if (menu) Ink.Mine.copy(alpha = 0.72f) else Ink.Mine)
                    .combinedClickable(onLongClick = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); menu = true }) { menu = true }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
            )
            InkMenu(expanded = menu, onDismiss = { menu = false }) {
                InkMenuRow(Icons.Rounded.ContentCopy, stringResource(R.string.assistant_menu_copy_message)) {
                    menu = false
                    clipboard.setText(AnnotatedString(text))
                    view.performHapticFeedback(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
                }
                InkMenuRow(Icons.Rounded.TextFields, stringResource(R.string.assistant_menu_select_text)) {
                    menu = false
                    selecting = true
                }
            }
        }
        if (cut || open) Text(stringResource(if (open) R.string.assistant_collapse_bubble else R.string.assistant_expand_bubble), style = InkType.Meta.copy(color = Ink.Strong, fontWeight = FontWeight.Medium),
            modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) { open = !open }
                .heightIn(min = 32.dp).padding(horizontal = 8.dp, vertical = 8.dp))
    }
    if (selecting) SelectTextDialog(text) { selecting = false }
}

/**
 * A finished call, where its questions would be: how long it was, and what was said, on a sheet of its own. The
 * summary is the answer under it.
 */
@Composable
internal fun CallBubble(call: CallRecord) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.voice_record_open)
    val spoken = call.clock.split(':').map { it.toIntOrNull() ?: 0 }
    val length = if (spoken[0] > 0) stringResource(R.string.voice_record_minutes, spoken[0], spoken[1]) else stringResource(R.string.voice_record_seconds, spoken[1])
    Row(
        Modifier.clip(BlockShape).background(Ink.Mine).clickable(role = Role.Button, onClickLabel = label) { open = true }.padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Call, null, tint = Ink.OnMine, modifier = Modifier.size(20.dp))
        Column {
            Text(stringResource(R.string.voice_record_title), style = InkType.Body.copy(color = Ink.OnMine, fontWeight = FontWeight.Medium))
            Text("$length · $label", style = InkType.Meta.copy(color = Ink.OnMine.copy(alpha = 0.72f)))
        }
    }
    if (open) InkSheet({ open = false }) {
        Text(stringResource(R.string.voice_record_title), style = InkType.Title, modifier = Modifier.padding(start = 6.dp))
        Text(length, style = InkType.Label, modifier = Modifier.padding(start = 6.dp, top = 2.dp, bottom = 12.dp))
        val me = stringResource(R.string.voice_record_me)
        val bot = LocalBot.current?.name ?: stringResource(R.string.voice_record_bot)
        SelectionContainer {
            LazyColumn(
                Modifier.fillMaxWidth().clip(BlockShape).background(Ink.Fill),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(call.lines) { line ->
                    Column {
                        Text(if (line.speaker == Speaker.ME) me else bot, style = InkType.Meta.copy(fontWeight = FontWeight.SemiBold))
                        Text(line.text, style = InkType.Body, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
}

/**
 * The whole message, already selected, so its handles can be dragged to any part of it. Laid out like
 * the app's other dialogs.
 */
internal fun safeSelectionText(text: String, selection: TextRange): String {
    if (selection.collapsed || text.isEmpty()) return ""
    val start = selection.min.coerceIn(0, text.length)
    val end = selection.max.coerceIn(start, text.length)
    return if (end <= start) "" else text.substring(start, end)
}

@Composable
private fun SelectTextDialog(text: String, onDismiss: () -> Unit) {
    var value by remember(text) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(0, text.length))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val clipboard = LocalClipboardManager.current
    val view = LocalView.current
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val picked = safeSelectionText(value.text, value.selection)
    val whole = picked.isEmpty() || picked.length == value.text.length
    InkDialog(onDismiss) {
        Column {
            Text(stringResource(R.string.assistant_menu_select_text), style = InkType.Title)
            Text(stringResource(R.string.assistant_select_text_hint), style = InkType.Label, modifier = Modifier.padding(top = 2.dp))
        }
        BasicTextField(
            value = value,
            // Read only: only the selection may change.
            onValueChange = { value = value.copy(selection = it.selection) },
            readOnly = true,
            textStyle = InkType.Body,
            cursorBrush = SolidColor(Ink.Accent),
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 380.dp).focusRequester(focus)
                .clip(BlockShape).background(if (Ink.dark) Ink.Raised else Ink.Fill)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
        Text(
            if (whole) stringResource(R.string.assistant_select_all_count, text.length) else stringResource(R.string.assistant_select_partial_count, picked.length),
            style = InkType.Meta,
            modifier = Modifier.align(Alignment.End),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(R.string.media_close_cd), filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
            PillButton(stringResource(if (whole) R.string.assistant_copy_all else R.string.assistant_copy_selected), filled = true, modifier = Modifier.weight(1f)) {
                clipboard.setText(AnnotatedString(picked.ifEmpty { value.text }))
                view.performHapticFeedback(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
                onDismiss()
            }
        }
    }
}

/** One row of the transcript from before this screen's own turns. */
@Composable
private fun HistoryItem(row: HistoryRow) {
    when (row.role) {
        HistoryRole.USER -> {
            // A photo the user sent is an `@image:` line in the stored text: it shows as a picture above the words.
            val call = remember(row.text) { CallRecord.parse(row.text) }
            val media = remember(row.text) { if (call == null) AssistantMedia.extract(row.text) else AssistantMedia.Extraction("", emptyList()) }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (call != null) Box(Modifier.widthIn(max = 320.dp)) { CallBubble(call) }
                if (media.sources.isNotEmpty()) MediaStrip(media.sources, end = true)
                if (media.text.isNotEmpty()) Box(Modifier.widthIn(max = 320.dp)) { QuestionBubble(media.text, maxLines = 12) }
                row.at?.let { ClockLabel(it, Modifier.padding(top = 2.dp, end = 4.dp)) }
            }
        }
        HistoryRole.ASSISTANT -> Spoken {
            Answer(row.text, writing = false)
            Row(Modifier.padding(start = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                row.at?.let { ClockLabel(it) }
                if (row.text.isNotEmpty()) CopyIcon(row.text)
                WorkDone(row.work)
            }
        }
        HistoryRole.NOTICE -> Notice(row)
    }
}

/** What Hermes itself noted in a chat, in the middle and quiet: nobody said it. */
@Composable
private fun Notice(row: HistoryRow) {
    val title = when (row.kind) {
        "model_switch" -> R.string.notice_model
        "personality_switch" -> R.string.notice_personality
        "process_complete" -> R.string.notice_process
        "async_delegation_complete" -> R.string.notice_delegation
        "auto_continue" -> R.string.notice_continue
        "failed_turn" -> R.string.notice_failed
        "content_refused" -> R.string.notice_refused
        "plugin_card" -> null
        else -> R.string.notice_other
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (title != null) Text(stringResource(title), style = InkType.Label.copy(fontSize = 13.sp), textAlign = TextAlign.Center)
        if (row.text.isNotEmpty()) Text(row.text, style = InkType.Meta, textAlign = TextAlign.Center, maxLines = if (title == null) 8 else 3, overflow = TextOverflow.Ellipsis)
    }
}

/** A message's own time under its bubble: always 24-hour `HH:mm`, in the device's locale, never the server's. */
@Composable
private fun ClockLabel(at: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val label = remember(context, at) { AssistantClock.format(context, at) }
    Text(label, style = InkType.Meta, modifier = modifier)
}

/**
 * How an answer's blocks are laid out: text that runs on shares one bubble; code and tables, which need
 * the width, stand on their own between bubbles. Ranges of indices into [blocks], in order.
 */
internal fun answerParts(blocks: List<AssistantMarkdown.Block>): List<IntRange> {
    fun alone(block: AssistantMarkdown.Block) = block is AssistantMarkdown.Block.Fence || block is AssistantMarkdown.Block.Table
    val parts = mutableListOf<IntRange>()
    blocks.forEachIndexed { index, block ->
        val last = parts.lastOrNull()
        if (last != null && !alone(block) && !alone(blocks[last.last])) parts[parts.lastIndex] = last.first..index
        else parts += index..index
    }
    return parts
}

/** The answer block by block: settled prefix chunks are cached for both media extraction and Markdown parsing. */
@Composable
internal fun Answer(shown: String, writing: Boolean, away: Boolean = false) {
    // Images the answer names are drawn as pictures under its text, not as their Markdown or file path.
    // Of a bot that is [away], on another machine, nothing is fetched: what it names is only named.
    val mediaExtractor = remember { AssistantMedia.IncrementalExtractor() }
    val media = remember(shown, away, writing) {
        mediaExtractor.extract(if (writing) AssistantMedia.withoutOpenTag(shown) else shown).let { found ->
            if (!away) return@let found
            val (written, named) = found.sources.partition { it.startsWith("data:") }
            found.copy(sources = written, files = named + found.files)
        }
    }
    val parser = remember { AssistantMarkdown.IncrementalParser() }
    val blocks = remember(media.text) { parser.parse(AssistantMarkdown.prepared(media.text)) }
    var note by remember { mutableStateOf<AssistantMarkdown.Block.Note?>(null) }
    val uriHandler = LocalUriHandler.current
    var pendingLink by remember { mutableStateOf<Pair<String, String>?>(null) }
    var linkError by remember { mutableStateOf<String?>(null) }
    val resources = LocalResources.current
    val saver = LocalFileSaver.current
    val context = LocalContext.current
    // Looked at when a link is tapped. As a key it would make every word that arrives draw the whole answer again.
    val latestBlocks by rememberUpdatedState(blocks)
    val openUrl: (String) -> Unit = remember(uriHandler, resources, saver) {
        click@{ url ->
            if (url.startsWith(AssistantMarkdown.NOTE_LINK)) {
                note = latestBlocks.firstNotNullOfOrNull { block -> (block as? AssistantMarkdown.Block.Note)?.takeIf { it.label == url.removePrefix(AssistantMarkdown.NOTE_LINK) } }
                return@click
            }
            val file = if (AssistantMarkdown.isSafeWebUrl(url)) null else AssistantMedia.linkedFile(url)
            if (file != null && saver != null) {
                saver(file) { said -> android.widget.Toast.makeText(context.applicationContext, said, android.widget.Toast.LENGTH_SHORT).show() }
            } else if (!AssistantMarkdown.isSafeWebUrl(url)) {
                linkError = resources.getString(R.string.assistant_link_unopenable)
            } else {
                runCatching { uriHandler.openUri(url) }.onFailure {
                    linkError = resources.getString(R.string.assistant_link_no_app)
                }
            }
        }
    }
    val onLinkClick: (String, String) -> Unit = remember(openUrl) {
        { label, url ->
            if (AssistantMarkdown.mismatchHost(label, url) != null) {
                pendingLink = label to url
            } else {
                openUrl(url)
            }
        }
    }
    val parts = remember(blocks) { answerParts(blocks) }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            parts.forEachIndexed { position, part ->
                val shape = bubbleShape(joinsAbove = position > 0, joinsBelow = position < parts.lastIndex)
                when (val only = blocks[part.first]) {
                    is AssistantMarkdown.Block.Fence -> FenceBlock(only.code, shape, writing = writing && part.last == blocks.lastIndex)
                    is AssistantMarkdown.Block.Table -> TableBlock(only, shape, onLinkClick)
                    else -> Column(
                        Modifier.padding(end = 28.dp).clip(shape).background(Ink.Fill).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp),
                    ) {
                        part.forEach { index ->
                            // The notes stand under the answer, apart from it.
                            if (blocks[index] is AssistantMarkdown.Block.Note && index > part.first && blocks[index - 1] !is AssistantMarkdown.Block.Note) Box(Modifier.padding(top = 2.dp).width(44.dp).height(1.dp).background(Ink.FillStrong))
                            ProseBlock(blocks[index], tail = writing && index == blocks.lastIndex, onLinkClick)
                        }
                    }
                }
            }
        }
    }
    if (media.sources.isNotEmpty()) MediaStrip(media.sources, modifier = Modifier.padding(top = if (blocks.isEmpty()) 0.dp else 10.dp))
    if (media.files.isNotEmpty()) FileCards(media.files, Modifier.padding(top = if (blocks.isEmpty() && media.sources.isEmpty()) 0.dp else 8.dp, end = 28.dp))
    note?.let { shownNote ->
        InkSheet(onDismiss = { note = null }) {
            Text(stringResource(R.string.answer_note, shownNote.label), style = InkType.Title, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
            val words = remember(shownNote, onLinkClick) { AssistantMarkdown.inlineText(shownNote.text, onLinkClick = onLinkClick) }
            MarkdownText(words, base = InkType.Body, modifier = Modifier.padding(horizontal = 6.dp))
        }
    }
    pendingLink?.let { (label, url) ->
        val actualHost = AssistantMarkdown.linkHost(url) ?: url
        ConfirmDialog(
            stringResource(R.string.assistant_link_mismatch_title), stringResource(R.string.assistant_link_mismatch_body, label, actualHost),
            stringResource(R.string.assistant_action_open), onDismiss = { pendingLink = null },
        ) { pendingLink = null; openUrl(url) }
    }
    linkError?.let { message ->
        InkDialog({ linkError = null }) {
            Text(stringResource(R.string.assistant_link_error_title), style = InkType.Title)
            Text(message, style = InkType.Body.copy(fontSize = 15.sp, lineHeight = 22.sp, color = Ink.Muted))
            PillButton(stringResource(R.string.assistant_action_confirm), filled = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { linkError = null }
        }
    }
}

@Composable
private fun ProseBlock(block: AssistantMarkdown.Block, tail: Boolean, onLinkClick: (String, String) -> Unit, color: Color = Ink.Text) {
    when (block) {
        is AssistantMarkdown.Block.Paragraph -> {
            val styled = remember(block, tail, onLinkClick) { AssistantMarkdown.inlineText(block.text, caret = tail, onLinkClick = onLinkClick).let { if (tail) fadingTail(it) else it } }
            MarkdownText(styled, base = InkType.Body.copy(color = color))
        }
        is AssistantMarkdown.Block.Heading -> HeadingBlock(block, onLinkClick)
        is AssistantMarkdown.Block.Items -> ItemsBlock(block, tail, onLinkClick, color)
        is AssistantMarkdown.Block.Formula -> FormulaBlock(block.tex, color)
        is AssistantMarkdown.Block.Note -> NoteBlock(block, onLinkClick)
        is AssistantMarkdown.Block.Quote -> QuoteBlock(block, onLinkClick)
        AssistantMarkdown.Block.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(1.dp).background(Ink.FillStrong))
        is AssistantMarkdown.Block.Fence, is AssistantMarkdown.Block.Table -> Unit
    }
}

@Composable
private fun HeadingBlock(block: AssistantMarkdown.Block.Heading, onLinkClick: (String, String) -> Unit) {
    val size = when (block.level) { 1 -> 20.sp; 2 -> 18.sp; else -> 16.5.sp }
    val styled = remember(block, onLinkClick) { AssistantMarkdown.inlineText(block.text, onLinkClick = onLinkClick) }
    MarkdownText(
        styled,
        base = InkType.Body.copy(fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight.Bold, color = Ink.Strong),
        modifier = Modifier.padding(top = if (block.level <= 2) 4.dp else 2.dp),
    )
}

@Composable
private fun ItemsBlock(block: AssistantMarkdown.Block.Items, tail: Boolean, onLinkClick: (String, String) -> Unit, color: Color = Ink.Text) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        block.items.forEachIndexed { index, item ->
            val last = tail && index == block.items.lastIndex
            val styled = remember(item, last, onLinkClick) { AssistantMarkdown.inlineText(item.text, caret = last, onLinkClick = onLinkClick).let { if (last) fadingTail(it) else it } }
            // The marker sits in its own column, so a wrapped line lines up with the text above it.
            Row(Modifier.padding(start = (item.depth.coerceAtMost(4) * 16).dp)) {
                if (item.marker != null) Text(item.marker, style = InkType.Body.copy(color = Ink.Muted, fontWeight = FontWeight.Medium), modifier = Modifier.widthIn(min = 24.dp).alignByBaseline())
                // A task's box, and the dot, sit at half a line, whatever size the phone draws text at.
                else if (item.done != null) Box(Modifier.width(28.dp).height(with(LocalDensity.current) { InkType.Body.lineHeight.toDp() }), contentAlignment = Alignment.CenterStart) {
                    Icon(if (item.done) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, stringResource(if (item.done) R.string.assistant_task_done else R.string.assistant_task_open),
                        tint = if (item.done) Ink.Accent else Ink.Muted, modifier = Modifier.size(19.dp))
                } else Box(Modifier.width(17.dp).height(with(LocalDensity.current) { InkType.Body.lineHeight.toDp() }), contentAlignment = Alignment.CenterStart) { Box(Modifier.size(5.dp).clip(CircleShape).background(if (item.depth == 0) Ink.Text else Ink.Faint)) }
                MarkdownText(styled, base = InkType.Body.copy(color = color), modifier = Modifier.weight(1f).then(if (item.marker != null) Modifier.alignByBaseline() else Modifier))
            }
        }
    }
}

@Composable
private fun QuoteBlock(block: AssistantMarkdown.Block.Quote, onLinkClick: (String, String) -> Unit) {
    val inside = remember(block) { AssistantMarkdown.parse(block.text) }
    val callout = when (block.kind) {
        "note" -> Triple(R.string.callout_note, Icons.Rounded.Info, Ink.Accent)
        "tip" -> Triple(R.string.callout_tip, Icons.Rounded.Lightbulb, Ink.Green)
        "important" -> Triple(R.string.callout_important, Icons.Rounded.PriorityHigh, Ink.Accent)
        "warning" -> Triple(R.string.callout_warning, Icons.Rounded.WarningAmber, Ink.Amber)
        "caution" -> Triple(R.string.callout_caution, Icons.Rounded.ReportGmailerrorred, Ink.Red)
        else -> null
    }
    val bar = callout?.third ?: Ink.Faint
    // The bar is as high as what is quoted; code and wide tables in there cannot be asked for their height first.
    Column(Modifier.fillMaxWidth().drawBehind { drawRoundRect(bar, size = Size(3.dp.toPx(), size.height), cornerRadius = CornerRadius(1.5.dp.toPx())) }.padding(start = 15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (callout != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(callout.second, null, tint = bar, modifier = Modifier.size(18.dp))
            Text(stringResource(callout.first), style = InkType.Label.copy(color = Ink.Strong, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 6.dp))
        }
        inside.forEach { part ->
            when (part) {
                is AssistantMarkdown.Block.Fence -> FenceBlock(part.code, BlockShape, writing = false)
                is AssistantMarkdown.Block.Table -> TableBlock(part, BlockShape, onLinkClick)
                else -> ProseBlock(part, tail = false, onLinkClick, color = if (callout == null) Ink.Muted else Ink.Text)
            }
        }
    }
}

/** What a mark in the answer refers to, small and under it. */
@Composable
private fun NoteBlock(block: AssistantMarkdown.Block.Note, onLinkClick: (String, String) -> Unit) {
    val styled = remember(block, onLinkClick) { AssistantMarkdown.inlineText(block.text, onLinkClick = onLinkClick) }
    Row {
        Text(block.label, style = InkType.Meta.copy(color = Ink.Accent, fontWeight = FontWeight.SemiBold), modifier = Modifier.widthIn(min = 18.dp).padding(end = 6.dp).alignByBaseline())
        MarkdownText(styled, base = InkType.Label, modifier = Modifier.weight(1f, fill = false).alignByBaseline())
    }
}

/**
 * Answer text whose inline code sits in grey boxes. The boxes are drawn behind the text, so a selection's
 * highlight shows over them; a span background would be painted over the highlight and hide it.
 */
@Composable
private fun MarkdownText(plain: AnnotatedString, base: TextStyle, modifier: Modifier = Modifier) {
    val named = pilled(plain, base)
    val text = named.text
    val (formulas, high) = formulasIn(text, base)
    // A line with a fraction in it grows; every other keeps its height.
    val style = if (high) base.copy(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None, LineHeightStyle.Mode.Minimum)) else base
    val places = if (formulas.isEmpty()) named.pills else named.pills + formulas
    val codes = remember(text) { text.getStringAnnotations(AssistantMarkdown.CODE_TAG, 0, text.length) }
    if (codes.isEmpty()) {
        Text(text, style = style, inlineContent = places, modifier = modifier)
        return
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text,
        style = style,
        inlineContent = places,
        onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
            val result = layout?.takeIf { it.layoutInput.text == text } ?: return@drawBehind
            val corner = CornerRadius(5.dp.toPx())
            val pad = 1.5.dp.toPx()
            val em = result.layoutInput.style.fontSize.toPx()
            codes.forEach { code ->
                val last = (code.end - 1).coerceAtMost(text.length - 1)
                if (last < code.start) return@forEach
                // One box per line the code runs across.
                for (line in result.getLineForOffset(code.start)..result.getLineForOffset(last)) {
                    val from = maxOf(code.start, result.getLineStart(line))
                    val to = minOf(last, result.getLineEnd(line, visibleEnd = true) - 1)
                    if (to < from) continue
                    val head = result.getBoundingBox(from)
                    val tail = result.getBoundingBox(to)
                    val (top, bottom) = codeBox(result.getLineBaseline(line), em, result.getLineTop(line), result.getLineBottom(line), gap = 2.dp.toPx())
                    drawRoundRect(
                        Ink.FillStrong,
                        topLeft = Offset(minOf(head.left, tail.left) - pad, top),
                        size = Size(maxOf(head.right, tail.right) - minOf(head.left, tail.left) + pad * 2, bottom - top),
                        cornerRadius = corner,
                    )
                }
            }
        },
    )
}

/**
 * Where the box behind inline code begins and ends in a line: around the letters, [em] high, not around the
 * whole line, and never nearer than [gap] to the line's edges, so boxes on two lines stay apart in any font.
 */
internal fun codeBox(baseline: Float, em: Float, lineTop: Float, lineBottom: Float, gap: Float): Pair<Float, Float> =
    maxOf(baseline - 0.94f * em, lineTop + gap) to minOf(baseline + 0.28f * em, lineBottom - gap)

internal data class TableGridMetrics(
    val colWidths: IntArray,
    val rowHeights: IntArray,
    val colOffsets: IntArray,
    val rowOffsets: IntArray,
    val totalWidth: Int,
    val totalHeight: Int,
)

internal fun computeTableGrid(colWidths: IntArray, rowHeights: IntArray): TableGridMetrics {
    val colOffsets = IntArray(colWidths.size)
    var x = 0
    for (c in colWidths.indices) {
        colOffsets[c] = x
        x += colWidths[c]
    }
    val rowOffsets = IntArray(rowHeights.size)
    var y = 0
    for (r in rowHeights.indices) {
        rowOffsets[r] = y
        y += rowHeights[r]
    }
    return TableGridMetrics(colWidths, rowHeights, colOffsets, rowOffsets, x, y)
}

/** A table that scrolls sideways when it is wider than the screen; every column is as wide as its widest cell and every row aligns across columns. */
@Composable
private fun TableBlock(block: AssistantMarkdown.Block.Table, shape: Shape, onLinkClick: (String, String) -> Unit) {
    val rowCount = block.rows.size
    val columns = block.rows.maxOfOrNull { it.size } ?: 0
    if (rowCount == 0 || columns == 0) return
    Box(Modifier.clip(shape).border(1.dp, Ink.Hairline, shape).horizontalScroll(rememberScrollState())) {
        androidx.compose.ui.layout.Layout(
            content = {
                for (row in 0 until rowCount) {
                    val cells = block.rows[row]
                    for (column in 0 until columns) {
                        val styled = remember(cells, column, onLinkClick) { AssistantMarkdown.inlineText(cells.getOrElse(column) { "" }, onLinkClick = onLinkClick) }
                        MarkdownText(
                            styled,
                            base = InkType.Body.copy(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = if (row == 0) FontWeight.Bold else FontWeight.Normal, color = if (row == 0) Ink.Strong else Ink.Text),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                for (row in 0 until rowCount) {
                    Box(Modifier.background(if (row == 0) Ink.Fill else Color.Transparent))
                }
            },
        ) { measurables, _ ->
            val cellCount = rowCount * columns
            val maxCellPx = 240.dp.roundToPx()
            val colWidths = IntArray(columns)
            for (c in 0 until columns) {
                var w = 0
                for (r in 0 until rowCount) {
                    val intrinsic = measurables[r * columns + c].maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity)
                    if (intrinsic > w) w = intrinsic
                }
                colWidths[c] = w.coerceAtMost(maxCellPx)
            }
            val cellPlaceables = Array(cellCount) { index ->
                val c = index % columns
                measurables[index].measure(androidx.compose.ui.unit.Constraints(minWidth = colWidths[c], maxWidth = colWidths[c]))
            }
            val rowHeights = IntArray(rowCount)
            for (r in 0 until rowCount) {
                var h = 0
                for (c in 0 until columns) {
                    val ch = cellPlaceables[r * columns + c].height
                    if (ch > h) h = ch
                }
                rowHeights[r] = h
            }
            val metrics = computeTableGrid(colWidths, rowHeights)
            val bgPlaceables = Array(rowCount) { r ->
                measurables[cellCount + r].measure(androidx.compose.ui.unit.Constraints.fixed(metrics.totalWidth, metrics.rowHeights[r]))
            }
            layout(metrics.totalWidth, metrics.totalHeight) {
                for (r in 0 until rowCount) {
                    bgPlaceables[r].placeRelative(0, metrics.rowOffsets[r])
                }
                for (r in 0 until rowCount) {
                    for (c in 0 until columns) {
                        cellPlaceables[r * columns + c].placeRelative(metrics.colOffsets[c], metrics.rowOffsets[r])
                    }
                }
            }
        }
    }
}

/** A code block, or the picture it describes once all of it is there. */
@Composable
private fun FenceBlock(code: AssistantMarkdown.Code, shape: Shape, writing: Boolean) {
    val kind = diagramKind(code.language).takeIf { !writing && code.text.isNotBlank() }
    if (kind == null) CodeBlock(code, shape) else DiagramBlock(kind, code.text, shape) { CodeBlock(code, shape) }
}

/** Code as an editor pane: the language and a copy button, line numbers, and tinted tokens. */
@Composable
private fun CodeBlock(code: AssistantMarkdown.Code, shape: Shape) {
    val editor = Ink.palette.code
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }
    val lines = remember(code.text) { code.text.lines().size }
    val tinted = remember(code.text, editor) {
        AssistantMarkdown.highlight(code.text, comment = SpanStyle(color = editor.comment, fontStyle = FontStyle.Italic),
            string = SpanStyle(color = editor.string), number = SpanStyle(color = editor.number), keyword = SpanStyle(color = editor.keyword, fontWeight = FontWeight.SemiBold))
    }
    val numbers = remember(lines) { (1..lines).joinToString("\n") }
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, lineHeight = 21.sp)
    Column(Modifier.fillMaxWidth().clip(shape).background(editor.back)) {
        DisableSelection { Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(code.language.ifEmpty { "code" }, style = InkType.Meta.copy(color = editor.dim, fontWeight = FontWeight.Medium), maxLines = 1, modifier = Modifier.weight(1f))
            Row(
                Modifier.heightIn(min = 40.dp).clip(CircleShape).clickable(role = Role.Button) {
                    clipboard.setText(AnnotatedString(code.text))
                    copied = true
                }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy, null, tint = editor.dim, modifier = Modifier.size(14.dp))
                Text(stringResource(if (copied) R.string.assistant_copied else R.string.assistant_copy), fontSize = 12.sp, color = editor.dim, modifier = Modifier.padding(start = 5.dp))
            }
        } }
        Row(Modifier.padding(top = 4.dp, bottom = 14.dp)) {
            if (lines > 1) Text(numbers, style = mono.copy(color = editor.gutter, textAlign = TextAlign.End), modifier = Modifier.padding(start = 16.dp, end = 12.dp))
            Text(tinted, style = mono.copy(color = editor.text), softWrap = false,
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = if (lines > 1) 0.dp else 16.dp, end = 16.dp))
        }
    }
}

/** A bare copy button beside an answer's time. */
@Composable
private fun CopyIcon(text: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }
    val label = stringResource(if (copied) R.string.assistant_copied else R.string.assistant_copy)
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) {
            clipboard.setText(AnnotatedString(text))
            copied = true
        }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy, null, tint = if (copied) Ink.Green else Ink.Muted, modifier = Modifier.size(17.dp)) }
}

@Composable
internal fun CopyButton(text: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }
    PillButton(stringResource(if (copied) R.string.assistant_copied else R.string.assistant_copy), filled = false, icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy) {
        clipboard.setText(AnnotatedString(text))
        copied = true
    }
}

private fun statusNote(turn: AssistantTurn, behindAnother: Boolean, strings: StringResolver): String? = when (turn.status) {
    TurnStatus.QUEUED -> when {
        turn.images.size > turn.attached.size -> strings.get(R.string.assistant_status_uploading_photos, turn.attached.size, turn.images.size)
        turn.steer -> strings.get(R.string.assistant_status_steering)
        behindAnother -> strings.get(R.string.assistant_status_queued_behind)
        else -> null
    }
    TurnStatus.STEERING -> strings.get(R.string.assistant_status_steering)
    TurnStatus.DONE -> if (turn.continued) strings.get(R.string.assistant_status_continued) else null
    TurnStatus.UNKNOWN -> strings.get(R.string.assistant_status_unknown)
    TurnStatus.STOPPED -> strings.get(R.string.assistant_status_stopped)
    TurnStatus.FAILED -> turn.error ?: strings.get(R.string.assistant_status_failed_default)
    else -> null
}

/** What would run if it is allowed: all of it can be read, a long one by scrolling, and it says so. */
@Composable
internal fun CommandBox(text: String, modifier: Modifier = Modifier, ink: Color = Ink.Text, ground: Color = Ink.Fill, hint: Color = Ink.Muted) {
    val scroll = rememberScrollState()
    Column(modifier.fillMaxWidth()) {
        Text(text, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, color = ink,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ground).heightIn(max = 220.dp).verticalScroll(scroll).padding(horizontal = 14.dp, vertical = 12.dp))
        if (scroll.canScrollForward) Text(stringResource(R.string.approval_more_below), style = InkType.Meta.copy(color = hint), modifier = Modifier.padding(start = 14.dp, top = 5.dp))
    }
}

@Composable
internal fun RequestCard(request: GatewayEvent.PromptRequest, actions: AssistantActions) {
    Column(
        Modifier.fillMaxWidth().padding(4.dp).floating(RoundedCornerShape(26.dp), 14.dp).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (request) {
            is GatewayEvent.ApprovalRequested -> {
                Text(stringResource(R.string.assistant_approval_title), style = InkType.Row.copy(fontWeight = FontWeight.SemiBold, color = Ink.Strong))
                if (request.command != null) request.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = InkType.Label) }
                (request.command ?: request.description ?: request.toolName)?.let { CommandBox(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(stringResource(R.string.assistant_approval_deny), filled = false, modifier = Modifier.weight(1f)) { actions.onApprove(request.rpcId, false) }
                    PillButton(stringResource(R.string.assistant_approval_allow_once), filled = true, modifier = Modifier.weight(1f)) { actions.onApprove(request.rpcId, true) }
                }
            }
            is GatewayEvent.ClarifyRequested -> {
                Text(stringResource(R.string.assistant_clarify_title), style = InkType.Row.copy(fontWeight = FontWeight.SemiBold, color = Ink.Strong))
                val answerable = request.questions.filter { it.qid != null }
                if (answerable.isEmpty()) {
                    request.questions.mapNotNull { it.question }.joinToString("\n").takeIf { it.isNotBlank() }?.let { Text(it, style = InkType.Body) }
                    PillButton(stringResource(R.string.assistant_clarify_open_app), filled = true, onClick = actions.onOpenApp)
                } else {
                    var answers by remember(request.rpcId) { mutableStateOf<Map<String, String>>(emptyMap()) }
                    var selectedChoices by remember(request.rpcId) { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        answerable.forEach { q ->
                            val qid = q.qid!!
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                q.question?.takeIf { it.isNotBlank() }?.let { Text(it, style = InkType.Body) }
                                if (q.choices.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        q.choices.forEach { choice ->
                                            val picked = choice in (selectedChoices[qid].orEmpty())
                                            Row(
                                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(if (picked) Ink.FillStrong else Ink.Fill)
                                                    .clickable(role = Role.Button) {
                                                        val next = if (q.multiSelect) {
                                                            val cur = selectedChoices[qid].orEmpty()
                                                            if (choice in cur) cur - choice else cur + choice
                                                        } else {
                                                            listOf(choice)
                                                        }
                                                        selectedChoices = selectedChoices + (qid to next)
                                                        answers = answers + (qid to next.joinToString(", "))
                                                    }
                                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    choice,
                                                    style = InkType.Body.copy(
                                                        fontSize = 14.sp,
                                                        fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                                                        color = if (picked) Ink.Strong else Ink.Text,
                                                    ),
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (picked) Icon(Icons.Rounded.Check, stringResource(R.string.chat_selected), tint = Ink.Primary, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                                val current = answers[qid].orEmpty()
                                Box(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(16.dp)).background(Ink.Fill)
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    val hint = stringResource(if (q.choices.isNotEmpty()) R.string.assistant_clarify_custom_optional else R.string.assistant_clarify_input_hint)
                                    if (current.isEmpty()) Text(
                                        hint,
                                        style = InkType.Label.copy(fontSize = 14.sp),
                                    )
                                    BasicTextField(
                                        value = current,
                                        onValueChange = { typed ->
                                            answers = answers + (qid to typed)
                                            if (typed != selectedChoices[qid].orEmpty().joinToString(", ")) {
                                                selectedChoices = selectedChoices - qid
                                            }
                                        },
                                        textStyle = InkType.Body.copy(fontSize = 14.5.sp),
                                        cursorBrush = SolidColor(Ink.Accent),
                                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
                                    )
                                }
                            }
                        }
                        val ready = answers.values.any { it.isNotBlank() }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton(
                                label = stringResource(R.string.assistant_clarify_submit),
                                filled = true,
                                modifier = Modifier.weight(1f).then(Modifier.graphicsLayer { alpha = if (ready) 1f else 0.45f }),
                            ) {
                                if (ready) actions.onAnswerClarify(request.rpcId, answers)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Footer(
    state: AssistantState,
    draft: String,
    mode: AssistantMode,
    photos: List<String>,
    preparing: Int,
    conversation: Boolean,
    actions: AssistantActions,
    modifier: Modifier = Modifier,
    keepsKeyboard: Boolean = false,
) {
    // The + tray: photo sources, and in a conversation the mode chips that stepped aside for the messages.
    var tray by remember { mutableStateOf(false) }
    Column(modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp, top = 6.dp)) {
        Banner(state.link, actions)
        if (photos.isNotEmpty() || preparing > 0) Row(Modifier.padding(bottom = 10.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.Bottom) {
            photos.forEach { id ->
                Box(Modifier.size(88.dp)) {
                    Box(Modifier.align(Alignment.BottomStart)) {
                        PhotoThumb(actions.thumbnail(id), size = 72.dp)
                    }
                    val removePhotoCd = stringResource(R.string.assistant_photo_remove_cd)
                    Box(
                        Modifier.align(Alignment.TopEnd).size(48.dp)
                            .clickable(role = Role.Button) { actions.onRemovePhoto(id) }
                            .semantics { contentDescription = removePhotoCd },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(26.dp).floating(CircleShape, 6.dp),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Close, null, tint = Ink.Text, modifier = Modifier.size(15.dp)) }
                    }
                }
            }
            val preparingPhotoCd = stringResource(R.string.assistant_photo_preparing_cd)
            repeat(preparing) {
                Box(
                    Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)).background(Ink.Fill)
                        .semantics { contentDescription = preparingPhotoCd },
                    contentAlignment = Alignment.Center,
                ) {
                    TypingDots()
                }
            }
        }
        AnimatedVisibility(
            visible = tray,
            enter = Motion.unfold(LocalCalmMotion.current),
            exit = Motion.fold(LocalCalmMotion.current),
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TrayTile(Icons.Rounded.Image, stringResource(R.string.assistant_photo_pick), Modifier.weight(1f)) { tray = false; actions.onPickPhotos() }
                    TrayTile(Icons.Rounded.PhotoCamera, stringResource(R.string.assistant_photo_take), Modifier.weight(1f)) { tray = false; actions.onTakePhoto() }
                }
                if (conversation) ModeChips(mode, actions.onMode)
            }
        }
        if (!conversation) ModeChips(mode, actions.onMode)
        SlashMenu(draft, state.slash, actions)
        // A queued question has no answer yet either: the same stop must be able to cancel it, or the
        // chats screen has no way out of a question that never reaches the server.
        // While an answer is written, what is typed can go into it or wait for its end.
        val choice = state.steerable && actions.onSendNow != null && mode == AssistantMode.ASK && photos.isEmpty() && preparing == 0 && draft.isNotBlank() && SlashCommand.parse(draft) == null
        var later by rememberSaveable { mutableStateOf(false) }
        if (choice) Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice(stringResource(R.string.assistant_steer_now), !later) { later = false }
            Choice(stringResource(R.string.assistant_steer_later), later) { later = true }
        }
        InputPill(state.busy, draft, mode, photos.isNotEmpty(), keepsKeyboard, onAttach = { tray = !tray }, onSent = { tray = false }, onSend = if (choice && !later) actions.onSendNow!! else actions.onSend, actions = actions)
    }
}

@Composable
private fun TrayTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(BlockShape).background(Ink.Fill).clickable(role = Role.Button, onClick = onClick).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = Ink.Text, modifier = Modifier.size(24.dp))
        Text(label, style = InkType.Label.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Ink.Text), maxLines = 1, modifier = Modifier.padding(top = 8.dp))
    }
}

/** Whether [draft] is a command name being typed: `/` and a name, no space yet. */
internal fun slashQuery(draft: String): String? = draft.takeIf { it.startsWith("/") && it.none { c -> c.isWhitespace() } }

/**
 * Commands, plugins and skills for a `/` at the start of the field, filtered as the name is typed. The
 * rows are read once per bot and filtered here, so typing never waits on the server. Picking one puts
 * `/name ` in the field.
 */
@Composable
private fun SlashMenu(draft: String, slash: SlashCatalog, actions: AssistantActions) {
    val query = slashQuery(draft)
    val open = query != null
    LaunchedEffect(open) { if (open) actions.onSlash() }
    val items = slash.items
    val rows = remember(items, query) { if (items == null || query == null) emptyList() else AssistantProtocol.filterSlash(items, query) }
    // The last rows stay drawn while the menu folds away, so it does not empty before it closes.
    var shown by remember { mutableStateOf(rows) }
    LaunchedEffect(open, rows) {
        if (open) shown = rows
    }
    val calm = LocalCalmMotion.current
    AnimatedVisibility(
        visible = open,
        enter = Motion.unfold(calm),
        exit = Motion.fold(calm),
    ) {
        // The padding above and beside it leaves the shadow room inside the animated bounds.
        Column(Modifier.padding(start = 2.dp, end = 2.dp, top = 12.dp, bottom = 12.dp).fillMaxWidth().floating(BlockShape)) {
            when {
                items == null && slash.failed && !slash.loading -> Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.assistant_slash_load_failed), style = InkType.Label, modifier = Modifier.weight(1f))
                    PillButton(stringResource(R.string.assistant_action_retry_short), filled = false, onClick = actions.onSlash)
                }
                items == null -> Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(label = stringResource(R.string.assistant_slash_loading))
                }
                shown.isEmpty() -> Text(stringResource(R.string.assistant_slash_no_match), style = InkType.Label, modifier = Modifier.padding(16.dp))
                else -> LazyColumn(Modifier.heightIn(max = 264.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    itemsIndexed(shown, key = { _, item -> item.name }) { index, item ->
                        if (index == 0 || shown[index - 1].group != item.group) {
                            Text(item.group, style = InkType.Meta.copy(fontWeight = FontWeight.Medium),
                                modifier = Modifier.padding(start = 16.dp, top = if (index == 0) 4.dp else 10.dp, bottom = 2.dp))
                        }
                        SlashRow(item, query.orEmpty()) { actions.onDraft(item.name + " ") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlashRow(item: SlashItem, query: String, onPick: () -> Unit) {
    val typed = query.removePrefix("/")
    val name = remember(item.name, typed) {
        buildAnnotatedString {
            append(item.name)
            val at = item.name.indexOf(typed, ignoreCase = true).takeIf { typed.isNotEmpty() && it > 0 }
            if (at != null) addStyle(SpanStyle(color = Ink.Strong, fontWeight = FontWeight.Bold), at, at + typed.length)
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onPick).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = InkType.Row.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.description.isNotBlank()) Text(item.description, style = InkType.Label.copy(fontSize = 13.sp, lineHeight = 17.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The model and reasoning new chats run with: the models starred in Hermes first, every model a tap away. */
@Composable
internal fun ModelChip(models: ModelChoice, actions: AssistantActions) {
    var open by remember { mutableStateOf(false) }
    var browsing by remember { mutableStateOf(false) }
    val setup = models.setup
    val modelChipCd = stringResource(R.string.assistant_model_chip_cd)
    Box {
        Row(
            Modifier.clip(CircleShape).background(Ink.Fill)
                .clickable(role = Role.Button) { browsing = false; open = true }
                .semantics { contentDescription = modelChipCd }
                .heightIn(min = 40.dp)
                .padding(start = 14.dp, end = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val effort = EFFORTS.firstOrNull { it.first == setup.effort && it.first != null }?.second?.let { stringResource(it) }
            Text(
                listOfNotNull(setup.model?.let { modelName(it.model) } ?: stringResource(R.string.assistant_model_default), effort).joinToString(" · "),
                style = InkType.Label.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Ink.Text),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 168.dp),
            )
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Ink.Muted, modifier = Modifier.size(18.dp))
        }
        InkMenu(expanded = open, onDismiss = { open = false }, modifier = Modifier.heightIn(max = 440.dp).width(MODELS_WIDTH)) {
            val pick: (AssistantModel?) -> Unit = { open = false; actions.onModel(it) }
            if (browsing) AllModels(models, onBack = { browsing = false }, onRetry = actions.onBrowseModels, onPick = pick)
            else {
                MenuLabel(stringResource(R.string.assistant_menu_thinking))
                EffortChips(setup.effort, actions.onEffort)
                MenuLabel(stringResource(R.string.assistant_menu_model))
                ModelRow(stringResource(R.string.assistant_model_default), stringResource(R.string.assistant_model_default_provider), setup.model == null) { pick(null) }
                models.favourites.forEach { entry ->
                    ModelRow(modelName(entry.model), entry.provider, entry == setup.model) { pick(entry) }
                }
                setup.model?.takeIf { it !in models.favourites }?.let { entry ->
                    ModelRow(modelName(entry.model), entry.provider, true) { pick(entry) }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp).clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button) { browsing = true; actions.onBrowseModels() }
                        .heightIn(min = 44.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.assistant_model_all), style = InkType.Row.copy(fontSize = 15.sp), modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** Reasoning levels offered, as Hermes's composer offers them; null leaves Hermes's setting. */
private val EFFORTS = listOf(
    null to R.string.assistant_effort_default,
    "none" to R.string.assistant_effort_none,
    "low" to R.string.assistant_effort_low,
    "medium" to R.string.assistant_effort_medium,
    "high" to R.string.assistant_effort_high,
    "xhigh" to R.string.assistant_effort_xhigh,
)

@Composable
internal fun EffortChips(effort: String?, onEffort: (String?) -> Unit, standard: Boolean = true) {
    Row(
        Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Hermes's own setting is only a choice where another one can be made over it.
        EFFORTS.filter { standard || it.first != null }.forEach { (value, labelRes) ->
            val selected = value == effort
            Choice(stringResource(labelRes), selected) { onEffort(value) }
        }
    }
}

/** One of a row of choices: ink when picked, grey when not. */
@Composable
internal fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape).background(if (selected) Ink.Primary else if (Ink.dark) Ink.FillStrong else Ink.Fill)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 40.dp).padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = InkType.Label.copy(fontWeight = FontWeight.Medium, color = if (selected) Ink.OnPrimary else Ink.Text), maxLines = 1)
    }
}

@Composable
private fun MenuLabel(text: String) {
    Text(text, style = InkType.Meta.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 18.dp, top = 8.dp, bottom = 6.dp))
}

/** Every signed-in provider's models, searchable. */
@Composable
private fun AllModels(models: ModelChoice, onBack: () -> Unit, onRetry: () -> Unit, onPick: (AssistantModel) -> Unit) {
    var query by remember { mutableStateOf("") }
    val hint = stringResource(R.string.assistant_model_search_hint)
    val catalog = models.catalog
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onBack).heightIn(min = 40.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.menu_back_cd), tint = Ink.Muted, modifier = Modifier.size(20.dp))
        Text(stringResource(R.string.assistant_model_all), style = InkType.Row.copy(fontSize = 15.sp), modifier = Modifier.weight(1f).padding(start = 4.dp))
        if (catalog.loading) TypingDots(Modifier.padding(end = 6.dp), dot = 5.dp)
    }
    BasicTextField(
        value = query,
        onValueChange = { query = it },
        singleLine = true,
        textStyle = InkType.Body.copy(fontSize = 14.sp),
        cursorBrush = SolidColor(Ink.Accent),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint }.padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(CircleShape).background(if (Ink.dark) Ink.FillStrong else Ink.Fill)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        decorationBox = { field ->
            Box {
                if (query.isEmpty()) Text(hint, fontSize = 14.sp, color = Ink.Muted)
                field()
            }
        },
    )
    val needle = query.trim().lowercase()
    val shown = remember(catalog.providers, needle) {
        catalog.providers.mapNotNull { provider ->
            val hits = provider.models.mapNotNull { entry ->
                val label = modelName(entry.model)
                if (needle.isEmpty() || entry.model.lowercase().contains(needle) || label.lowercase().contains(needle) ||
                    provider.name.lowercase().contains(needle)
                ) entry to label else null
            }
            if (hits.isEmpty()) null else provider to hits
        }
    }
    when {
        catalog.failed -> Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.assistant_model_load_failed), fontSize = 13.sp, color = Ink.Muted, modifier = Modifier.weight(1f))
            PillButton(stringResource(R.string.assistant_action_retry_short), filled = false, onClick = onRetry)
        }
        shown.isEmpty() && !catalog.loading -> Text(
            stringResource(if (needle.isEmpty()) R.string.assistant_model_no_providers else R.string.assistant_model_no_match),
            fontSize = 13.sp, color = Ink.Muted, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
    // Hundreds of them: only those in sight are made. The menu asks its content for a size of its own, so the list has one.
    if (shown.isNotEmpty()) LazyColumn(Modifier.width(MODELS_WIDTH).height((shown.sumOf { it.second.size } * 50 + shown.size * 34).coerceAtMost(320).dp)) {
        shown.forEach { (provider, hits) ->
            item(contentType = "provider") { MenuLabel(provider.name) }
            items(hits, contentType = { "model" }) { (entry, label) -> ModelRow(label, entry.model, entry == models.setup.model) { onPick(entry) } }
        }
    }
}

private val MODELS_WIDTH = 288.dp

@Composable
internal fun ModelRow(name: String, provider: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (!selected) Color.Transparent else if (Ink.dark) Ink.FillStrong else Ink.Fill)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(name, style = InkType.Row.copy(fontSize = 15.sp, lineHeight = 20.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(provider, style = InkType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Rounded.Check, null, tint = Ink.Primary, modifier = Modifier.padding(start = 8.dp).size(18.dp))
    }
}

private val MODEL_CONTEXT = Regex("\\[([^\\]]+)]$")

/** "claude-opus-5-5[1m]" reads "Opus 5.5 · 1M", "gpt-6.1-sol" reads "GPT 6.1 Sol". */
internal fun modelName(id: String): String {
    val context = MODEL_CONTEXT.find(id)?.groupValues?.get(1)
    val words = mutableListOf<String>()
    id.substringBefore('[').removePrefix("claude-").split('-', '_', '/').filter { it.isNotEmpty() }.forEach { part ->
        val number = part.all { it.isDigit() || it == '.' }
        if (number && words.lastOrNull()?.last()?.isDigit() == true) words[words.lastIndex] = words.last() + "." + part
        else words += when {
            part in UPPER -> part.uppercase()
            part.first().isLetter() -> part.replaceFirstChar { it.uppercase() }
            else -> part
        }
    }
    val name = words.joinToString(" ").ifEmpty { id }
    return if (context != null) "$name · ${context.uppercase()}" else name
}

private val UPPER = setOf("gpt", "glm", "oss")

@Composable
private fun ModeChips(mode: AssistantMode, onMode: (AssistantMode) -> Unit) {
    Row(Modifier.padding(bottom = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AssistantMode.entries.forEach { entry -> Choice(stringResource(modeLabelRes(entry)), entry == mode) { onMode(entry) } }
    }
}

private fun modeLabelRes(mode: AssistantMode): Int = when (mode) {
    AssistantMode.ASK -> R.string.assistant_mode_ask
    AssistantMode.SEARCH -> R.string.assistant_mode_search
    AssistantMode.TRANSLATE -> R.string.assistant_mode_translate
    AssistantMode.SUMMARY -> R.string.assistant_mode_summary
}

internal data class BannerSpec(
    val message: String,
    val steps: List<String>,
    val button: String,
    val filled: Boolean,
)

internal fun bannerSpec(link: AssistantLink, strings: StringResolver): BannerSpec? = when (link) {
    AssistantLink.SignedOut -> BannerSpec(
        message = strings.get(R.string.assistant_banner_signed_out),
        steps = listOf(
            strings.get(R.string.assistant_banner_signed_out_step1),
            strings.get(R.string.assistant_banner_signed_out_step2),
        ),
        button = strings.get(R.string.assistant_banner_open_app),
        filled = true,
    )
    AssistantLink.Unsupported -> BannerSpec(
        message = strings.get(R.string.assistant_banner_unsupported),
        steps = listOf(
            strings.get(R.string.assistant_banner_unsupported_step1),
            strings.get(R.string.assistant_banner_unsupported_step2),
        ),
        button = strings.get(R.string.assistant_banner_recheck),
        filled = false,
    )
    is AssistantLink.Backoff -> BannerSpec(
        message = strings.get(R.string.assistant_banner_backoff),
        steps = listOf(
            strings.get(R.string.assistant_banner_backoff_step1),
            strings.get(R.string.assistant_banner_backoff_step2),
            strings.get(R.string.assistant_banner_backoff_step3),
        ),
        button = strings.get(R.string.assistant_banner_reconnect),
        filled = false,
    )
    else -> null
}

/**
 * Builds clipboard diagnostics text for [Banner] by reusing already-sanitized diagnostics
 * (G8 `HermesApiClient.lastDiagnostics` and/or `DiagnosticsLogger` recent lines) without collecting
 * any new server address or credentials.
 */
internal fun connectionDiagnosticsText(
    link: AssistantLink,
    lastApiDiagnostics: String?,
    recentLog: String?,
): String {
    val stateName = when (link) {
        AssistantLink.SignedOut -> "SignedOut"
        AssistantLink.Unsupported -> "Unsupported"
        is AssistantLink.Backoff -> "Backoff(attempt=${link.attempt})"
        else -> link::class.java.simpleName
    }
    val apiDiag = lastApiDiagnostics?.trim().orEmpty()
    val logTail = recentLog?.trim()?.lines()?.takeLast(20)?.joinToString("\n").orEmpty()
    return buildString {
        appendLine("State: $stateName")
        if (apiDiag.isNotEmpty()) {
            appendLine(apiDiag)
        } else if (logTail.isNotEmpty()) {
            appendLine(logTail)
        }
    }.trim()
}

@Composable
internal fun Banner(link: AssistantLink, actions: AssistantActions, modifier: Modifier = Modifier, ground: Color = Ink.Fill) {
    Banner(link = link, onOpenApp = actions.onOpenApp, onRetry = actions.onRetry, modifier = modifier, ground = ground)
}

@Composable
internal fun Banner(link: AssistantLink, onOpenApp: () -> Unit, onRetry: () -> Unit, modifier: Modifier = Modifier, ground: Color = Ink.Fill) {
    val strings = rememberStringResolver()
    val spec = bannerSpec(link, strings) ?: return
    val action = if (link == AssistantLink.SignedOut) onOpenApp else onRetry
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var copied by remember(link) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_000)
            copied = false
        }
    }
    Column(
        modifier.fillMaxWidth().padding(bottom = 10.dp).clip(BlockShape).background(ground).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(spec.message, style = InkType.Row.copy(fontSize = 15.sp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            spec.steps.forEach { step ->
                Text(step, style = InkType.Label.copy(fontSize = 13.sp, lineHeight = 19.sp))
            }
        }
        Row(
            Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillButton(spec.button, filled = spec.filled, onClick = action)
            PillButton(
                label = stringResource(if (copied) R.string.assistant_copied else R.string.assistant_banner_copy_diagnostics),
                filled = false,
                icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
            ) {
                val recent = runCatching { com.hermeswebui.android.data.DiagnosticsLogger.recentText(context) }.getOrNull()
                val text = connectionDiagnosticsText(link, com.hermeswebui.android.data.HermesApiClient.lastDiagnostics, recent)
                clipboard.setText(AnnotatedString(text))
                copied = true
            }
        }
    }
}

@Composable
private fun InputPill(
    answering: Boolean,
    draft: String,
    mode: AssistantMode,
    hasPhotos: Boolean,
    /** Whether the next message is likely typed right away, as in a chat; the quick panel gives its room to the answer. */
    keepsKeyboard: Boolean,
    onAttach: () -> Unit,
    onSent: () -> Unit,
    onSend: () -> Unit,
    actions: AssistantActions,
) {
    // The field keeps its own cursor; a draft set from outside (a picked command) puts it at the end.
    var field by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
    LaunchedEffect(draft) {
        if (field.text != draft) {
            field = TextFieldValue(draft, TextRange(draft.length))
        }
    }
    val enabled = draft.isNotBlank() || hasPhotos
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val view = LocalView.current
    val turn = rememberMessageField()
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).glass(RoundedCornerShape(27.dp)).padding(horizontal = 1.dp), verticalAlignment = Alignment.Bottom) {
            val attachCd = stringResource(R.string.assistant_input_attach_cd)
            Box(
                Modifier.size(52.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onAttach).semantics { contentDescription = attachCd },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Add, null, tint = Ink.Text, modifier = Modifier.size(26.dp)) }
            val inputFieldCd = stringResource(R.string.assistant_input_field_cd)
            Box(Modifier.weight(1f)) { turn.Field { mine -> BasicTextField(
                value = field,
                onValueChange = {
                    if (mine()) {
                        field = it
                        if (it.text != draft) actions.onDraft(it.text)
                    }
                },
                textStyle = InkType.Body,
                cursorBrush = SolidColor(Ink.Accent),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().focusRequester(turn.focus).padding(end = 4.dp, top = 14.dp, bottom = 14.dp).semantics { contentDescription = inputFieldCd },
                decorationBox = { inner ->
                    Box {
                        if (draft.isEmpty()) {
                            val bot = LocalBot.current
                            Text(
                                if (mode == AssistantMode.ASK && bot != null) stringResource(R.string.assistant_placeholder_ask_bot, bot.name) else stringResource(placeholderRes(mode)),
                                style = InkType.Body.copy(color = Ink.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
            ) } }
            when {
                answering && draft.isBlank() && !hasPhotos -> InputAction(stringResource(R.string.assistant_input_stop_cd), Ink.Primary, onClick = actions.onStop) {
                    Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(Ink.OnPrimary))
                }
                // An empty field offers the call instead of an empty send.
                !enabled && actions.onVoice != null -> InputAction(stringResource(R.string.chat_action_voice_start), Color.Transparent, onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    keyboard?.hide()
                    focus.clearFocus()
                    actions.onVoice.invoke()
                }) { Icon(Icons.Rounded.Mic, null, tint = Ink.Text, modifier = Modifier.size(24.dp)) }
                else -> InputAction(stringResource(R.string.room_send_cd), if (enabled) Ink.Primary else Ink.FillStrong, enabled, onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (!keepsKeyboard) {
                        keyboard?.hide()
                        focus.clearFocus()
                    }
                    turn.sent(typing = keepsKeyboard)
                    field = TextFieldValue()
                    onSent()
                    onSend()
                }) { Icon(Icons.Rounded.ArrowUpward, null, tint = if (enabled) Ink.OnPrimary else Ink.Muted, modifier = Modifier.size(21.dp)) }
            }
    }
}

/**
 * Each message has a field of its own. A keyboard that was still composing its last word hands that word in late;
 * into the same field it would bring back what was just sent. While one goes on typing, the next field takes the
 * keyboard over from the last one, so it stays up.
 */
@Stable
internal class MessageField {
    val focus = FocusRequester()
    private var number by mutableIntStateOf(0)
    private var goesOn = false

    /** The message was sent; with [typing] the keyboard stays for the next one. */
    fun sent(typing: Boolean) {
        goesOn = typing
        number++
    }

    /** [content] is told whether it is still the field of the message being written. */
    @Composable
    fun Field(content: @Composable (mine: () -> Boolean) -> Unit) {
        key(number) {
            val own = number
            content { own == number }
            LaunchedEffect(Unit) { if (own > 0 && goesOn) runCatching { focus.requestFocus() } }
        }
    }
}

@Composable
internal fun rememberMessageField(): MessageField = remember { MessageField() }

/** The round button at the end of an input field. */
@Composable
internal fun InputAction(label: String, ground: Color, enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val scale = pressScale(press)
    Box(
        Modifier.size(52.dp).clickable(press, indication = null, enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(40.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(ground), contentAlignment = Alignment.Center) { content() }
    }
}

private fun placeholderRes(mode: AssistantMode): Int = when (mode) {
    AssistantMode.ASK -> R.string.assistant_placeholder_ask
    AssistantMode.SEARCH -> R.string.assistant_placeholder_search
    AssistantMode.TRANSLATE -> R.string.assistant_placeholder_translate
    AssistantMode.SUMMARY -> R.string.assistant_placeholder_summary
}

@Composable
internal fun PhotoThumb(image: ImageBitmap?, size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(18.dp)).background(Ink.Fill)) {
        if (image != null) Image(image, contentDescription = stringResource(R.string.assistant_photo_attached_cd), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** The newest characters of a streaming answer fade out towards the end, so each word arrives softly. */
private fun fadingTail(text: AnnotatedString, length: Int = 10): AnnotatedString {
    // The last two characters are the caret.
    val end = (text.length - 2).coerceAtLeast(0)
    val start = (end - length).coerceAtLeast(0)
    if (end <= start) return text
    return buildAnnotatedString {
        append(text)
        addStyle(
            SpanStyle(brush = Brush.horizontalGradient(listOf(Ink.Text, Ink.Text.copy(alpha = 0.6f), Ink.Text.copy(alpha = 0.2f)))),
            start, end,
        )
    }
}
