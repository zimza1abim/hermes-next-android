package com.hermeswebui.android.webapp

import com.google.common.truth.Truth.assertThat
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Test

class SameServerRedirectsTest {
    /** Answers each request with what [answer] makes of its path, and keeps what was asked. */
    private class Server(host: String, private val answer: (String) -> String) {
        private val socket = ServerSocket(0, 10, InetAddress.getByName(host))
        val url = "http://$host:${socket.localPort}"
        val asked = CopyOnWriteArrayList<List<String>>()

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) runCatching {
                    socket.accept().use { one ->
                        val reader = one.getInputStream().bufferedReader()
                        val head = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                        asked += head
                        one.getOutputStream().write(answer(head.first().split(' ')[1]).toByteArray())
                    }
                }
            }
        }

        fun close() = socket.close()
    }

    private val servers = mutableListOf<Server>()
    private fun server(host: String = "127.0.0.1", answer: (String) -> String) = Server(host, answer).also { servers += it }
    private fun ok(body: String) = "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
    private fun to(place: String, code: Int = 302) = "HTTP/1.1 $code Moved\r\nLocation: $place\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"

    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).addInterceptor(SameServerRedirects).build()
    private fun signed(url: String) = Request.Builder().url(url).header("Cookie", "session=secret")

    @After
    fun close() = servers.forEach { it.close() }

    @Test
    fun `the sign-in never goes along to another server`() {
        val other = server { ok("sign in here") }
        // The same machine under another port is another server too.
        val mine = server { to(other.url + "/login") }
        client.newCall(signed(mine.url + "/api").build()).execute().use { assertThat(it.code).isEqualTo(302) }
        assertThat(other.asked).isEmpty()
    }

    @Test
    fun `a redirect on the same server is followed with the sign-in, and does not go on for ever`() {
        val mine = server { path -> if (path == "/old") to("/new", 308) else if (path == "/round") to("/round") else ok("here") }
        client.newCall(signed(mine.url + "/old").post(ByteArray(0).toRequestBody()).build()).execute().use { assertThat(it.body?.string()).isEqualTo("here") }
        assertThat(mine.asked.last().first()).startsWith("POST /new")
        assertThat(mine.asked.last()).contains("Cookie: session=secret")
        client.newCall(signed(mine.url + "/round").build()).execute().use { assertThat(it.code).isEqualTo(302) }
    }

    @Test
    fun `only the plain address of a server leads to its secure one`() {
        fun same(from: String, to: String) = SameServerRedirects.sameServer(from.toHttpUrl(), to.toHttpUrl())
        assertThat(same("http://a.com/x", "https://a.com/x")).isTrue()
        assertThat(same("https://a.com/x", "http://a.com/x")).isFalse()
        assertThat(same("https://a.com/x", "https://b.a.com/x")).isFalse()
        assertThat(same("http://a.com:8787/x", "https://a.com/x")).isTrue()
        assertThat(same("http://a.com/x", "https://a.com:9443/x")).isFalse()
    }
}
