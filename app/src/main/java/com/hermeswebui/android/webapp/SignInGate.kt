package com.hermeswebui.android.webapp

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONTokener

/** What one socket-ticket request returned. [cookie] is the cookie jar for the server after the reply. */
data class TicketResult(
    val ticket: String?,
    val signedOut: Boolean = false,
    /** The server has no gateway ticket endpoint: it is not an official Webapp server. */
    val unsupported: Boolean = false,
    val cookie: String? = null,
) {
    override fun toString() = "TicketResult(ticket=${if (ticket == null) "null" else "…"}, signedOut=$signedOut, unsupported=$unsupported)"
}

/** A server's answer: its status, 0 when there was none, and its JSON value when it had one. */
internal data class HttpAnswer(val code: Int, val body: Any?) {
    val ok: Boolean get() = code in 200..299
}

/** Work that is done one piece after the other on [thread]. What comes `first` goes before everything that still waits. */
internal class OneByOne(private val thread: Executor) {
    private val first = ConcurrentLinkedQueue<() -> Unit>()
    private val others = ConcurrentLinkedQueue<() -> Unit>()

    fun add(first: Boolean, work: () -> Unit) {
        (if (first) this.first else others) += work
        // There is a turn for each piece of work; whose it is, is only known when it comes.
        thread.execute { (this.first.poll() ?: others.poll())?.invoke() }
    }
}

/**
 * Every native socket-ticket request in the process, one at a time.
 *
 * Nous sign-in rotates its single-use refresh token on a request that refreshes, and refuses the
 * whole sign-in when a spent token is replayed. Two native clients (the monitor and the assistant)
 * minting at once would both send the same token, so each request reads the cookie jar only after the
 * previous one has stored its rotated cookie. A ticket goes before the calls that only read a page, or
 * a reconnect would wait for all of them. The one under way is never cut off for it: its answer may bring
 * the cookie the ticket needs.
 */
internal object SignInGate {
    private val line = OneByOne(Executors.newSingleThreadExecutor { Thread(it, "hermes-sign-in").apply { isDaemon = true } })
    /**
     * One connection pool for the ticket request and the sockets it opens. HTTP/1.1 only, so the
     * connection a ticket request just warmed up (TCP and TLS done) can carry the WebSocket upgrade
     * that follows instead of a fresh handshake to the server.
     */
    private val shared = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .protocols(listOf(Protocol.HTTP_1_1))
        // Every request here carries the sign-in cookie.
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(SameServerRedirects)
        .build()
    private val client = shared.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()

    /** A socket client on the shared pool. */
    fun socketClient(pingIntervalSeconds: Long): OkHttpClient = shared.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(pingIntervalSeconds, TimeUnit.SECONDS)
        .build()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    class Handle internal constructor() {
        @Volatile internal var cancelled = false
        @Volatile internal var call: Call? = null

        fun cancel() {
            cancelled = true
            call?.cancel()
        }
    }

    /**
     * Mints a ticket at [endpoint] with the jar's cookie for [cookieUrl], else [fallbackCookie].
     * [done] runs on the gate's thread, never after [Handle.cancel].
     */
    fun mint(endpoint: MonitorEndpoint, cookieUrl: String, fallbackCookie: String?, done: (TicketResult) -> Unit): Handle =
        exchange(cookieUrl, fallbackCookie, done, failed = { TicketResult(null, cookie = it) }, first = true, target = {
            url(endpoint.ticketUrl).post(ByteArray(0).toRequestBody()).header("Origin", endpoint.origin)
        }) { code, body, jar ->
            when {
                code == 401 || code == 403 -> TicketResult(null, signedOut = true, cookie = jar)
                // Sent to another address: a proxy in front wants its own sign-in first.
                code in 300..399 -> TicketResult(null, signedOut = true, cookie = jar)
                code == 404 || code == 405 -> TicketResult(null, unsupported = true, cookie = jar)
                code !in 200..299 -> TicketResult(null, cookie = jar)
                else -> TicketResult(parseTicket(body), cookie = jar)
            }
        }

    /**
     * Reads a JSON object from the server API at [path], in order with the ticket requests: any signed
     * request may rotate the sign-in cookie. [done] gets null on failure or when the response exceeds
     * [maxBodyBytes].
     */
    fun getJson(
        endpoint: MonitorEndpoint,
        path: String,
        cookieUrl: String,
        maxBodyBytes: Int = DEFAULT_MAX_BODY_BYTES,
        done: (JSONObject?) -> Unit,
    ): Handle =
        exchange(cookieUrl, null, done, failed = { null }, maxBodyBytes = maxBodyBytes, target = {
            url(endpoint.api(path)).get().header("Origin", endpoint.origin)
        }) { code, body, _ ->
            if (code !in 200..299 || body == null) null else runCatching { JSONTokener(body).nextValue() as? JSONObject }.getOrNull()
        }

