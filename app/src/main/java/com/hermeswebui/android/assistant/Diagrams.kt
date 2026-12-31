package com.hermeswebui.android.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * Draws the diagrams bots write as text (Mermaid) with the program the official app uses, Pele, which is part of this
 * app. It runs in one web view that is never on a screen and reaches no network: the text goes in, a picture comes out.
 * Main thread only.
 */
internal object Diagrams {
    /** A drawn diagram, [width] by [height] dp large, and the same as a `data:` URL, to be saved. */
    class Drawing(val image: ImageBitmap, val source: String, val width: Float, val height: Float)

    /** How a diagram looks: the colours by their names in Pele, the room there is in dp, and pixels per dp. */
    data class Look(val colors: Map<String, String>, val room: Int, val density: Float)

    private data class Key(val kind: String, val text: String, val look: Look)

    /** The colours of the app as it is now. [ground] is what the diagram lies on. */
    fun colors(ground: Color): Map<String, String> {
        fun css(color: Color) = "#%06x".format(color.compositeOver(ground).toArgb() and 0xFFFFFF)
        return mapOf(
            "--pele-bg" to css(ground), "--pele-fg" to css(Ink.Text), "--pele-muted" to css(Ink.Muted), "--pele-line" to css(Ink.Muted), "--pele-surface" to css(Ink.Canvas),
            "--pele-surface-alt" to css(Ink.FillStrong), "--pele-border" to css(Ink.Faint), "--pele-accent" to css(Ink.Accent), "--pele-critical" to css(Ink.Red),
        )
    }

    private const val ORIGIN = "https://diagrams.invalid"
    private const val HOST = "$ORIGIN/"
    private const val PAGE = "<!DOCTYPE html><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src $ORIGIN; img-src data:\"><script src=\"pele.js\"></script><script src=\"draw.js\"></script>"
    private const val MARGIN = 14
    /** No picture is longer or larger than a phone can hold and draw. */
    private const val MAX_SIDE = 4_096
    private const val MAX_AREA = 6_000_000
    private const val MAX_TEXT = 60_000
    private const val PATIENCE_MS = 12_000L
    private const val IDLE_MS = 60_000L

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val kept = object : android.util.LruCache<Key, Drawing>(24 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Drawing) = value.image.width * value.image.height * 4 + value.source.length
    }
    private val waiting = linkedMapOf<Int, Pair<Key, (Drawing?) -> Unit>>()
    private var nextId = 1
    private var page: WebView? = null
    private var ready = false
    private val rest = Runnable { if (waiting.isEmpty()) close() }

    /** Out of sight, at most [bytes] of what was drawn are kept, and the page goes. */
    fun shed(bytes: Int) {
        kept.trimToSize(bytes)
        if (waiting.isEmpty()) close()
    }

    fun drawn(kind: String, text: String, look: Look): Drawing? = kept.get(Key(kind, text, look))

    /** Draws [text]; [done] gets the picture, or null when it is no diagram that can be drawn. Returns a way to call it off. */
    fun draw(context: Context, kind: String, text: String, look: Look, done: (Drawing?) -> Unit): () -> Unit {
        val key = Key(kind, text, look)
        kept.get(key)?.let { done(it); return {} }
        if (text.length > MAX_TEXT) { done(null); return {} }
        val id = nextId++
        waiting[id] = key to done
        main.removeCallbacks(rest)
        main.postDelayed({ if (id in waiting) giveUp() }, PATIENCE_MS)
        if (page == null) open(context.applicationContext) else if (ready) send(id)
        return { waiting.remove(id); restSoon() }
    }

    private fun send(id: Int) {
        val (key, _) = waiting[id] ?: return
        val look = JSONObject().put("colors", JSONObject(key.look.colors as Map<*, *>)).put("room", key.look.room).put("scale", key.look.density.toDouble())
            .put("margin", MARGIN).put("side", MAX_SIDE).put("area", MAX_AREA)
        // Quoted, the text is only ever a value to the page.
        page?.evaluateJavascript("draw($id,${JSONObject.quote(key.kind)},${JSONObject.quote(key.text)},$look)", null)
    }

    private fun finish(id: Int, drawing: Drawing?) {
        val (key, done) = waiting.remove(id) ?: return restSoon()
        if (drawing != null) kept.put(key, drawing)
        restSoon()
        done(drawing)
    }

    /** The page does not answer: whoever waits gets nothing, and the next one a new page. */
    private fun giveUp() {
        close()
        val left = waiting.values.toList()
        waiting.clear()
        left.forEach { (_, done) -> done(null) }
    }

    private fun restSoon() {
        main.removeCallbacks(rest)
        if (waiting.isEmpty()) main.postDelayed(rest, IDLE_MS)
    }

    private fun close() {
        page?.destroy()
        page = null
        ready = false
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun open(context: Context) {
        // A phone can be without a web view, or be renewing it.
        page = runCatching {
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.blockNetworkLoads = true
                webViewClient = Shelf(context)
                // Only words from this page's own address are heard; a web view that cannot tell them apart draws nothing.
                check(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
                WebViewCompat.addWebMessageListener(this, "app", setOf(ORIGIN)) { _, message, _, isMainFrame, _ -> if (isMainFrame) heard(message.data.orEmpty()) }
                loadUrl(HOST)
            }
        }.getOrNull() ?: return giveUp()
    }

    /** Hands out the page and its two scripts, and nothing else: whatever is asked for comes by here. */
    private class Shelf(private val context: Context) : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
            val name = request.url.toString().removePrefix(HOST)
            return when (name) {
                "" -> WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(PAGE.toByteArray()))
                "pele.js", "draw.js" -> WebResourceResponse("text/javascript", "utf-8", context.assets.open("diagrams/$name"))
                else -> WebResourceResponse("text/plain", "utf-8", 404, "Not here", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

        /** Android may end the page's process when memory is short; not answering that would end the app. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === page) giveUp()
            return true
        }
    }

    /** What the page says: a word, and for a drawing its id, its size and the picture, each on a line. */
    private fun heard(words: String) {
        val said = words.split('\n', limit = 5)
        val id = said.getOrNull(1)?.toIntOrNull()
        when {
            said[0] == "ready" -> { ready = true; waiting.keys.toList().forEach(::send) }
            id == null -> Unit
            said[0] == "drawn" && said.size == 5 -> worker.execute {
                val image = AssistantMedia.decodeDataUrl(said[4])?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
                val (width, height) = said[2].toFloatOrNull() to said[3].toFloatOrNull()
                main.post { finish(id, if (image == null || width == null || height == null) null else Drawing(image, said[4], width, height)) }
            }
            else -> finish(id, null)
        }
    }
}
