package com.hermeswebui.android.assistant

import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.TextFields
import com.hermeswebui.android.webapp.GatewayEvent
import com.hermeswebui.android.webapp.RpcId
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.hermeswebui.android.R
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
    /** Starts a voice call in this conversation; null offers no voice button. */
    val onVoice: (() -> Unit)? = null,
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
    SyncRoseTheme()
    val calm = rememberCalmMotion()
    // Text drawn without a style of its own (buttons, chips) follows the picked font too.
    CompositionLocalProvider(LocalCalmMotion provides calm, LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = HermesFonts.family),
        LocalImageLoader provides actions.loadImage, LocalImageSaver provides actions.saveImage) {
        Panel(state, draft, mode, photos, preparing, replaceable, models, actions)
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
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
    val conversation = state.turns.isNotEmpty() || state.requests.isNotEmpty()
    var expanded by remember { mutableStateOf(false) }
    // Back steps down one level at a time: a large panel becomes small before the panel closes.
    BackHandler { if (expanded) expanded = false else actions.onClose() }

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
                .background(Rose.Scrim)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = actions.onClose)
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .padding(top = 12.dp)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = (1f - appear.value) * 22.dp.toPx()
                    alpha = appear.value
                }
                .clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp))
                .background(Rose.Panel)
                // Swallows taps on the panel itself, so only the scrim closes it.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
        ) {
            DotGrid(Modifier.fillMaxWidth().height(180.dp))
            PearlEdge(Modifier.align(Alignment.TopCenter))
            Column(Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
                Header(state, expanded, onExpand = { expanded = !expanded }, actions)
                // The body takes what the header, the input and the keyboard leave, up to its own height;
                // expanded, it takes all of it. Sized in layout, so nothing here recomposes with the keyboard.
                Box(
                    Modifier
                        .weight(1f, fill = expanded)
                        .then(if (expanded) Modifier else Modifier.height(if (conversation) CHAT_BODY else IDLE_BODY))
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
private fun Header(state: AssistantState, expanded: Boolean, onExpand: () -> Unit, actions: AssistantActions) {
    val turn = state.activeTurn
    val connecting = state.link is AssistantLink.Minting || state.link is AssistantLink.Connecting || state.link is AssistantLink.Attaching
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        AssistantAvatar(working = turn != null || connecting, answersDone = state.turns.count { it.status == TurnStatus.DONE })
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text("Hermes", style = RoseType.Wordmark, maxLines = 1)
            val (label, color) = if (turn != null) "WRITING" to Rose.Deep else linkLabel(state.link)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(color, blinking = turn != null || connecting)
                Text(label, style = RoseType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
                if (turn != null) Elapsed(turn.id)
            }
        }
        if (state.turns.isNotEmpty() && !state.busy) RoundIcon(Icons.Rounded.EditNote, stringResource(R.string.chat_action_new), onClick = actions.onNewChat)
        if (state.storedId != null) RoundIcon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.assistant_open_in_app_cd), onClick = actions.onOpenApp)
        RoundIcon(
            if (expanded) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
            stringResource(if (expanded) R.string.assistant_collapse_cd else R.string.assistant_expand_cd),
            onClick = onExpand,
        )
        RoundIcon(Icons.Rounded.Close, stringResource(R.string.media_close_cd), filled = true, onClick = actions.onClose)
    }
}

/**
 * Design rule (`design.md` §5, A8): visible status labels (`ONLINE`, `CONNECTING`, `OFFLINE`,
 * `WRITING`, `READING`, `THINKING`) intentionally stay uppercase English because [RoseType.Meta]
 * uses monospace typography whose metrics/tracking break when falling back to Korean glyphs.
 * Screen-reader descriptions remain Korean.
 */
internal fun linkLabel(link: AssistantLink) = when (link) {
    AssistantLink.Ready -> "ONLINE" to Rose.Online
    is AssistantLink.Minting, is AssistantLink.Connecting, is AssistantLink.Attaching -> "CONNECTING" to Rose.Rose
    is AssistantLink.Backoff -> "OFFLINE" to Rose.Muted
    AssistantLink.SignedOut -> "SIGN-IN NEEDED" to Rose.Deep
    AssistantLink.Unsupported -> "NO GATEWAY" to Rose.Deep
    AssistantLink.Idle -> "STANDBY" to Rose.Border
}

/** " · 00:12" after WRITING: how long the answer has been running. */
@Composable
internal fun Elapsed(turnId: String) {
    val started = remember(turnId) { System.currentTimeMillis() }
    val now = remember(turnId) { mutableLongStateOf(started) }
    LaunchedEffect(turnId) {
        while (true) {
            now.longValue = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val seconds = ((now.longValue - started) / 1_000).coerceAtLeast(0)
    Text(" · %02d:%02d".format(seconds / 60, seconds % 60), style = RoseType.Meta, maxLines = 1)
}

/** The starred models, the full list as far as it was read, and what new chats are created with. */
internal data class ModelChoice(val favourites: List<AssistantModel>, val setup: ChatSetup, val catalog: Catalog)

@Composable
private fun Greeting(models: ModelChoice, actions: AssistantActions) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.chat_greeting_eyebrow), style = RoseType.Label)
            BeatingHeart(Modifier.padding(start = 6.dp))
            Spacer(Modifier.weight(1f))
            ModelChip(models, actions)
        }
        Text(stringResource(R.string.chat_greeting_prompt), style = RoseType.Greeting, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
internal fun Conversation(state: AssistantState, replaceable: Boolean, actions: AssistantActions) {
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
            contentPadding = PaddingValues(top = 14.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(state.history, key = { index, _ -> "history-$index" }, contentType = { _, _ -> "history" }) { index, row ->
                // The bot is named once per answer, not on each part a tool call split it into.
                HistoryItem(row, named = index == 0 || state.history[index - 1].role == HistoryRole.USER)
            }
            items(state.turns, key = { it.id }, contentType = { "turn" }) { turn ->
                // Fades in; no placement animation, which made the growing answer stutter.
                Box(Modifier.animateItem(placementSpec = null)) {
                    TurnItem(
                        turn,
                        canReplace = replaceable && turn.id == lastTurn && turn.mode == AssistantMode.TRANSLATE,
                        behindAnother = activeTurn != null && activeTurn != turn.id,
                        actions = actions,
                    )
                }
            }
            items(state.requests, key = { it.rpcId.json }, contentType = { "request" }) { request ->
                Box(Modifier.animateItem(placementSpec = null)) { RequestCard(request, actions) }
            }
        }
        if (!follow && !atBottom) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(Rose.Soft)
                    .clickable(role = Role.Button) {
                        follow = true
                        scope.launch { if (count > 0) list.animateScrollToItem(count - 1, Int.MAX_VALUE / 2) }
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Rose.ChipText, modifier = Modifier.size(16.dp))
                Text(stringResource(R.string.assistant_jump_latest), fontSize = 12.sp, color = Rose.ChipText)
            }
        }
    }
}

