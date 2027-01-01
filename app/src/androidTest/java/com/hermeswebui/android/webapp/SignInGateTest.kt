package com.hermeswebui.android.webapp

import com.google.common.truth.Truth.assertThat
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Test

/** The one way to the server that carries the sign-in. The servers here are on the phone itself and made up. */
class SignInGateTest {
    private class Server(private val answer: (String) -> String) {
        private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${socket.localPort}"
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
    private fun server(answer: (String) -> String) = Server(answer).also { servers += it }
    private fun reply(code: Int, body: String = "", vararg heads: String) =
        "HTTP/1.1 $code x\r\n" + heads.joinToString("") { "$it\r\n" } + "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"

    private fun mint(server: Server): TicketResult {
        val got = SynchronousQueue<TicketResult>()
        // No cookie of that address is in the jar, so the one kept aside is sent.
        SignInGate.mint(MonitorEndpoint.from(server.url)!!, "http://nobody.invalid", "session=made-up") { got.put(it) }
        return checkNotNull(got.poll(20, TimeUnit.SECONDS))
    }

    @After
    fun close() = servers.forEach { it.close() }

    @Test
    fun aTicketIsAskedForWithTheSignIn() {
        val mine = server { reply(200, """{"ticket":" t-1 "}""") }
        assertThat(mint(mine).ticket).isEqualTo("t-1")
        assertThat(mine.asked.single().first()).startsWith("POST /api/webapp/socket-ticket")
        assertThat(mine.asked.single()).contains("Cookie: session=made-up")
    }

    @Test
    fun refusedOrSentToAnotherServerTheSignInIsOver() {
        listOf(401, 403).forEach { code -> assertThat(mint(server { reply(code) }).signedOut).isTrue() }
        val other = server { reply(200, """{"ticket":"stolen"}""") }
        val moved = mint(server { reply(302, "", "Location: ${other.url}/login") })
        assertThat(moved.ticket).isNull()
        assertThat(moved.signedOut).isTrue()
        assertThat(other.asked).isEmpty()
    }

    @Test
    fun aServerWithoutTicketsAndOneInTroubleAreNotTakenForSignedOut() {
        assertThat(mint(server { reply(404) }).unsupported).isTrue()
        val trouble = mint(server { reply(500) })
        assertThat(trouble.signedOut || trouble.unsupported).isFalse()
        assertThat(trouble.ticket).isNull()
    }

    @Test
    fun aReplyThatIsTooLongIsLeftAlone() {
        val big = server { reply(200, """{"text":"${"x".repeat(4_000)}"}""") }
        val got = SynchronousQueue<String>()
        SignInGate.getJson(MonitorEndpoint.from(big.url)!!, "/api/x", "http://nobody.invalid", maxBodyBytes = 1_000) { got.put(it?.toString() ?: "nothing") }
        assertThat(got.poll(20, TimeUnit.SECONDS)).isEqualTo("nothing")
        SignInGate.getJson(MonitorEndpoint.from(big.url)!!, "/api/x", "http://nobody.invalid") { got.put(it?.toString() ?: "nothing") }
        assertThat(got.poll(20, TimeUnit.SECONDS)).contains("xxx")
    }
}
