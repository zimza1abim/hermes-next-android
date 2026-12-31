package com.hermeswebui.android.webapp

import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.Test

class RoomWatchTest {
    private class Call(val method: String, val params: JSONObject, val reply: (JSONObject?) -> Unit)

    private val calls = mutableListOf<Call>()
    private val timers = ArrayDeque<() -> Unit>()
    private val read = mutableMapOf<String, Long>()
    private val told = mutableListOf<GatewayEvent.GroupMessage>()
    private val watch = RoomWatch({ method, params, reply -> calls += Call(method, params, reply) }, { _, run -> timers += run }, { read }, { _, text -> text.replace("@abd", "@김아무개") }, { told += it })

    private fun tick() { while (timers.isNotEmpty()) timers.removeFirst()() }
    private fun answer(json: String?) = calls.removeAt(0).reply(json?.let(::JSONObject))
    private fun rooms(vararg ends: Pair<String, Long?>) = """{"rooms":[${ends.joinToString(",") { (id, end) ->
        """{"room_id":"$id","name":"방 $id","profile":"nova","latest_seq":$end,"members":[{"member_id":"m","profile":"nova","display_name":"Nova"},{"member_id":"p","profile":"nova","display_name":"Mac","target":{"kind":"peer"}}]}"""
    }}]}"""
    private fun said(seq: Long, text: String, member: String? = "m") =
        """{"seq":$seq,"event_id":"e$seq","kind":"message","actor":${if (member == null) """{"kind":"user"}""" else """{"kind":"member","id":"$member"}"""},"payload":{"text":"$text"},"created_at":1}"""
    private fun log(end: Long, vararg events: String, more: Boolean = false) = """{"events":[${events.joinToString(",")}],"cursor":$end,"latest_seq":$end,"has_more":$more,"authority":{"epoch":1}}"""

    @Test
    fun `what was there before is not news, what comes after is`() {
        watch.connected()
        assertThat(calls.single().method).isEqualTo("groups.list_all")
        answer(rooms("a" to 5, "b" to 2))
        tick()
        // Nothing moved: nothing is asked.
        assertThat(calls).isEmpty()
        watch.changed(setOf("a"))
        watch.changed(setOf("a"))
        tick()
        val call = calls.single()
        assertThat(call.method).isEqualTo("groups.log")
        assertThat(call.params.getLong("since_seq")).isEqualTo(5)
        assertThat(call.params.getString("profile")).isEqualTo("nova")
        answer(log(8, said(6, "내가 쓴 글", member = null), said(7, "@abd 확인했어요"), said(8, "저도요", member = "p")))
        assertThat(told).containsExactly(
            GatewayEvent.GroupMessage("a", "방 a", "nova", "nova", "m", "Nova", "@김아무개 확인했어요", 7),
            // A bot of another machine is known by its name only: its profile there is somebody else here.
            GatewayEvent.GroupMessage("a", "방 a", "nova", null, "p", "Mac", "저도요", 8),
        ).inOrder()
        assertThat(watch.saved()).containsExactly("a", 8L, "b", 2L)
    }

    @Test
    fun `what was read on screen is not told, what came right after is`() {
        read["a"] = 5
        watch.connected()
        answer(rooms("a" to 7))
        tick()
        assertThat(calls.single().params.getLong("since_seq")).isEqualTo(5)
        // Read on, meanwhile, on the chats screen.
        answer(log(7, said(6, "하나"), said(7, "둘")))
        assertThat(told.map { it.seq }).containsExactly(6L, 7L).inOrder()
        read["a"] = 9
        watch.changed(setOf("a"))
        tick()
        assertThat(calls.single().params.getLong("since_seq")).isEqualTo(9)
    }

    @Test
    fun `what was told before another screen of the app was visited is not told again, what came during it is`() {
        read["a"] = 5
        watch.connected()
        answer(rooms("a" to 7))
        tick()
        answer(log(7, said(6, "하나"), said(7, "둘")))
        watch.clear()
        told.clear()
        watch.connected()
        answer(rooms("a" to 8))
        tick()
        assertThat(calls.single().params.getLong("since_seq")).isEqualTo(7)
        answer(log(8, said(8, "셋")))
        assertThat(told.map { it.seq }).containsExactly(8L)
    }