@Composable
private fun TurnItem(turn: AssistantTurn, canReplace: Boolean, behindAnother: Boolean, actions: AssistantActions) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.align(Alignment.End).widthIn(max = 300.dp), horizontalAlignment = Alignment.End) {
            if (turn.mode != AssistantMode.ASK) Text(turn.mode.name, style = RoseType.Meta, modifier = Modifier.padding(bottom = 4.dp, end = 4.dp))
            if (turn.images.isNotEmpty()) Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                turn.images.forEach { id -> PhotoThumb(actions.thumbnail(id), size = 74.dp) }
            }
            if (turn.question.isNotEmpty()) QuestionBubble(turn.question, maxLines = 8)
            if (turn.askedAt != null && (turn.question.isNotEmpty() || turn.images.isNotEmpty())) {
                ClockLabel(turn.askedAt, Modifier.padding(top = 4.dp, end = 4.dp))
            }
        }
        Column(Modifier.padding(top = 14.dp)) {
            BotName()
            val answer = turn.answer
            val shown = smoothReveal(turn.id, answer)
            val writing = turn.status == TurnStatus.STREAMING || shown.length < answer.length
            when {
                shown.isNotEmpty() -> Answer(shown, writing)
                // Waiting for the socket or the chat looks the same as waiting for the answer: one calm indicator.
                turn.status.active || (turn.status == TurnStatus.QUEUED && !behindAnother) -> ThinkingIndicator()
                turn.status == TurnStatus.DONE -> Text(stringResource(R.string.assistant_empty_answer), style = RoseType.Label)
            }
            val strings = rememberStringResolver()
            statusNote(turn, behindAnother, strings)?.let {
                Text(it, style = RoseType.Label, color = if (turn.status == TurnStatus.FAILED) Rose.ChipText else Rose.Muted, modifier = Modifier.padding(top = 8.dp))
            }
            when {
                turn.status == TurnStatus.FAILED || turn.status == TurnStatus.STOPPED -> Row(
                    Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PillButton(stringResource(R.string.room_outgoing_resend), filled = false, icon = Icons.Rounded.Refresh) { actions.onAgain(turn.id) }
                    // What arrived before a stop is still worth keeping.
                    if (answer.isNotEmpty() && !writing) CopyButton(answer)
                }
                turn.status == TurnStatus.DONE && answer.isNotEmpty() && !writing -> AnswerActions(answer, canReplace, actions)
            }
            // The answer's completion time, once its text has finished drawing.
            if (!writing && turn.answeredAt != null) ClockLabel(turn.answeredAt, Modifier.padding(top = 8.dp))
        }
    }
}

/** Who answers in this conversation; null in the quick panel, which names nobody. */
internal data class Bot(val name: String, val image: ImageBitmap?)

internal val LocalBot = compositionLocalOf<Bot?> { null }

/** A bot's picture in a ringed circle; the Hermes icon stands in for a bot without one. */
@Composable
internal fun BotAvatar(image: ImageBitmap?, size: Dp, modifier: Modifier = Modifier) {
    val ring = modifier.size(size).border(1.5.dp, Rose.Petal, CircleShape).padding(2.5.dp).clip(CircleShape).background(Rose.Soft)
    if (image != null) Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = ring)
    else Image(painterResource(R.drawable.hermes_agent_icon), contentDescription = null, contentScale = ContentScale.Crop, modifier = ring)
}

/** The bot's picture and @name above its answer. */
@Composable
private fun BotName() {
    val bot = LocalBot.current ?: return
    Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BotAvatar(bot.image, 42.dp)
        Text("@${bot.name}", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Rose.ChipText, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
    }
}

/**
 * The user's own words. A tap opens its menu: copy the message or select part of it. A long one is cut at [maxLines] and opens in full from "전체 보기".
 */
@Composable
internal fun QuestionBubble(text: String, maxLines: Int) {
    val shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
    var open by remember(text) { mutableStateOf(false) }
    var cut by remember(text) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val view = LocalView.current
    Column(horizontalAlignment = Alignment.End) {
        Box {
            Text(
                text,
                style = RoseType.Body.copy(fontSize = 15.5.sp, lineHeight = 24.sp),
                maxLines = if (open) Int.MAX_VALUE else maxLines,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!open) cut = it.hasVisualOverflow },
                modifier = Modifier
                    .shadow(6.dp, shape, ambientColor = Lilac.copy(alpha = 0.3f), spotColor = Lilac.copy(alpha = 0.3f))
                    .clip(shape).background(if (menu) Rose.Petal.copy(alpha = 0.55f) else Rose.Bubble)
                    .combinedClickable(onLongClick = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); menu = true }) { menu = true }
                    .padding(horizontal = 15.dp, vertical = 11.dp),
            )
            DropdownMenu(
                expanded = menu,
                onDismissRequest = { menu = false },
                shape = RoundedCornerShape(18.dp),
                containerColor = Rose.Panel,
                border = BorderStroke(1.dp, Rose.Border),
                shadowElevation = 6.dp,
            ) {
                BubbleMenuRow(Icons.Rounded.ContentCopy, stringResource(R.string.assistant_menu_copy_message)) {
                    menu = false
                    clipboard.setText(AnnotatedString(text))
                    view.performHapticFeedback(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
                }
                BubbleMenuRow(Icons.Rounded.TextFields, stringResource(R.string.assistant_menu_select_text)) {
                    menu = false
                    selecting = true
                }
            }
        }
        if (cut || open) Text(stringResource(if (open) R.string.assistant_collapse_bubble else R.string.assistant_expand_bubble), style = RoseType.Meta.copy(color = Rose.ChipText, fontSize = 12.sp),
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { open = !open }
                .heightIn(min = 32.dp).padding(horizontal = 8.dp, vertical = 8.dp))
    }
    if (selecting) SelectTextDialog(text) { selecting = false }
}

