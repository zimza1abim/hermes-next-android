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
            listOf(RoomMember("m1", "default", "Main", handle = "main"), RoomMember("m2", "pilot", "pilot", handle = "pilot")), 1700000000.5))
        assertThat(next).isEqualTo(100)
        assertThat(RoomProtocol.rooms(result("""{"rooms":[],"next_offset":null}"""))).isEqualTo(emptyList<RoomRow>() to null)
        assertThat(RoomProtocol.rooms(result("""{"other":1}"""))).isNull()
    }

    @Test
    fun `a list of every profile's rooms says whose each is and which could not be read`() {
        val reply = result("""{"rooms":[{"room_id":"r1","name":"Team","profile":"nova","members":[
            {"member_id":"m1","profile":"nova","handle":"nova","target":{"kind":"local"}},
            {"member_id":"m2","profile":"nova","handle":"nova-mac","target":{"kind":"peer"}}]}],"unread_profiles":["juno"]}""")
        val room = RoomProtocol.rooms(reply)!!.first.single()
        assertThat(room.profile).isEqualTo("nova")
        assertThat(room.members.map { it.remote }).containsExactly(false, true).inOrder()
        assertThat(RoomProtocol.unreadProfiles(reply)).containsExactly("juno")
        assertThat(JSONObject(RoomProtocol.listAll(1, 0)).getString("method")).isEqualTo("groups.list_all")
    }

    @Test
    fun `a call about another profile's room names that profile, one about the server's own does not`() {
        fun params(frame: String) = JSONObject(frame).getJSONObject("params")
        listOf(
            RoomProtocol.state(1, "r", "nova"), RoomProtocol.log(1, "r", 0, "nova"), RoomProtocol.send(1, "r", "e", "hi", "nova"),
            RoomProtocol.stop(1, "r", "c", "nova"), RoomProtocol.continueDiscussion(1, "r", "d", "nova"),
            RoomProtocol.retryTask(1, "r", "t", profile = "nova"), RoomProtocol.approveTask(1, "r", "m", "t", 1, "once", "q", "nova"),
            RoomProtocol.capabilities(1, "nova"), RoomProtocol.list(1, 0, "nova"),
        ).forEach { assertThat(params(it).getString("profile")).isEqualTo("nova") }
        assertThat(params(RoomProtocol.state(1, "r")).has("profile")).isFalse()
        assertThat(params(RoomProtocol.list(1, 0)).has("profile")).isFalse()
    }

    @Test
    fun `a new group seats each bot under its profile and sends the name people know`() {
        val frame = JSONObject(RoomProtocol.create(1, "room-1", "회의", listOf(ProfileRow("default", "Hermes", own = true), ProfileRow("abd2-122", "김아무개"), ProfileRow("nova", "nova"))))
        assertThat(frame.getString("method")).isEqualTo("groups.create")
        val params = frame.getJSONObject("params")
        assertThat(params.getString("room_id")).isEqualTo("room-1")
        val members = params.getJSONArray("members").let { rows -> List(rows.length()) { rows.getJSONObject(it) } }
        assertThat(members.map { it.getString("handle") }).containsExactly("hermes", "abd2-122", "nova").inOrder()
        assertThat(members.map { it.optString("display_name") }).containsExactly("Hermes", "김아무개", "").inOrder()
        assertThat(members[1].getJSONObject("target").toString()).isEqualTo(JSONObject("""{"kind":"local","profile":"abd2-122"}""").toString())
        // Another bot already goes by "hermes": the default profile keeps its own name.
        assertThat(RoomProtocol.newMembers(listOf(ProfileRow("default", "Main"), ProfileRow("hermes", "H"))).map { it.getString("handle") }).containsExactly("default", "hermes").inOrder()
        assertThat(RoomProtocol.seatable(result("""{"seatable_profiles":["default","nova"]}"""))).containsExactly("default", "nova")
        assertThat(RoomProtocol.seatable(result("""{}"""))).isNull()
    }

    @Test
    fun `an approval shows what would run, from where the driver puts it`() {
        val state = RoomProtocol.parseState(result("""{"driver_status":{"working":true,
            "pending_actions":[{"kind":"approval","member_id":"m1","task_id":"t","execution_generation":2,"request_id":"q",
              "approval":{"request_id":"q","command":"rm -rf build","description":"Delete the build folder","choices":["once","session","deny"]}}],
            "member_activity":[{"member_id":"m1","status":"running","tool":"terminal"},{"member_id":"m2","status":"queued"}]}}"""))
        val approval = state.approvals.single()
        assertThat(approval.command).isEqualTo("rm -rf build")
        assertThat(approval.description).isEqualTo("Delete the build folder")
        assertThat(approval.choices).containsExactly("once", "session", "deny").inOrder()
        assertThat(state.work).containsExactly(RoomWork("m1", queued = false, tool = "terminal"), RoomWork("m2", queued = true, tool = null)).inOrder()
    }

    @Test
    fun `a discussion at its round limit can be continued until something else happens`() {
        fun paused(vararg kinds: String): String? = RoomProtocol.logPage(result("""{"events":[${kinds.withIndex().joinToString(",") { (index, kind) ->
            """{"seq":${index + 1},"event_id":"e$index","kind":"$kind","payload":{"status":"bounded","discussion_event_id":"d1","text":"x"}}"""
        }}],"cursor":${kinds.size}}"""), emptyList())!!.pausedDiscussionEventId
        assertThat(paused("message.user", "room.activity")).isEqualTo("d1")
        listOf("room.continued", "room.stop_requested", "message.user").forEach { assertThat(paused("room.activity", it)).isNull() }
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
    fun `what the user sent along from the Desktop is named, also without a word`() {
        val plan = RoomFile("att_1", "계획.pdf", "application/pdf")
        val file = """[{"attachment_id":"att_1","kind":"pdf","name":"계획.pdf","mime":"application/pdf","size":3}]"""
        val messages = RoomProtocol.logPage(result(
            """{"events":[
                {"room_id":"r","seq":1,"event_id":"e1","kind":"message.user","actor":{"kind":"user"},"payload":{"text":"봐 줘","attachments":$file}},
                {"room_id":"r","seq":2,"event_id":"e2","kind":"message.user","actor":{"kind":"user"},"payload":{"text":"","attachments":$file}},
                {"room_id":"r","seq":3,"event_id":"e3","kind":"message.user","actor":{"kind":"user"},"payload":{"text":"","attachments":[]}}
            ],"cursor":3}"""
        ), emptyList())!!.events.map { it.message }
        assertThat(messages.map { it?.let { m -> m.text to m.files } }).containsExactly("봐 줘" to listOf(plan), "" to listOf(plan), null).inOrder()
        assertThat(RoomProtocol.attachment("r", "e1", "att_1", "nova").toString()).isEqualTo(JSONObject("""{"profile":"nova","room_id":"r","event_id":"e1","attachment_id":"att_1"}""").toString())
        assertThat(RoomProtocol.attachmentBytes(JSONObject("""{"name":"계획.pdf","data_base64":"JVBERg=="}"""))!!.decodeToString()).isEqualTo("%PDF")
        assertThat(RoomProtocol.attachmentBytes(JSONObject("""{"data_base64":"??"}"""))).isNull()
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

    @Test
    fun `a group's approval is never given for good on its own`() {
        assertThat(RoomProtocol.allowance(emptyList())).isEqualTo("once")
        assertThat(RoomProtocol.allowance(listOf("always", "session", "once", "deny"))).isEqualTo("once")
        assertThat(RoomProtocol.allowance(listOf("always", "session", "deny"))).isEqualTo("session")
        assertThat(RoomProtocol.allowance(listOf("always", "deny"))).isNull()
    }
}
