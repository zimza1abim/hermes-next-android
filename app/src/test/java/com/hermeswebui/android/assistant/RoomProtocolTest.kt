package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.Test

class RoomProtocolTest {
    private fun result(json: String) = JSONObject(json)

    @Test
    fun `a list page names each live room with its members, and a disbanded room is left out`() {
        val (rooms, next) = RoomProtocol.rooms(result(
            """{"rooms":[
                {"room_id":"r1","name":"Team","updated_at":1700000000.5,"members":[
                  {"member_id":"m1","profile":"default","handle":"main","display_name":"Main"},
                  {"member_id":"m2","profile":"pilot","handle":"pilot"}]},
                {"room_id":"r2","name":"Old","disbanded_at":1690000000,"members":[]}
            ],"next_offset":100}"""
        ))!!
        assertThat(rooms).containsExactly(RoomRow("r1", "Team",
            listOf(RoomMember("m1", "default", "Main"), RoomMember("m2", "pilot", "pilot")), 1700000000.5))
        assertThat(next).isEqualTo(100)
        assertThat(RoomProtocol.rooms(result("""{"rooms":[],"next_offset":null}"""))).isEqualTo(emptyList<RoomRow>() to null)
        assertThat(RoomProtocol.rooms(result("""{"other":1}"""))).isNull()
    }

    @Test
    fun `a room becomes a list row of its own kind`() {
        val row = RoomProtocol.row(RoomRow("r1", "Team", listOf(RoomMember("m1", "default", "Main"), RoomMember("m2", "pilot", "Pilot")), 5.0))
        assertThat(row.kind).isEqualTo(ChatKind.ROOM)
        assertThat(row.id).isEqualTo("r1")
        assertThat(row.preview).isEqualTo("Main, Pilot")
        assertThat(row.profile).isNull()
    }

    @Test
    fun `log events become messages, a member's words carry its name and notices are not messages`() {
        val members = listOf(RoomMember("m1", "default", "Main"))
        val page = RoomProtocol.logPage(result(
            """{"events":[
                {"room_id":"r","seq":1,"event_id":"e1","kind":"message.user","actor":{"kind":"user","id":"desktop"},"payload":{"text":"hi all"},"created_at":1},
                {"room_id":"r","seq":2,"event_id":"e2","kind":"message.member","actor":{"kind":"member","id":"m1"},"payload":{"content":"hello"},"created_at":2},
                {"room_id":"r","seq":3,"event_id":"e3","kind":"message.member","actor":{"kind":"member","id":"m9","display_name":"Guest"},"payload":{"text":"yo"},"created_at":3},
                {"room_id":"r","seq":4,"event_id":"e4","kind":"turn.failed","actor":{"kind":"system","id":"driver"},"payload":{"member_id":"m1"},"created_at":4}
            ],"cursor":4,"latest_seq":4,"has_more":false,"authority":{"gateway_id":"g","epoch":2}}"""
        ), members)!!
        assertThat(page.cursor).isEqualTo(4)
        assertThat(page.epoch).isEqualTo(2)
        assertThat(page.hasMore).isFalse()
        val messages = page.events.map { it.message }
        assertThat(messages[0]).isEqualTo(RoomMessage(1, "e1", null, null, "hi all", 1.0))
        assertThat(messages[0]!!.mine).isTrue()
        assertThat(messages[1]).isEqualTo(RoomMessage(2, "e2", "m1", "Main", "hello", 2.0))
        assertThat(messages[2]!!.author).isEqualTo("Guest")
        assertThat(messages[3]).isNull()
    }

    @Test
    fun `a log page applies only from the cursor on, skips what is held and refuses a hole`() {
        fun events(vararg seqs: Long) = seqs.map { RoomEvent(it, null) }
        assertThat(RoomProtocol.after(2, events(1, 2, 3, 4))!!.map { it.seq }).containsExactly(3L, 4L).inOrder()
        assertThat(RoomProtocol.after(2, events(4, 3))!!.map { it.seq }).containsExactly(3L, 4L).inOrder()
        assertThat(RoomProtocol.after(2, events(3, 5))).isNull()
        assertThat(RoomProtocol.after(0, emptyList())).isEmpty()
    }