@Composable
private fun BubbleMenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.widthIn(min = 200.dp).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Rose.Deep, modifier = Modifier.size(18.dp))
        Text(label, fontSize = 15.sp, color = Rose.Text, modifier = Modifier.padding(start = 12.dp))
    }
}

/**
 * The whole message, already selected, so its handles can be dragged to any part of it. Laid out like
 * the app's other dialogs; the text sits in the same bubble it came from.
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
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Rose.Panel).border(1.dp, Rose.Border, RoundedCornerShape(26.dp))
                .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(Rose.Soft), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.TextFields, null, tint = Rose.Deep, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(stringResource(R.string.assistant_menu_select_text), style = RoseType.Body.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
                    Text(stringResource(R.string.assistant_select_text_hint), style = RoseType.Label)
                }
            }
            BasicTextField(
                value = value,
                // Read only: only the selection may change.
                onValueChange = { value = value.copy(selection = it.selection) },
                readOnly = true,
                textStyle = RoseType.Body.copy(fontSize = 15.5.sp, lineHeight = 24.sp),
                cursorBrush = SolidColor(Rose.Deep),
                modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 380.dp).focusRequester(focus)
                    .clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(Rose.Bubble)
                    .border(1.dp, Rose.Petal.copy(alpha = 0.6f), RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                    .padding(horizontal = 15.dp, vertical = 12.dp),
            )
            Text(
                if (whole) stringResource(R.string.assistant_select_all_count, text.length) else stringResource(R.string.assistant_select_partial_count, picked.length),
                style = RoseType.Meta.copy(color = Rose.ChipText),
                modifier = Modifier.align(Alignment.End),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(R.string.media_close_cd), filled = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                PillButton(stringResource(if (whole) R.string.assistant_copy_all else R.string.assistant_copy_selected), filled = true, icon = Icons.Rounded.ContentCopy, modifier = Modifier.weight(1f)) {
                    clipboard.setText(AnnotatedString(picked.ifEmpty { value.text }))
                    view.performHapticFeedback(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
                    onDismiss()
                }
            }
        }
    }
}

/** One row of the transcript from before this screen's own turns. */
@Composable
private fun HistoryItem(row: HistoryRow, named: Boolean) {
    when (row.role) {
        HistoryRole.USER -> {
            // A photo the user sent is an `@image:` line in the stored text: it shows as a picture above the words.
            val media = remember(row.text) { AssistantMedia.extract(row.text) }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (media.sources.isNotEmpty()) MediaStrip(media.sources, end = true)
                if (media.text.isNotEmpty()) Box(Modifier.widthIn(max = 320.dp)) { QuestionBubble(media.text, maxLines = 12) }
                row.at?.let { ClockLabel(it, Modifier.padding(top = 2.dp, end = 4.dp)) }
            }
        }
        HistoryRole.ASSISTANT -> Column {
            if (named) BotName()
            Answer(row.text, writing = false)
            row.at?.let { ClockLabel(it, Modifier.padding(top = 8.dp)) }
        }
    }
}

/** A message's own time under its bubble: always 24-hour `HH:mm`, in the device's locale, never the server's. */
@Composable
private fun ClockLabel(at: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val label = remember(context, at) { AssistantClock.format(context, at) }
    Text(label, fontSize = 12.sp, color = Rose.Muted, modifier = modifier)
}

