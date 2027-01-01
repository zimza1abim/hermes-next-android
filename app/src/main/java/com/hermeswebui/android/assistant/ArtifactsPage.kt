package com.hermeswebui.android.assistant

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermeswebui.android.R
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

internal class ArtifactActions(
    val onRefresh: () -> Unit = {},
    /** The page went off screen: nothing more is read for it. */
    val onStop: () -> Unit = {},
    /** Loads a picture, small for the page or whole for the viewer; returns what gives it up. */
    val picture: (Artifact, whole: Boolean, (ImageBitmap?) -> Unit) -> (() -> Unit) = { _, _, done -> done(null); {} },
    val onSave: (Artifact, (Boolean) -> Unit) -> Unit = { _, done -> done(false) },
    val onDownload: (Artifact) -> Unit = {},
    val onOpenLink: (String) -> Unit = {},
    val onCopy: (String) -> Unit = {},
    val onOpenChat: (Artifact) -> Unit = {},
    val onNoticeShown: () -> Unit = {},
)

/** What the bots made: pictures side by side, files and addresses as rows, the newest first. [only] is the bot whose things are shown. */
@Composable
internal fun ColumnScope.ArtifactsPage(view: ArtifactsView, only: String?, onBack: () -> Unit, actions: ArtifactActions) {
    var kind by rememberSaveable { mutableStateOf<ArtifactKind?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var acting by remember { mutableStateOf<Artifact?>(null) }
    var viewing by remember { mutableStateOf<Pair<Artifact, ImageBitmap>?>(null) }
    DisposableEffect(Unit) { onDispose(actions.onStop) }
    PaneHeader(stringResource(R.string.artifacts_title), onBack = onBack) { RoundIcon(Icons.Rounded.Refresh, stringResource(R.string.menu_refresh_cd), onClick = actions.onRefresh) }
    Notice(view.notice, actions.onNoticeShown)
    val mine = remember(view.rows, only) { if (only == null) view.rows else view.rows.filter { it.profile == only } }
    val needle = query.trim()
    val shown = remember(mine, kind, needle) {
        mine.filter { (kind == null || it.kind == kind) && (needle.isEmpty() || it.name.contains(needle, true) || it.value.contains(needle, true) || it.chatTitle.orEmpty().contains(needle, true)) }
    }
    val (images, rest) = remember(shown) { shown.partition { it.kind == ArtifactKind.IMAGE } }
    if (mine.size > SEARCH_FROM) SearchField(query, { query = it }, stringResource(R.string.artifacts_search_hint), Modifier.padding(horizontal = 16.dp).padding(top = 10.dp))
    if (mine.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Choice(stringResource(R.string.artifacts_all), kind == null) { kind = null }
        listOf(ArtifactKind.IMAGE to R.string.artifacts_images, ArtifactKind.FILE to R.string.artifacts_files, ArtifactKind.LINK to R.string.artifacts_links).forEach { (value, label) ->
            Choice(stringResource(label) + "  ${mine.count { it.kind == value }}", kind == value) { kind = value }
        }
    }
    if (view.loading && view.total > 0) Text(stringResource(R.string.artifacts_reading, view.seen, view.total), style = InkType.Meta, modifier = Modifier.padding(horizontal = 22.dp, vertical = 2.dp))
    when {
        mine.isEmpty() && view.loading -> Loading()
        mine.isEmpty() -> EmptyState(stringResource(if (view.failed) R.string.menu_load_failed else R.string.artifacts_empty), if (view.failed) null else stringResource(R.string.artifacts_empty_detail), stringResource(R.string.assistant_action_retry_short).takeIf { view.failed }, actions.onRefresh)
        shown.isEmpty() -> Text(stringResource(R.string.menu_search_no_match), style = InkType.Label, modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
        else -> LazyVerticalGrid(
            GridCells.Adaptive(104.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize(),
        ) {
            items(images, key = { "${it.profile}/${it.value}" }, contentType = { "image" }) { item -> PictureTile(item, actions, onLong = { acting = item }) { viewing = item to it } }
            items(rest, key = { "${it.profile}/${it.value}" }, span = { GridItemSpan(maxLineSpan) }, contentType = { "row" }) { item ->
                ArtifactRow(item, onLong = { acting = item }) { if (item.kind == ArtifactKind.LINK) actions.onOpenLink(item.value) else acting = item }
            }
            item(key = "note", span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.artifacts_note), style = InkType.Label, modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp)) }
        }
    }
    acting?.let { item -> ArtifactSheet(item, actions) { acting = null } }
    viewing?.let { (item, small) ->
        // The small one shows at once, and the whole one in its place when it is there.
        val whole by produceState(small, item) { load(actions, item, whole = true)?.let { value = it } }
        // The same function while more is being found behind it: a new one would draw the whole viewer again.
        val latest by rememberUpdatedState(actions)
        val saver: ImageSaver = remember(item) { { _, done -> latest.onSave(item, done) } }
        CompositionLocalProvider(LocalImageSaver provides saver) { MediaViewer(item.value, whole) { viewing = null } }
    }
}