    @Test
    fun `a message is sent with its own id as the idempotency key and starts its own thread`() {
        val frame = JSONObject(RoomProtocol.send(7, "r1", "ev-1", "hello"))
        assertThat(frame.getString("method")).isEqualTo("groups.send")
        assertThat(frame.getInt("id")).isEqualTo(7)
        val params = frame.getJSONObject("params")
        assertThat(params.getString("room_id")).isEqualTo("r1")
        assertThat(params.getString("event_id")).isEqualTo("ev-1")
        val payload = params.getJSONObject("payload")
        assertThat(payload.getString("text")).isEqualTo("hello")
        assertThat(payload.getString("thread_id")).isEqualTo("ev-1")
        assertThat(payload.getJSONArray("attachments").length()).isEqualTo(0)
        // The server owns the actor and the profile: the app names neither.
        assertThat(params.has("profile")).isFalse()
        assertThat(params.has("actor")).isFalse()
    }

    @Test
    fun `only a receipt naming the message delivers it, and only admitted false refuses it`() {
        fun reply(json: String) = AssistantProtocol.parse(json) as AssistantFrame.Reply
        assertThat(RoomProtocol.sendOutcome(reply("""{"jsonrpc":"2.0","id":1,"result":{"event":{},"client_event_id":"ev"}}"""), "ev"))
            .isEqualTo(RoomProtocol.SendOutcome.DELIVERED)
        assertThat(RoomProtocol.sendOutcome(reply("""{"jsonrpc":"2.0","id":1,"result":{"event":{},"client_event_id":"ev","accepted":true}}"""), "ev"))
            .isEqualTo(RoomProtocol.SendOutcome.DELIVERED)
        assertThat(RoomProtocol.sendOutcome(reply("""{"jsonrpc":"2.0","id":1,"result":{"event":{},"client_event_id":"other"}}"""), "ev"))
            .isEqualTo(RoomProtocol.SendOutcome.UNCONFIRMED)
        assertThat(RoomProtocol.sendOutcome(reply("""{"jsonrpc":"2.0","id":1,"result":{"event":{},"client_event_id":"ev","accepted":false}}"""), "ev"))
            .isEqualTo(RoomProtocol.SendOutcome.UNCONFIRMED)
        assertThat(RoomProtocol.sendOutcome(reply("""{"jsonrpc":"2.0","id":1,"error":{"code":4111,"message":"busy","data":{"admitted":false}}}"""), "ev"))
            .isEqualTo(RoomProtocol.SendOutcome.REFUSED)
        // A code or reason alone proves nothing: the same refusal can follow a committed event.
        assertThat(RoomProtocol.sendOutcome(reply("""{"jsonrpc":"2.0","id":1,"error":{"code":4111,"message":"busy","data":{"reason":"x"}}}"""), "ev"))
            .isEqualTo(RoomProtocol.SendOutcome.UNCONFIRMED)
        assertThat(RoomProtocol.sendOutcome(reply("""{"jsonrpc":"2.0","id":1,"error":{"code":-32000,"message":"boom"}}"""), "ev"))
            .isEqualTo(RoomProtocol.SendOutcome.UNCONFIRMED)
    }

    @Test
    fun `list and log requests page by offset and cursor`() {
        val list = JSONObject(RoomProtocol.list(3, 100))
        assertThat(list.getString("method")).isEqualTo("groups.list")
        assertThat(list.getJSONObject("params").getInt("offset")).isEqualTo(100)
        assertThat(list.getJSONObject("params").getInt("limit")).isEqualTo(RoomProtocol.PAGE)
        val log = JSONObject(RoomProtocol.log(4, "r1", 42))
        assertThat(log.getString("method")).isEqualTo("groups.log")
        assertThat(log.getJSONObject("params").getLong("since_seq")).isEqualTo(42)
        assertThat(RoomProtocol.driver(result("""{"driver":true}"""))).isTrue()
        assertThat(RoomProtocol.driver(result("""{"driver":false}"""))).isFalse()
        assertThat(RoomProtocol.driver(null)).isFalse()
    }
}