/** The answer block by block: settled prefix chunks are cached for both media extraction and Markdown parsing. */
@Composable
internal fun Answer(shown: String, writing: Boolean, showMedia: Boolean = true) {
    // Images the answer names are drawn as pictures under its text, not as their Markdown or file path.
    // Without [showMedia] (a group chat's text from another machine) nothing it names is fetched or drawn.
    val mediaExtractor = remember { AssistantMedia.IncrementalExtractor() }
    val media = remember(shown, showMedia) { if (showMedia) mediaExtractor.extract(shown) else AssistantMedia.Extraction(shown, emptyList()) }
    val parser = remember { AssistantMarkdown.IncrementalParser() }
    val blocks = remember(media.text) { parser.parse(media.text) }
    val uriHandler = LocalUriHandler.current
    var pendingLink by remember { mutableStateOf<Pair<String, String>?>(null) }
    var linkError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val openUrl: (String) -> Unit = remember(uriHandler, context) {
        { url ->
            if (!AssistantMarkdown.isSafeWebUrl(url)) {
                linkError = context.getString(R.string.assistant_link_unopenable)
            } else {
                runCatching { uriHandler.openUri(url) }.onFailure {
                    linkError = context.getString(R.string.assistant_link_no_app)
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
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
            blocks.forEachIndexed { index, block ->
                val tail = writing && index == blocks.lastIndex
                when (block) {
                    is AssistantMarkdown.Block.Paragraph -> {
                        val styled = remember(block, tail, onLinkClick) { AssistantMarkdown.inlineText(block.text, caret = tail, onLinkClick = onLinkClick).let { if (tail) shimmerTail(it) else it } }
                        MarkdownText(styled, style = RoseType.Body)
                    }
                    is AssistantMarkdown.Block.Heading -> HeadingBlock(block, onLinkClick)
                    is AssistantMarkdown.Block.Items -> ItemsBlock(block, tail, onLinkClick)
                    is AssistantMarkdown.Block.Quote -> QuoteBlock(block, onLinkClick)
                    is AssistantMarkdown.Block.Fence -> CodeBlock(block.code)
                    is AssistantMarkdown.Block.Table -> TableBlock(block, onLinkClick)
                    AssistantMarkdown.Block.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Rose.Border))
                }
            }
        }
    }
    if (media.sources.isNotEmpty()) MediaStrip(media.sources, modifier = Modifier.padding(top = if (blocks.isEmpty()) 0.dp else 10.dp))
    pendingLink?.let { (label, url) ->
        val actualHost = AssistantMarkdown.linkHost(url) ?: url
        AlertDialog(
            onDismissRequest = { pendingLink = null },
            title = { Text(stringResource(R.string.assistant_link_mismatch_title), style = RoseType.Body.copy(fontWeight = FontWeight.SemiBold, color = Rose.Strong)) },
            text = { Text(stringResource(R.string.assistant_link_mismatch_body, label, actualHost), style = RoseType.Body) },
            confirmButton = {
                TextButton(onClick = {
                    pendingLink = null
                    openUrl(url)
                }) { Text(stringResource(R.string.assistant_action_open)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingLink = null }) { Text(stringResource(R.string.chat_action_cancel)) }
            },
        )
    }
    linkError?.let { message ->
        AlertDialog(
            onDismissRequest = { linkError = null },
            title = { Text(stringResource(R.string.assistant_link_error_title), style = RoseType.Body.copy(fontWeight = FontWeight.SemiBold, color = Rose.Strong)) },
            text = { Text(message, style = RoseType.Body) },
            confirmButton = {
                TextButton(onClick = { linkError = null }) { Text(stringResource(R.string.assistant_action_confirm)) }
            },
        )
    }
}

@Composable
private fun HeadingBlock(block: AssistantMarkdown.Block.Heading, onLinkClick: (String, String) -> Unit) {
    val size = when (block.level) { 1 -> 21.5.sp; 2 -> 19.sp; else -> 17.sp }
    val styled = remember(block, onLinkClick) { AssistantMarkdown.inlineText(block.text, onLinkClick = onLinkClick) }
    Column(Modifier.padding(top = if (block.level <= 2) 6.dp else 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A petal marks a section; the two top levels also get a rule under them.
            Box(Modifier.size(width = 4.dp, height = if (block.level <= 2) 20.dp else 16.dp).clip(RoundedCornerShape(2.dp)).background(Rose.Rose))
            MarkdownText(styled, style = RoseType.Body.copy(fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight.Bold, color = Rose.Strong), modifier = Modifier.padding(start = 9.dp))
        }
        if (block.level <= 2) Box(Modifier.fillMaxWidth().padding(top = 7.dp).height(1.dp).background(Rose.Border))
    }
}

@Composable
private fun ItemsBlock(block: AssistantMarkdown.Block.Items, tail: Boolean, onLinkClick: (String, String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        block.items.forEachIndexed { index, item ->
            val last = tail && index == block.items.lastIndex
            val styled = remember(item, last, onLinkClick) { AssistantMarkdown.inlineText(item.text, caret = last, onLinkClick = onLinkClick).let { if (last) shimmerTail(it) else it } }
            // The marker sits in its own column, so a wrapped line lines up with the text above it.
            Row(Modifier.padding(start = (item.depth.coerceAtMost(4) * 16).dp)) {
                if (item.marker != null) Text(item.marker, style = RoseType.Body.copy(color = Rose.ChipText, fontWeight = FontWeight.SemiBold), modifier = Modifier.widthIn(min = 24.dp))
                else Box(Modifier.width(18.dp).padding(top = 11.dp)) { Box(Modifier.size(6.dp).clip(CircleShape).background(if (item.depth == 0) Rose.Deep else Rose.Rose)) }
                MarkdownText(styled, style = RoseType.Body, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun QuoteBlock(block: AssistantMarkdown.Block.Quote, onLinkClick: (String, String) -> Unit) {
    val styled = remember(block, onLinkClick) { AssistantMarkdown.inlineText(block.text, onLinkClick = onLinkClick) }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(10.dp)).background(Rose.Soft)) {
        Box(Modifier.fillMaxHeight().width(4.dp).background(Rose.Rose))
        MarkdownText(styled, style = RoseType.Body.copy(fontSize = 15.sp, lineHeight = 24.sp), modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp))
    }
}

/**
 * Answer text whose inline code sits in pink boxes. The boxes are drawn behind the text, so a selection's
 * highlight shows over them; a span background would be painted over the highlight and hide it.
 */
@Composable
private fun MarkdownText(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier) {
    val codes = remember(text) { text.getStringAnnotations(AssistantMarkdown.CODE_TAG, 0, text.length) }
    if (codes.isEmpty()) {
        Text(text, style = style, modifier = modifier)
        return
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text,
        style = style,
        onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
            val result = layout?.takeIf { it.layoutInput.text == text } ?: return@drawBehind
            val corner = CornerRadius(4.dp.toPx())
            val pad = 1.5.dp.toPx()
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
                    drawRoundRect(
                        Rose.Soft,
                        topLeft = Offset(minOf(head.left, tail.left) - pad, head.top),
                        size = Size(maxOf(head.right, tail.right) - minOf(head.left, tail.left) + pad * 2, head.bottom - head.top),
                        cornerRadius = corner,
                    )
                }
            }
        },
    )
}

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
private fun TableBlock(block: AssistantMarkdown.Block.Table, onLinkClick: (String, String) -> Unit) {
    val rowCount = block.rows.size
    val columns = block.rows.maxOfOrNull { it.size } ?: 0
    if (rowCount == 0 || columns == 0) return
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, Rose.Border, RoundedCornerShape(12.dp)).horizontalScroll(rememberScrollState())) {
        androidx.compose.ui.layout.Layout(
            content = {
                for (row in 0 until rowCount) {
                    val cells = block.rows[row]
                    for (column in 0 until columns) {
                        val styled = remember(cells, column, onLinkClick) { AssistantMarkdown.inlineText(cells.getOrElse(column) { "" }, onLinkClick = onLinkClick) }
                        MarkdownText(
                            styled,
                            style = RoseType.Body.copy(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = if (row == 0) FontWeight.Bold else FontWeight.Normal, color = if (row == 0) Rose.Strong else Rose.Text),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                for (row in 0 until rowCount) {
                    Box(Modifier.background(if (row == 0) Rose.Soft else if (row % 2 == 0) Rose.Field else Color.Transparent))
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

/** Code as an editor pane: a title bar with the language and a copy button, line numbers, and tinted tokens. */
@Composable
private fun CodeBlock(code: AssistantMarkdown.Code) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }
    val lines = remember(code.text) { code.text.lines().size }
    val tinted = remember(code.text) {
        AssistantMarkdown.highlight(code.text, comment = SpanStyle(color = Editor.Comment, fontStyle = FontStyle.Italic),
            string = SpanStyle(color = Editor.String), number = SpanStyle(color = Editor.Number), keyword = SpanStyle(color = Editor.Keyword, fontWeight = FontWeight.SemiBold))
    }
    val numbers = remember(lines) { (1..lines).joinToString("\n") }
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, lineHeight = 21.sp)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Editor.Back).border(1.dp, Editor.Edge, RoundedCornerShape(16.dp))) {
        Row(Modifier.fillMaxWidth().background(Editor.Bar).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Editor.Dot1, Editor.Dot2, Editor.Dot3).forEach { Box(Modifier.size(9.dp).clip(CircleShape).background(it)) }
            }
            Text(code.language.ifEmpty { "code" }, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Editor.Dim, maxLines = 1,
                modifier = Modifier.padding(start = 12.dp).weight(1f))
            Row(
                Modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                    clipboard.setText(AnnotatedString(code.text))
                    copied = true
                }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy, null, tint = Editor.Dim, modifier = Modifier.size(14.dp))
                Text(stringResource(if (copied) R.string.assistant_copied else R.string.assistant_copy), fontSize = 12.sp, color = Editor.Dim, modifier = Modifier.padding(start = 5.dp))
            }
        }
        Row(Modifier.padding(vertical = 12.dp)) {
            if (lines > 1) Text(numbers, style = mono.copy(color = Editor.Gutter, textAlign = TextAlign.End), modifier = Modifier.padding(start = 12.dp, end = 10.dp))
            Text(tinted, style = mono.copy(color = Editor.Text), softWrap = false,
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = if (lines > 1) 0.dp else 14.dp, end = 14.dp))
        }
    }
}

