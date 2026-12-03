package com.hermeswebui.android.assistant

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import com.hermeswebui.android.R
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** Loads one image a message names and hands it back on the main thread; returns a cancel function. */
internal typealias ImageLoader = (source: String, done: (ImageBitmap?) -> Unit) -> (() -> Unit)

/** The screen's image loader; null where nothing can load images (previews). */
internal val LocalImageLoader = staticCompositionLocalOf<ImageLoader?> { null }

/** Saves one image to the gallery and tells whether it worked; null where saving is not offered. */
internal typealias ImageSaver = (source: String, done: (Boolean) -> Unit) -> Unit

internal val LocalImageSaver = staticCompositionLocalOf<ImageSaver?> { null }

/**
 * Images inside a message's text, in the four forms the server and the bot write them: `@image:<path>`
 * lines (photos the user sent), `MEDIA:<path>` tokens (files the bot delivers), Markdown `![alt](src)`,
 * and inline `data:image/...;base64,...` text. Pure; no Android.
 */
internal object AssistantMedia {
    data class Extraction(val text: String, val sources: List<String>)

    private val IMAGE_LINE = Regex("^[ \\t]*@image:[ \\t]*(.+?)[ \\t]*$", RegexOption.MULTILINE)
    private val MARKDOWN_IMAGE = Regex("!\\[[^\\]\\n]*]\\(\\s*<?([^)\\s>]+)>?(?:\\s+\"[^\"]*\")?\\s*\\)")
    private val MEDIA_TOKEN = Regex("MEDIA:(\\S+?)(?=[.,;:!?)\\]]*(?:\\s|$))")
    private val DATA_URL = Regex("data:image/[\\w.+-]+;base64,[A-Za-z0-9+/=]{64,}")
    private val PLACEHOLDER = Regex("^[ \\t]*\\[(?:image|screenshot)][ \\t]*$\\n?", RegexOption.MULTILINE)
    private val BLANK_RUN = Regex("\\n{3,}")
    private val IMAGE_SUFFIXES = setOf("png", "jpg", "jpeg", "gif", "webp", "heic", "heif", "bmp")

    /** The text with its images taken out, and the images in the order they appeared. */
    fun extract(text: String): Extraction {
        if ("@image:" !in text && "![" !in text && "MEDIA:" !in text && "data:image/" !in text) return Extraction(text, emptyList())
        val found = mutableListOf<Pair<IntRange, String>>()
        fun collect(regex: Regex, group: Int, keep: (String) -> Boolean = { true }) {
            regex.findAll(text).forEach { match ->
                // An image inside one already taken (a data URL inside a Markdown image) is not taken twice.
                if (found.any { (range, _) -> range.first <= match.range.last && match.range.first <= range.last }) return@forEach
                val source = clean(match.groups[group]?.value ?: return@forEach)
                if (source.isNotEmpty() && keep(source)) found += match.range to source
            }
        }
        collect(MARKDOWN_IMAGE, 1)
        collect(IMAGE_LINE, 1)
        collect(MEDIA_TOKEN, 1, ::isImagePath)
        collect(DATA_URL, 0)
        if (found.isEmpty()) return Extraction(text, emptyList())
        found.sortBy { it.first.first }
        val rest = StringBuilder(text)
        found.asReversed().forEach { (range, _) -> rest.delete(range.first, range.last + 1) }
        val cleaned = BLANK_RUN.replace(PLACEHOLDER.replace(rest, ""), "\n\n").trim()
        return Extraction(cleaned, found.map { it.second }.distinct())
    }

    private fun cleanText(text: CharSequence): String = BLANK_RUN.replace(PLACEHOLDER.replace(text, ""), "\n\n").trim()

    /**
     * Streaming-friendly incremental extractor (D1 follow-up): caches settled prefix chunks before the
     * last blank-line boundary (`\n\n`) and only re-runs regex extraction on the unfinished tail.
     * Produces output identical to [extract] on the full text.
     */
    class IncrementalExtractor {
        private var cachedPrefix = ""
        private var cachedCleaned = ""
        private var cachedSources: List<String> = emptyList()
        private var lastInput = ""
        private var lastResult = Extraction("", emptyList())