    /**
     * Any server API call: GET, or POST/PUT with [body] (an empty body when null). [done] gets the reply's
     * JSON value (an object or an array), or null on failure.
     */
    fun call(endpoint: MonitorEndpoint, method: String, path: String, body: JSONObject?, cookieUrl: String, done: (Any?) -> Unit): Handle =
        send(endpoint, method, path, body, cookieUrl) { answer -> done(answer.body.takeIf { answer.ok }) }

    /** As [call], but [done] also learns why there is nothing. */
    fun send(endpoint: MonitorEndpoint, method: String, path: String, body: JSONObject?, cookieUrl: String, done: (HttpAnswer) -> Unit): Handle =
        exchange(cookieUrl, null, done, failed = { HttpAnswer(0, null) }, target = {
            val payload = (body?.toString() ?: "").toRequestBody("application/json".toMediaType())
            url(endpoint.api(path)).method(method, if (method == "GET") null else payload).header("Origin", endpoint.origin)
        }) { code, text, _ ->
            HttpAnswer(code, if (code !in 200..299 || text == null) null else runCatching { JSONTokener(text).nextValue() }.getOrNull()?.takeIf { it is JSONObject || it is org.json.JSONArray })
        }

    /** One request with the jar's cookie, storing any cookie the reply sets before the next request reads it. */
    private fun <T> exchange(
        cookieUrl: String,
        fallbackCookie: String?,
        done: (T) -> Unit,
        failed: (cookie: String?) -> T,
        maxBodyBytes: Int = DEFAULT_MAX_BODY_BYTES,
        first: Boolean = false,
        target: Request.Builder.() -> Request.Builder,
        parse: (code: Int, body: String?, jar: String?) -> T,
    ): Handle {
        val handle = Handle()
        line.add(first) {
            if (handle.cancelled) return@add
            val cookie = onMain { CookieManager.getInstance().getCookie(cookieUrl) } ?: fallbackCookie
            val request = Request.Builder()
                .target()
                .header("Accept", "application/json")
                .apply { if (!cookie.isNullOrBlank()) header("Cookie", cookie) }
                .build()
            val result = runCatching {
                client.newCall(request).also { handle.call = it }.execute().use { reply ->
                    val fresh = reply.headers("Set-Cookie")
                    val jar = if (fresh.isEmpty()) cookie else onMain {
                        val manager = CookieManager.getInstance()
                        fresh.forEach { manager.setCookie(reply.request.url.toString(), it) }
                        manager.flush()
                        manager.getCookie(cookieUrl)
                    } ?: cookie
                    val bodyText = if (reply.isSuccessful) {
                        val stream = reply.body?.byteStream()
                        if (stream == null) "" else readBodyStringBounded(stream, maxBodyBytes)
                    } else ""
                    if (reply.isSuccessful && bodyText == null) failed(jar)
                    else parse(reply.code, bodyText, jar)
                }
            }.getOrElse { failed(cookie) }
            if (!handle.cancelled) done(result)
        }
        return handle
    }

    internal const val DEFAULT_MAX_BODY_BYTES = 24 * 1024 * 1024

    /** Reads up to [maxBytes] from [input], returning null without OOM if the stream exceeds the cap. */
    internal fun readBytesBounded(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    internal fun readBodyStringBounded(input: java.io.InputStream, maxBytes: Int = DEFAULT_MAX_BODY_BYTES): String? =
        readBytesBounded(input, maxBytes)?.toString(Charsets.UTF_8)

    fun parseTicket(body: String?): String? = if (body == null) null else runCatching {
        (JSONTokener(body).nextValue() as? JSONObject)?.optString("ticket")?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** WebView's cookie store is used from the main thread, like the rest of the app does. */
    private fun <T> onMain(block: () -> T?): T? {
        if (Looper.myLooper() == Looper.getMainLooper()) return runCatching(block).getOrNull()
        var value: T? = null
        val latch = CountDownLatch(1)
        main.post {
            value = runCatching(block).getOrNull()
            latch.countDown()
        }
        return if (latch.await(5, TimeUnit.SECONDS)) value else null
    }
}