/** The code pane's own colours: a deep plum editor that sits in the rose screen. */
private object Editor {
    val Back = Color(0xFF2E1F2A)
    val Bar = Color(0xFF3B2835)
    val Edge = Color(0xFF4A3443)
    val Text = Color(0xFFF6E7EE)
    val Dim = Color(0xFFC9A9BA)
    val Gutter = Color(0xFF7D6071)
    val Comment = Color(0xFF9C8191)
    val String = Color(0xFFF7C59F)
    val Number = Color(0xFFB9E3C6)
    val Keyword = Color(0xFFF59CC4)
    val Dot1 = Color(0xFFF28FAD)
    val Dot2 = Color(0xFFF7D08A)
    val Dot3 = Color(0xFF9FD8B4)
}

@Composable
private fun AnswerActions(answer: String, canReplace: Boolean, actions: AssistantActions) {
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canReplace) PillButton(stringResource(R.string.assistant_replace_action), filled = true) { actions.onReplace(answer) }
        CopyButton(answer)
    }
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
        behindAnother -> strings.get(R.string.assistant_status_queued_behind)
        else -> null
    }
    TurnStatus.UNKNOWN -> strings.get(R.string.assistant_status_unknown)
    TurnStatus.STOPPED -> strings.get(R.string.assistant_status_stopped)
    TurnStatus.FAILED -> turn.error ?: strings.get(R.string.assistant_status_failed_default)
    else -> null
}