        fun extract(text: String): Extraction {
            if (text == lastInput) return lastResult
            if (!text.startsWith(cachedPrefix)) {
                cachedPrefix = ""
                cachedCleaned = ""
                cachedSources = emptyList()
            }
            val split = findSafeBoundary(text, cachedPrefix.length)
            if (split > cachedPrefix.length) {
                val newlySettled = text.substring(cachedPrefix.length, split)
                val settled = AssistantMedia.extract(newlySettled)
                val settledClean = if (settled.sources.isNotEmpty()) settled.text else cleanText(newlySettled)
                cachedCleaned = joinCleaned(cachedCleaned, settledClean)
                if (settled.sources.isNotEmpty()) {
                    cachedSources = (cachedSources + settled.sources).distinct()
                }
                cachedPrefix = text.substring(0, split)
            }
            val tail = text.substring(cachedPrefix.length)
            val tailResult = if (tail.isEmpty()) Extraction("", emptyList()) else AssistantMedia.extract(tail)
            val result = if (cachedSources.isEmpty() && tailResult.sources.isEmpty()) {
                Extraction(text, emptyList())
            } else {
                val tailClean = when {
                    tail.isEmpty() -> ""
                    tailResult.sources.isNotEmpty() -> tailResult.text
                    else -> cleanText(tail)
                }
                val mergedText = joinCleaned(cachedCleaned, tailClean)
                val mergedSources = if (tailResult.sources.isEmpty()) cachedSources
                else (cachedSources + tailResult.sources).distinct()
                Extraction(mergedText, mergedSources)
            }
            lastInput = text
            lastResult = result
            return result
        }

        private fun findSafeBoundary(text: String, from: Int): Int {
            val searchFrom = (from - 1).coerceAtLeast(0)
            val idx = text.lastIndexOf("\n\n")
            if (idx < searchFrom) return from
            var end = idx + 2
            while (end < text.length && text[end] == '\n') end++
            return if (end > from) end else from
        }

        private fun joinCleaned(a: String, b: String): String = when {
            a.isEmpty() -> b
            b.isEmpty() -> a
            else -> "$a\n\n$b"
        }
    }

    private fun clean(value: String) = value.trim(' ', '\t', '"', '\'', '`', '<', '>')

    fun isImagePath(path: String): Boolean = path.substringBefore('?').substringAfterLast('.', "").lowercase() in IMAGE_SUFFIXES

    /** The bytes of a `data:` URL. */
    fun decodeDataUrl(url: String): ByteArray? {
        if (!url.startsWith("data:")) return null
        val comma = url.indexOf(',').takeIf { it > 0 } ?: return null
        return runCatching { Base64.decode(url.substring(comma + 1), Base64.DEFAULT) }.getOrNull()
    }

    /** A bitmap at most [side] pixels on its longer side, so a large photo does not hold its full size in memory. */
    fun picture(bytes: ByteArray, side: Int = 1600): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return@runCatching null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > side) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull()
}

/** The images of one message, as thumbnails; a tap opens one over the whole screen. */
@Composable
internal fun MediaStrip(sources: List<String>, end: Boolean = false, modifier: Modifier = Modifier) {
    var viewing by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }
    val single = sources.size == 1
    Column(modifier.widthIn(max = if (single) 300.dp else 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
        sources.chunked(if (single) 1 else 2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { source -> MediaThumb(source, single, Modifier) { viewing = source to it } }
            }
        }
    }
    viewing?.let { (source, image) -> MediaViewer(source, image) { viewing = null } }
}