private suspend fun load(actions: ArtifactActions, item: Artifact, whole: Boolean): ImageBitmap? = suspendCancellableCoroutine { next ->
    val cancel = actions.picture(item, whole) { if (next.isActive) next.resume(it) }
    next.invokeOnCancellation { cancel() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PictureTile(item: Artifact, actions: ArtifactActions, onLong: () -> Unit, onOpen: (ImageBitmap) -> Unit) {
    val picture by produceState<Result<ImageBitmap>?>(null, item) { value = load(actions, item, whole = false)?.let { Result.success(it) } ?: Result.failure(IllegalStateException()) }
    val image = picture?.getOrNull()
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(Ink.Fill)
            .combinedClickable(role = Role.Image, onLongClick = onLong) { if (image != null) onOpen(image) else onLong() }.semantics { contentDescription = item.name },
        contentAlignment = Alignment.Center,
    ) {
        when {
            image != null -> Image(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            // Gone from the server, or a kind of picture the phone cannot draw: its name still says what it was.
            picture != null -> Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.BrokenImage, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
                Text(item.name, style = InkType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtifactRow(item: Artifact, onLong: () -> Unit, onClick: () -> Unit) {
    val strings = rememberStringResolver()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).combinedClickable(role = Role.Button, onLongClick = onLong, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(Ink.Fill), contentAlignment = Alignment.Center) {
            Icon(if (item.kind == ArtifactKind.LINK) Icons.Rounded.Link else Icons.AutoMirrored.Rounded.InsertDriveFile, null, tint = Ink.Text, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(item.name, style = InkType.Row, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(item.value.takeIf { item.kind == ArtifactKind.LINK }?.let { AssistantMarkdown.linkHost(it) }, item.chatTitle, ago(item.at / 1000.0, strings).takeIf { item.at > 0 }).joinToString(" · "),
                style = InkType.Label.copy(fontSize = InkType.Meta.fontSize), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ArtifactSheet(item: Artifact, actions: ArtifactActions, onDismiss: () -> Unit) {
    val web = ArtifactFinder.isWeb(item.value)
    InkSheet(onDismiss) {
        Text(item.name, style = InkType.Title, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
        Text(item.value, style = InkType.Label, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, top = 2.dp, bottom = 12.dp))
        InkGroup {
            if (web) InkRow(Icons.Rounded.Language, stringResource(R.string.artifacts_open_link), onClick = { onDismiss(); actions.onOpenLink(item.value) })
            else InkRow(Icons.Rounded.Download, stringResource(R.string.artifacts_download), stringResource(R.string.artifacts_download_detail), onClick = { onDismiss(); actions.onDownload(item) })
            InkRow(Icons.AutoMirrored.Rounded.Chat, stringResource(R.string.artifacts_open_chat), item.chatTitle, onClick = { onDismiss(); actions.onOpenChat(item) })
            InkRow(Icons.Rounded.ContentCopy, stringResource(if (web) R.string.artifacts_copy_link else R.string.artifacts_copy_path), onClick = { onDismiss(); actions.onCopy(item.value) })
        }
    }
}

private const val SEARCH_FROM = 12