@Composable
internal fun RequestCard(request: GatewayEvent.PromptRequest, actions: AssistantActions) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Rose.Field)
            .border(1.dp, Rose.Rose, RoundedCornerShape(24.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (request) {
            is GatewayEvent.ApprovalRequested -> {
                Text(stringResource(R.string.assistant_approval_title), style = RoseType.Body.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp))
                (request.command ?: request.description ?: request.toolName)?.let {
                    Text(it, fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Rose.Text, maxLines = 6, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Rose.Soft).padding(horizontal = 12.dp, vertical = 10.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(stringResource(R.string.assistant_approval_deny), filled = false, modifier = Modifier.weight(1f)) { actions.onApprove(request.rpcId, false) }
                    PillButton(stringResource(R.string.assistant_approval_allow_once), filled = true, modifier = Modifier.weight(1f)) { actions.onApprove(request.rpcId, true) }
                }
            }
            is GatewayEvent.ClarifyRequested -> {
                Text(stringResource(R.string.assistant_clarify_title), style = RoseType.Body.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp))
                val answerable = request.questions.filter { it.qid != null }
                if (answerable.isEmpty()) {
                    request.questions.mapNotNull { it.question }.joinToString("\n").takeIf { it.isNotBlank() }?.let { Text(it, style = RoseType.Body) }
                    PillButton(stringResource(R.string.assistant_clarify_open_app), filled = true, onClick = actions.onOpenApp)
                } else {
                    var answers by remember(request.rpcId) { mutableStateOf<Map<String, String>>(emptyMap()) }
                    var selectedChoices by remember(request.rpcId) { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        answerable.forEach { q ->
                            val qid = q.qid!!
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                q.question?.takeIf { it.isNotBlank() }?.let { Text(it, style = RoseType.Body) }
                                if (q.choices.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        q.choices.forEach { choice ->
                                            val picked = choice in (selectedChoices[qid].orEmpty())
                                            Row(
                                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(if (picked) Rose.Bubble else Rose.Soft)
                                                    .border(1.dp, if (picked) Rose.Rose else Rose.Border, RoundedCornerShape(14.dp))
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
                                                    style = RoseType.Body.copy(
                                                        fontSize = 14.sp,
                                                        fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                                                        color = if (picked) Rose.ChipText else Rose.Text,
                                                    ),
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (picked) Icon(Icons.Rounded.Check, stringResource(R.string.chat_selected), tint = Rose.Deep, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                                val current = answers[qid].orEmpty()
                                Box(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(Rose.Panel)
                                        .border(1.dp, Rose.Border, RoundedCornerShape(14.dp))
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (current.isEmpty()) Text(
                                        stringResource(if (q.choices.isNotEmpty()) R.string.assistant_clarify_custom_optional else R.string.assistant_clarify_input_hint),
                                        style = RoseType.Label.copy(fontSize = 14.sp),
                                    )
                                    BasicTextField(
                                        value = current,
                                        onValueChange = { typed ->
                                            answers = answers + (qid to typed)
                                            if (typed != selectedChoices[qid].orEmpty().joinToString(", ")) {
                                                selectedChoices = selectedChoices - qid
                                            }
                                        },
                                        textStyle = RoseType.Body.copy(fontSize = 14.5.sp),
                                        cursorBrush = SolidColor(Rose.Deep),
                                        modifier = Modifier.fillMaxWidth(),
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
) {
    // The + tray: photo sources, and in a conversation the mode chips that stepped aside for the messages.
    var tray by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp, top = 6.dp)) {
        Banner(state.link, actions)
        if (photos.isNotEmpty() || preparing > 0) Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.Bottom) {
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
                            Modifier.size(28.dp).clip(CircleShape).background(Rose.Field.copy(alpha = 0.92f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Close, null, tint = Rose.Text, modifier = Modifier.size(16.dp)) }
                    }
                }
            }
            val preparingPhotoCd = stringResource(R.string.assistant_photo_preparing_cd)
            repeat(preparing) {
                Box(
                    Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)).background(Rose.Soft)
                        .semantics { contentDescription = preparingPhotoCd },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("READING", style = RoseType.Meta.copy(fontSize = 12.sp), maxLines = 1, softWrap = false)
                }
            }
        }
        if (tray) {
            Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(R.string.assistant_photo_pick), filled = false, icon = Icons.Rounded.Image) { tray = false; actions.onPickPhotos() }
                PillButton(stringResource(R.string.assistant_photo_take), filled = false, icon = Icons.Rounded.PhotoCamera) { tray = false; actions.onTakePhoto() }
            }
            if (conversation) ModeChips(mode, actions.onMode)
        }
        if (!conversation) ModeChips(mode, actions.onMode)
        SlashMenu(draft, state.slash, actions)
        // A queued question has no answer yet either: the same stop must be able to cancel it, or the
        // chats screen has no way out of a question that never reaches the server.
        InputPill(state.busy, draft, mode, photos.isNotEmpty(), onAttach = { tray = !tray }, onSent = { tray = false }, actions)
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
        enter = if (calm) EnterTransition.None else fadeIn(tween(140)) + expandVertically(tween(200, easing = FastOutSlowInEasing), expandFrom = Alignment.Bottom),
        exit = if (calm) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(tween(160), shrinkTowards = Alignment.Bottom),
    ) {
        val shape = RoundedCornerShape(22.dp)
        Column(
            Modifier.padding(bottom = 10.dp).fillMaxWidth()
                .shadow(10.dp, shape, ambientColor = Lilac.copy(alpha = 0.25f), spotColor = Lilac.copy(alpha = 0.25f))
                .clip(shape).background(Rose.Panel).border(1.dp, Rose.Border, shape),
        ) {
            when {
                items == null && slash.failed && !slash.loading -> Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.assistant_slash_load_failed), style = RoseType.Label, modifier = Modifier.weight(1f))
                    PillButton(stringResource(R.string.assistant_action_retry_short), filled = false, onClick = actions.onSlash)
                }
                items == null -> Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ThinkingIndicator()
                    Text(stringResource(R.string.assistant_slash_loading), style = RoseType.Label, modifier = Modifier.padding(start = 10.dp))
                }
                shown.isEmpty() -> Text(stringResource(R.string.assistant_slash_no_match), style = RoseType.Label, modifier = Modifier.padding(16.dp))
                else -> LazyColumn(Modifier.heightIn(max = 264.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    itemsIndexed(shown, key = { _, item -> item.name }) { index, item ->
                        if (index == 0 || shown[index - 1].group != item.group) {
                            Text(item.group, style = RoseType.Meta.copy(color = Rose.ChipText, fontWeight = FontWeight.Bold),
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
            if (at != null) addStyle(SpanStyle(color = Rose.ChipText, fontWeight = FontWeight.Bold), at, at + typed.length)
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onPick).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Rose.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.description.isNotBlank()) Text(item.description, style = RoseType.Label.copy(fontSize = 12.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The model and reasoning new chats run with: the models starred in Hermes first, every model a tap away. */
@Composable
internal fun ModelChip(models: ModelChoice, actions: AssistantActions) {
    var open by remember { mutableStateOf(false) }
    var browsing by remember { mutableStateOf(false) }
    val setup = models.setup
    val custom = setup.model != null || setup.effort != null
    val sheen = flowing(4_200, "model", running = custom)
    val modelChipCd = stringResource(R.string.assistant_model_chip_cd)
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(16.dp))
                .background(Rose.Field)
                .then(if (custom) Modifier.pearlSheen { sheen.value } else Modifier)
                .border(1.dp, if (open || custom) Rose.Rose else Rose.Border, RoundedCornerShape(16.dp))
                .clickable(role = Role.Button) { browsing = false; open = true }
                .semantics { contentDescription = modelChipCd }
                .heightIn(min = 32.dp)
                .padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("◆", fontSize = 9.sp, color = if (custom) Rose.Deep else Rose.Petal)
            val effort = EFFORTS.firstOrNull { it.first == setup.effort && it.first != null }?.second?.let { stringResource(it) }
            Text(
                listOfNotNull(setup.model?.let { modelName(it.model) } ?: stringResource(R.string.assistant_model_default), effort).joinToString(" · "),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = Rose.ChipText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 6.dp).widthIn(max = 150.dp),
            )
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Rose.Muted, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = Rose.Panel,
            border = BorderStroke(1.dp, Rose.Border),
            shadowElevation = 6.dp,
            modifier = Modifier.heightIn(max = 420.dp).width(272.dp),
        ) {
            val pick: (AssistantModel?) -> Unit = { open = false; actions.onModel(it) }
            if (browsing) AllModels(models, onBack = { browsing = false }, onRetry = actions.onBrowseModels, onPick = pick)
            else {
                MenuLabel("THINKING")
                EffortChips(setup.effort, actions.onEffort)
                MenuLabel("MODEL")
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
                    Text(stringResource(R.string.assistant_model_all), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Rose.ChipText, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Rose.ChipText, modifier = Modifier.size(18.dp))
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
private fun EffortChips(effort: String?, onEffort: (String?) -> Unit) {
    Row(
        Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        EFFORTS.forEach { (value, labelRes) ->
            val selected = value == effort
            Text(
                stringResource(labelRes),
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) Rose.ChipText else Rose.Muted,
                maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(14.dp))
                    .background(if (selected) Rose.Bubble else Rose.Field)
                    .border(1.dp, if (selected) Rose.Rose else Rose.Border, RoundedCornerShape(14.dp))
                    .selectable(selected = selected, role = Role.RadioButton) { onEffort(value) }
                    .heightIn(min = 32.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun MenuLabel(text: String) {
    Text(text, style = RoseType.Meta, modifier = Modifier.padding(start = 18.dp, top = 8.dp, bottom = 6.dp))
}

/** Every signed-in provider's models, searchable. */
@Composable
private fun AllModels(models: ModelChoice, onBack: () -> Unit, onRetry: () -> Unit, onPick: (AssistantModel) -> Unit) {
    var query by remember { mutableStateOf("") }
    val catalog = models.catalog
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onBack).heightIn(min = 40.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.menu_back_cd), tint = Rose.Muted, modifier = Modifier.size(20.dp))
        Text(stringResource(R.string.assistant_model_all), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Rose.Text, modifier = Modifier.weight(1f).padding(start = 4.dp))
        if (catalog.loading) Text("LOADING", style = RoseType.Meta.copy(color = Rose.Rose))
    }
    BasicTextField(
        value = query,
        onValueChange = { query = it },
        singleLine = true,
        textStyle = RoseType.Body.copy(fontSize = 14.sp),
        cursorBrush = SolidColor(Rose.Deep),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp)).background(Rose.Field).border(1.dp, Rose.Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        decorationBox = { field ->
            Box {
                if (query.isEmpty()) Text(stringResource(R.string.assistant_model_search_hint), fontSize = 14.sp, color = Rose.Muted)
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
            Text(stringResource(R.string.assistant_model_load_failed), fontSize = 13.sp, color = Rose.Muted, modifier = Modifier.weight(1f))
            PillButton(stringResource(R.string.assistant_action_retry_short), filled = false, onClick = onRetry)
        }
        shown.isEmpty() && !catalog.loading -> Text(
            stringResource(if (needle.isEmpty()) R.string.assistant_model_no_providers else R.string.assistant_model_no_match),
            fontSize = 13.sp, color = Rose.Muted, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
    shown.forEach { (provider, hits) ->
        MenuLabel(provider.name.uppercase())
        hits.forEach { (entry, label) ->
            ModelRow(label, entry.model, entry == models.setup.model) { onPick(entry) }
        }
    }
}

@Composable
private fun ModelRow(name: String, provider: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Rose.Bubble else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(name, fontSize = 14.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = Rose.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(provider, style = RoseType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Rounded.Check, null, tint = Rose.Deep, modifier = Modifier.padding(start = 8.dp).size(18.dp))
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
    val sheen = flowing(3_600, "chip")
    Row(Modifier.padding(bottom = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistantMode.entries.forEach { entry ->
            val selected = entry == mode
            Box(
                modifier = Modifier.clip(RoundedCornerShape(24.dp))
                    .background(if (selected) Rose.Bubble else Rose.Panel)
                    .then(if (selected) Modifier.pearlSheen { sheen.value } else Modifier)
                    .border(1.dp, if (selected) Rose.Rose else Rose.Border, RoundedCornerShape(24.dp))
                    .selectable(selected = selected, role = Role.RadioButton) { onMode(entry) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 15.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(modeLabelRes(entry)),
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) Rose.ChipText else Rose.Muted,
                    maxLines = 1,
                )
            }
        }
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
internal fun Banner(link: AssistantLink, actions: AssistantActions, modifier: Modifier = Modifier) {
    Banner(link = link, onOpenApp = actions.onOpenApp, onRetry = actions.onRetry, modifier = modifier)
}

@Composable
internal fun Banner(link: AssistantLink, onOpenApp: () -> Unit, onRetry: () -> Unit, modifier: Modifier = Modifier) {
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
    val borderColor = if (Rose.dark) Rose.Rose else Rose.Border
    Column(
        modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(20.dp)).background(Rose.Soft)
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(spec.message, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Rose.Text)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            spec.steps.forEach { step ->
                Text(step, style = RoseType.Label.copy(fontSize = 12.5.sp))
            }
        }
        Row(
            Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillButton(spec.button, filled = spec.filled, borderColor = borderColor, onClick = action)
            PillButton(
                label = stringResource(if (copied) R.string.assistant_copied else R.string.assistant_banner_copy_diagnostics),
                filled = false,
                icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                borderColor = borderColor,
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
    onAttach: () -> Unit,
    onSent: () -> Unit,
    actions: AssistantActions,
) {
    var focused by remember { mutableStateOf(false) }
    // The field keeps its own cursor; a draft set from outside (a picked command) puts it at the end.
    var field by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
    LaunchedEffect(draft) {
        if (field.text != draft) {
            field = TextFieldValue(draft, TextRange(draft.length))
        }
    }
    val enabled = draft.isNotBlank() || hasPhotos
    // The light only runs where it is drawn: the field's edge while typing, the send button when it can send.
    val flow = flowing(5_000, "field", running = focused)
    val sheen = flowing(3_600, "send", running = enabled)
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val view = LocalView.current
    val shape = RoundedCornerShape(28.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (focused) Modifier.shadow(12.dp, shape, ambientColor = Lilac.copy(alpha = 0.3f), spotColor = Lilac.copy(alpha = 0.3f)) else Modifier)
            .clip(shape).background(Rose.Field)
            .border(1.dp, Rose.Border, shape)
            .then(if (focused) Modifier.pearlBorder(1.5.dp, 28.dp) { flow.value } else Modifier)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val attachCd = stringResource(R.string.assistant_input_attach_cd)
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(Rose.Soft).clickable(role = Role.Button, onClick = onAttach)
                .semantics { contentDescription = attachCd },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Add, null, tint = Rose.Deep, modifier = Modifier.size(20.dp)) }
        val inputFieldCd = stringResource(R.string.assistant_input_field_cd)
        BasicTextField(
            value = field,
            onValueChange = {
                field = it
                if (it.text != draft) actions.onDraft(it.text)
            },
            textStyle = RoseType.Body,
            cursorBrush = SolidColor(Rose.Deep),
            maxLines = 5,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.weight(1f).padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = inputFieldCd },
            decorationBox = { field ->
                Box {
                    if (draft.isEmpty()) Text(stringResource(placeholderRes(mode)), style = RoseType.Body.copy(color = Rose.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            },
        )
        if (answering && draft.isBlank() && !hasPhotos) {
            val stopCd = stringResource(R.string.assistant_input_stop_cd)
            Box(
                Modifier.size(48.dp).clip(CircleShape).border(BorderStroke(2.dp, Rose.Deep), CircleShape)
                    .clickable(role = Role.Button, onClick = actions.onStop).semantics { contentDescription = stopCd },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(13.dp).clip(RoundedCornerShape(3.dp)).background(Rose.Deep)) }
        } else if (!enabled && actions.onVoice != null) {
            // An empty field offers the call instead of an empty send: the plan's waveform button.
            val onVoice = actions.onVoice!!
            val press = remember { MutableInteractionSource() }
            val pressed by press.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(140), label = "voice")
            val voiceCd = stringResource(R.string.chat_action_voice_start)
            Box(
                Modifier.size(48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
                    .background(Rose.Soft)
                    .clickable(interactionSource = press, indication = null, role = Role.Button) {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        keyboard?.hide()
                        focus.clearFocus()
                        onVoice()
                    }
                    .semantics { contentDescription = voiceCd },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Mic, null, tint = Rose.Deep, modifier = Modifier.size(22.dp))
            }
        } else {
            val press = remember { MutableInteractionSource() }
            val pressed by press.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(140), label = "send")
            val sendCd = stringResource(R.string.room_send_cd)
            Box(
                Modifier.size(48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
                    .background(if (enabled) Rose.Deep else Rose.Disabled)
                    .then(if (enabled) Modifier.pearlSheen { sheen.value } else Modifier)
                    .clickable(interactionSource = press, indication = null, enabled = enabled, role = Role.Button) {
                        // Sending is the end of typing: the keyboard goes away and the answer gets the room.
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        keyboard?.hide()
                        focus.clearFocus()
                        onSent()
                        actions.onSend()
                    }
                    .semantics { contentDescription = sendCd },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.ArrowUpward, null, tint = if (enabled) Color.White else Rose.Deep, modifier = Modifier.size(20.dp))
            }
        }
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
    Box(Modifier.size(size).clip(RoundedCornerShape(18.dp)).background(Rose.Soft).border(1.dp, Rose.Border, RoundedCornerShape(18.dp))) {
        if (image != null) Image(image, contentDescription = stringResource(R.string.assistant_photo_attached_cd), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** A round icon button. [filled] gives it a soft ground; [primary] makes it the screen's main action. */
@Composable
internal fun RoundIcon(icon: ImageVector, label: String, filled: Boolean = false, primary: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(if (primary) Rose.Deep else if (filled) Rose.Soft else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (primary) Color.White else Rose.Muted, modifier = Modifier.size(if (primary) 22.dp else 20.dp)) }
    }
}

@Composable
internal fun PillButton(label: String, filled: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, borderColor: Color = Rose.Border, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (filled) Rose.Deep else Rose.Field)
            .then(if (filled) Modifier else Modifier.border(1.dp, borderColor, RoundedCornerShape(24.dp)))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (filled) Color.White else Rose.Text, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontSize = 14.5.sp, fontWeight = if (filled) FontWeight.Bold else FontWeight.Normal,
            color = if (filled) Color.White else Rose.Text, maxLines = 1)
    }
}

/** The newest characters of a streaming answer fade from the text colour into faint lilac, so each word arrives softly. */
private fun shimmerTail(text: AnnotatedString, length: Int = 10): AnnotatedString {
    // The last two characters are the caret.
    val end = (text.length - 2).coerceAtLeast(0)
    val start = (end - length).coerceAtLeast(0)
    if (end <= start) return text
    return buildAnnotatedString {
        append(text)
        addStyle(
            SpanStyle(brush = Brush.horizontalGradient(listOf(Rose.Text, Color(0xFFC27BA4), Lilac.copy(alpha = 0.55f), Lilac.copy(alpha = 0.2f)))),
            start, end,
        )
    }
}