    @Test
    fun `after a break the socket finds what was written meanwhile`() {
        watch.connected()
        answer(rooms("a" to 5))
        watch.changed(setOf("a"))
        tick()
        val lost = calls.removeAt(0)
        watch.connected()
        // An answer of the socket that broke counts for nothing.
        lost.reply(JSONObject(log(6, said(6, "옛"))))
        assertThat(told).isEmpty()
        answer(rooms("a" to 6, "new" to 2))
        tick()
        assertThat(calls.map { it.params.getString("room_id") to it.params.getLong("since_seq") }).containsExactly("a" to 5L, "new" to 0L)
        answer(log(6, said(6, "새 글")))
        assertThat(told.single().text).isEqualTo("새 글")
    }

    @Test
    fun `an older server is asked for its own groups, and one that does not say where they end is asked that first`() {
        watch.connected()
        answer(null)
        assertThat(calls.single().method).isEqualTo("groups.list")
        answer(rooms("a" to null))
        tick()
        assertThat(calls.single().params.getInt("limit")).isEqualTo(1)
        answer("""{"events":[${said(1, "첫 글")}],"cursor":1,"latest_seq":40,"has_more":true}""")
        tick()
        assertThat(told).isEmpty()
        assertThat(calls).isEmpty()
        assertThat(watch.saved()).containsExactly("a", 40L)
        // No groups at all, or no group calls: it stays quiet.
        watch.connected()
        answer(null)
        answer(null)
        tick()
        assertThat(calls).isEmpty()
    }

    @Test
    fun `a flood tells its last words, a log written anew goes on from its end, a bad answer changes nothing`() {
        watch.connected()
        answer(rooms("a" to 0))
        watch.changed(setOf("a"))
        tick()
        answer(log(100, *(1L..100L).map { said(it, "글 $it") }.toTypedArray(), more = true))
        assertThat(told.map { it.seq }).containsExactly(96L, 97L, 98L, 99L, 100L).inOrder()
        tick()
        assertThat(calls.single().params.getLong("since_seq")).isEqualTo(100)
        answer(null)
        assertThat(watch.saved()["a"]).isEqualTo(100)
        watch.changed(setOf("a"))
        tick()
        answer(log(3, said(1, "처음부터")))
        assertThat(watch.saved()["a"]).isEqualTo(3)
        assertThat(told).hasSize(5)
    }

    @Test
    fun `a group that is not ours is looked for once, however often it moves`() {
        watch.connected()
        answer(rooms("a" to 1))
        watch.changed(setOf("theirs", "a"))
        assertThat(calls.removeAt(0).also { it.reply(JSONObject(rooms("a" to 1))) }.method).isEqualTo("groups.list_all")
        tick()
        // The one of ours that moved with it is read all the same.
        assertThat(calls.removeAt(0).params.getString("room_id")).isEqualTo("a")
        repeat(5) { watch.changed(setOf("theirs")) }
        tick()
        assertThat(calls).isEmpty()
    }

    @Test
    fun `an unknown group is looked up, and the app on screen forgets it all`() {
        watch.restore(mapOf("a" to 3L))
        watch.connected()
        answer(rooms("a" to 4))
        tick()
        assertThat(calls.removeAt(0).params.getLong("since_seq")).isEqualTo(3)
        watch.changed(setOf("other"))
        assertThat(calls.single().method).isEqualTo("groups.list_all")
        watch.changed(null)
        assertThat(calls).hasSize(1)
        watch.clear()
        answer(rooms("other" to 1))
        tick()
        assertThat(calls).isEmpty()
        assertThat(watch.saved()).isEmpty()
    }

    @Test
    fun `a group nobody ever opened goes on from what was told of it`() {
        watch.connected()
        answer(rooms("a" to 6))
        tick()
        watch.changed(setOf("a"))
        tick()
        answer(log(7, said(7, "둘")))
        watch.clear()
        told.clear()
        watch.connected()
        answer(rooms("a" to 8))
        tick()
        answer(log(8, said(8, "셋")))
        assertThat(told.map { it.seq }).containsExactly(8L)
    }

    @Test
    fun `a list in parts is read to its end`() {
        watch.connected()
        assertThat(calls.single().params.getInt("offset")).isEqualTo(0)
        calls.removeAt(0).reply(JSONObject(rooms("a" to 5)).put("next_offset", 100))
        assertThat(calls.single().params.getInt("offset")).isEqualTo(100)
        answer(rooms("b" to 2))
        assertThat(calls).isEmpty()
        watch.changed(setOf("b"))
        tick()
        answer(log(3, said(3, "뒤쪽 그룹")))
        assertThat(told.map { it.text }).containsExactly("뒤쪽 그룹")
    }
}
