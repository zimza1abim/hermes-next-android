package com.hermeswebui.android.webapp

import com.hermeswebui.android.assistant.RoomProtocol
import com.hermeswebui.android.assistant.RoomRow
import org.json.JSONObject

/**
 * The group chats while the app is away. A group is no session, so nothing about it comes with the chats the
 * monitor attaches to: the server only says which groups moved (`groups.changed`), and what is new is read from
 * their logs, from where this phone last read. Nothing is asked while nothing moves. Main thread only.
 */
internal class RoomWatch(
    /** One gateway call on the monitor's socket; [reply] gets null when it was refused. */
    private val send: (method: String, params: JSONObject, reply: (JSONObject?) -> Unit) -> Unit,
    private val later: (delayMs: Long, run: () -> Unit) -> Unit,
    /** How far each group was read on this phone's screens, by its id. */
    private val read: () -> Map<String, Long>,
    /** A group's text as people read it: names after each `@`. */
    private val readable: (RoomRow, String) -> String,
    private val deliver: (GatewayEvent.GroupMessage) -> Unit,
) {
    private val rooms = mutableMapOf<String, RoomRow>()
    private val cursors = mutableMapOf<String, Long>()
    /** How far each group was told before [clear]: a visit to another screen of the app makes none of it news again. */
    private val told = mutableMapOf<String, Long>()
    private val due = linkedSetOf<String>()
    /** Groups that moved and were not among the listed ones: somebody else's, or gone. They are not looked for again. */
    private val strangers = mutableSetOf<String>()
    private val sought = mutableSetOf<String>()
    private val reading = mutableSetOf<String>()
    private var listing = false
    /** The groups were listed in this run: one that turns up later is new, and all of it is. */
    private var listed = false
    private var waiting = false
    private var connection = 0

    /** The socket is ready: whatever was written since is found by comparing each group's end. */
    fun connected() {
        connection++
        listing = false
        waiting = false
        reading.clear()
        due.clear()
        strangers.clear()
        sought.clear()
        list(everybody = true)
    }

    /** [ids] are the groups that moved; null when the server cannot say which. */
    fun changed(ids: Set<String>?) {
        if (ids == null) return list(everybody = true)
        val (known, unknown) = (ids - strangers).partition { it in rooms }
        due += known
        readSoon()
        if (unknown.isNotEmpty()) {
            sought += unknown
            list(everybody = true)
        }
    }

    /** The app is on screen, where the user reads for themselves. */
    fun clear() {
        connection++
        rooms.clear()
        cursors.forEach { (id, seq) -> told[id] = maxOf(seq, told[id] ?: 0L) }
        cursors.clear()
        due.clear()
        reading.clear()
        strangers.clear()
        sought.clear()
        listing = false
        listed = false
        waiting = false
    }

    fun saved(): Map<String, Long> = cursors.toMap()

    /** What [saved] gave in an earlier process. */
    fun restore(marks: Map<String, Long>) {
        cursors.putAll(marks)
    }

    private fun list(everybody: Boolean) {
        if (listing) return
        listing = true
        page(everybody, offset = 0)
    }

    /** The list comes in parts when the groups are many; only with the last one is it known who is missing from it. */
    private fun page(everybody: Boolean, offset: Int) {
        val mine = connection
        send(if (everybody) "groups.list_all" else "groups.list", JSONObject().put("limit", RoomProtocol.PAGE).put("offset", offset)) { result ->
            if (mine != connection) return@send
            val rows = result?.optJSONArray("rooms")
            if (rows == null) {
                listing = false
                // A server from before it could list every bot's groups has those of its own.
                if (everybody && offset == 0) list(everybody = false)
                return@send
            }
            val seen = read()
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val room = RoomProtocol.room(row) ?: continue
                val end = (row.opt("latest_seq") as? Number)?.toLong()
                // As far as it was told or read, whichever is later; a group nobody opened has only been told of.
                val from = listOfNotNull(cursors[room.id], seen[room.id], told[room.id]).maxOrNull()
                    ?: if (listed && room.id !in rooms) 0L else end
                rooms[room.id] = room
                // Without a word on where it ends, the group is only asked about its end.
                if (from != null) cursors[room.id] = from
                if (from == null || end == null || end > from) due += room.id
            }
            val next = (result.opt("next_offset") as? Number)?.toInt()
            if (next != null && next > offset && rooms.size < MOST_GROUPS) return@send page(everybody, next)
            listing = false
            listed = true
            strangers += sought - rooms.keys
            sought.clear()
            readSoon()
        }
    }

    /** Several groups, and several words in one, move together; they are read together. */
    private fun readSoon() {
        if (waiting || due.isEmpty()) return
        waiting = true
        val mine = connection
        later(GATHER_MS) {
            if (mine != connection) return@later
            waiting = false
            val seen = read()
            due.toList().filterNot { it in reading }.forEach { readRoom(it, seen) }
        }
    }

    private fun readRoom(id: String, seen: Map<String, Long>) {
        due -= id
        val room = rooms[id] ?: return
        val known = cursors[id]
        // What was read on screen meanwhile is not news.
        val from = known?.let { maxOf(it, seen[id] ?: 0L) }
        reading += id
        val mine = connection
        val params = JSONObject().put("room_id", id).put("since_seq", from ?: 0L).put("limit", if (from == null) 1 else RoomProtocol.PAGE)
        room.profile?.let { params.put("profile", it) }
        send("groups.log", params) { result ->
            if (mine != connection) return@send
            reading -= id
            val end = (result?.opt("latest_seq") as? Number)?.toLong()
            val page = RoomProtocol.logPage(result, room.members)
            when {
                page == null -> Unit
                from == null -> cursors[id] = end ?: page.cursor
                // The log was written anew, from another machine's copy: go on from its end.
                end != null && end < from -> cursors[id] = end
                else -> {
                    cursors[id] = maxOf(from, page.cursor)
                    page.events.filter { it.seq > from }.mapNotNull { it.message }.filterNot { it.mine }.takeLast(MOST).forEach { message ->
                        val member = room.members.firstOrNull { it.id == message.memberId }
                        deliver(
                            GatewayEvent.GroupMessage(
                                id, room.name, room.profile, member?.profile?.takeUnless { member.remote }, message.memberId, message.author ?: member?.name.orEmpty(),
                                readable(room, message.text), message.seq,
                            )
                        )
                    }
                    if (page.hasMore && page.cursor > from) due += id
                }
            }
            readSoon()
        }
    }

    private companion object {
        /** More groups than anyone has; a server that pages without end is not followed for ever. */
        const val MOST_GROUPS = 1_000
        const val GATHER_MS = 2_000L
        /** Of what was written at once only the last words are told. */
        const val MOST = 5
    }
}
