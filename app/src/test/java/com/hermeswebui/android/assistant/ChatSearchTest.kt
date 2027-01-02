package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.webapp.HttpAnswer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class ChatSearchTest {
    private val asked = mutableListOf<Pair<String, (HttpAnswer) -> Unit>>()
    private val search = ChatSearch { method, path, _, done -> assertThat(method).isEqualTo("GET"); asked += path to done }

    private fun hit(id: String, at: Int, vararg more: Pair<String, String>) =
        JSONObject("""{"id":"$id","title":"제목 $id","last_active":$at,"source":"gateway","profile":"p","is_default_profile":false,"snippet":"어제 >>>빨래<<< 를 널었다"}""").apply { more.forEach { (name, value) -> put(name, value) } }
    private fun answer(vararg hits: JSONObject) = HttpAnswer(200, JSONObject().put("results", JSONArray(hits.toList())))
    private fun reply(answer: HttpAnswer) = asked.removeAt(0).second(answer)

    @Test
    fun `each bot's chats are looked through one after the other, newest first`() {
        search.find("빨래 널기", listOf("main", "nova"))
        assertThat(asked.single().first).startsWith("/api/sessions/search?q=%EB%B9%A8%EB%9E%98%20%EB%84%90%EA%B8%B0&")
        assertThat(asked.single().first).endsWith("&profile=main")
        reply(answer(hit("old", 10)))
        // What is there is shown while the next bot is asked.
        assertThat(search.found.value.rows.map { it.id }).containsExactly("old")
        assertThat(search.found.value.asking).isTrue()
        assertThat(asked.single().first).endsWith("&profile=nova")
        reply(answer(hit("new", 20), hit("old", 10)))
        assertThat(search.found.value.rows.map { it.id }).containsExactly("new", "old").inOrder()
        assertThat(search.found.value.asking).isFalse()
        assertThat(search.found.value.failed).isFalse()
        assertThat(search.found.value.rows.first().preview).isEqualTo("어제 빨래 를 널었다")
    }

    @Test
    fun `an answer to words that were typed over is dropped and no further bot is asked for them`() {
        search.find("빨래", listOf("main", "nova"))
        search.find("설거지", listOf("main"))
        reply(answer(hit("laundry", 10)))
        assertThat(search.found.value.rows).isEmpty()
        assertThat(search.found.value.needle).isEqualTo("설거지")
        assertThat(asked).hasSize(1)
        // A cleared field asks for nothing and keeps nothing.
        search.find("", listOf("main"))
        reply(answer(hit("dishes", 10)))
        assertThat(search.found.value).isEqualTo(ChatsFound())
        search.find("가", listOf("main"))
        assertThat(asked).isEmpty()
    }

    @Test
    fun `a bot whose chats could not be read does not hide those of the others`() {
        search.find("빨래", listOf("main", "nova"))
        reply(HttpAnswer(500, null))
        reply(answer(hit("a", 1)))
        assertThat(search.found.value.failed).isTrue()
        assertThat(search.found.value.rows).hasSize(1)
        // Tried again, what was found stays in sight and is not there twice.
        search.find("빨래", listOf("main"))
        assertThat(search.found.value.rows).hasSize(1)
        assertThat(search.found.value.failed).isFalse()
        reply(answer(hit("a", 1), hit("b", 2)))
        assertThat(search.found.value.rows.map { it.id }).containsExactly("b", "a").inOrder()
        // A server from before there was a search: nothing was found, and trying again would change nothing.
        search.find("걸레", emptyList())
        assertThat(asked.single().first).doesNotContain("profile=")
        reply(HttpAnswer(404, null))
        assertThat(search.found.value.failed).isFalse()
        assertThat(search.found.value.asking).isFalse()
    }

    @Test
    fun `a row tells where it is from, and the app's own errands are left out`() {
        val rows = AssistantProtocol.found(answer(
            hit("t", 1, "source" to "telegram"),
            hit("tool", 2, "role" to "tool", "snippet" to "{json: 1}", "preview" to "마지막 말"),
            hit("errand", 3, "title" to "나중에 읽기: 빨래 · #0af3"),
        ).body)!!
        assertThat(rows.map { it.id to it.kind }).containsExactly("t" to ChatKind.MESSAGING, "tool" to ChatKind.CHAT).inOrder()
        assertThat(rows[0].source).isEqualTo("telegram")
        assertThat(rows[0].profile).isEqualTo("p")
        assertThat(rows[1].preview).isEqualTo("마지막 말")
        assertThat(AssistantProtocol.found(null)).isNull()
    }
}