@Composable
private fun MediaThumb(source: String, single: Boolean, modifier: Modifier, onOpen: (ImageBitmap) -> Unit) {
    val loader = LocalImageLoader.current
    var attempt by remember(source) { mutableIntStateOf(0) }
    // Null while loading; a loaded image or a failure after that.
    val state by produceState<Result<ImageBitmap>?>(null, source, attempt) {
        value = null
        if (loader == null) { value = Result.failure(IllegalStateException()); return@produceState }
        val image = suspendCancellableCoroutine { next ->
            val cancel = loader(source) { if (next.isActive) next.resume(it) }
            next.invokeOnCancellation { cancel() }
        }
        value = image?.let { Result.success(it) } ?: Result.failure(IllegalStateException())
    }
    val shape = RoundedCornerShape(16.dp)
    val image = state?.getOrNull()
    val imageCd = stringResource(R.string.media_image_cd)
    Box(
        modifier
            .then(if (single && image != null) Modifier.widthIn(max = 300.dp).heightIn(max = 360.dp) else Modifier.size(if (single) 220.dp else 150.dp, 140.dp))
            .clip(shape).background(Rose.Soft).border(1.dp, Rose.Border, shape)
            .clickable(role = Role.Image) { if (image != null) onOpen(image) else if (state?.isFailure == true) attempt++ }
            .semantics { contentDescription = imageCd },
        contentAlignment = Alignment.Center,
    ) {
        when {
            image != null -> Image(image, null, contentScale = if (single) ContentScale.Fit else ContentScale.Crop,
                modifier = if (single) Modifier.widthIn(max = 300.dp).heightIn(max = 360.dp) else Modifier.fillMaxSize())
            state?.isFailure == true -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(8.dp)) {
                Icon(Icons.Rounded.BrokenImage, null, tint = Rose.Muted, modifier = Modifier.size(22.dp))
                Text(stringResource(R.string.media_load_failed), fontSize = 12.sp, color = Rose.Muted, modifier = Modifier.padding(top = 4.dp))
            }
            else -> ThinkingIndicator()
        }
    }
}

/** Clamps pan [offset] so a zoomed image cannot be dragged completely off-screen (F6). */
internal fun clampPanOffset(offset: Offset, scale: Float, viewportWidth: Float, viewportHeight: Float): Offset {
    if (scale <= 1f || viewportWidth <= 0f || viewportHeight <= 0f) return Offset.Zero
    val maxX = (viewportWidth * (scale - 1f)) / 2f
    val maxY = (viewportHeight * (scale - 1f)) / 2f
    return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
}

/** One image over the whole screen: pinch to zoom, double-tap to zoom in or back, the button or Back closes it. */
@Composable
private fun MediaViewer(source: String, image: ImageBitmap, onClose: () -> Unit) {
    val context = LocalContext.current
    val saver = LocalImageSaver.current
    var saving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(note) {
        if (note != null) {
            kotlinx.coroutines.delay(2_000)
            note = null
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        var viewport by remember { mutableStateOf(IntSize.Zero) }
        val zoom = rememberTransformableState { change, pan, _ ->
            val nextScale = (scale * change).coerceIn(1f, 6f)
            scale = nextScale
            offset = if (nextScale <= 1f) Offset.Zero
            else clampPanOffset(offset + pan, nextScale, viewport.width.toFloat(), viewport.height.toFloat())
        }
        Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { viewport = it }) {
            Image(
                image, stringResource(R.string.media_image_cd), contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = {
                            scale = if (scale > 1f) 1f else 2.5f
                            offset = Offset.Zero
                        })
                    }
                    .transformable(zoom)
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
            )
            Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (saver != null) ViewerButton(if (saved) Icons.Rounded.Check else Icons.Rounded.Download, stringResource(R.string.media_save_gallery_cd)) {
                    if (saving || saved) return@ViewerButton
                    saving = true
                    saver(source) { ok ->
                        saving = false
                        saved = ok
                        note = when {
                            ok -> context.getString(R.string.media_saved_gallery)
                            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q -> context.getString(R.string.media_save_requires_android_10)
                            else -> context.getString(R.string.media_save_failed)
                        }
                    }
                }
                ViewerButton(Icons.Rounded.Close, stringResource(R.string.media_close_cd), onClose)
            }
            note?.let {
                Text(it, fontSize = 14.sp, color = Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)
                    .clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
    }
}

@Composable
private fun ViewerButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f)).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
}
