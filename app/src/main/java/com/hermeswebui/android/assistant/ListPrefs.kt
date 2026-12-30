package com.hermeswebui.android.assistant

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * What this phone alone knows about the chats list: which groups stand on top, how far each was read, and
 * the order of the bots. The server keeps none of it (Desktop keeps its own too). Compose state, so a
 * change redraws the list at once. Main thread only.
 */
internal object ListPrefs {
    private const val PREFS = "hermes_list"
    private const val PINNED = "pinned_rooms"
    private const val ORDER = "bot_order"
    private const val READ = "rooms_read"
    private const val SPEAKERS = "rooms_spoke"
    private const val MAX_SPEAKERS = 500

    var pinnedRooms: Set<String> by mutableStateOf(emptySet())
        private set
    /** Bots by profile name, [MAIN_BOT] for the server's own; empty until the user moved one. */
    var botOrder: List<String> by mutableStateOf(emptyList())
        private set
    /** When each group was last read here, as the server's own time of its last change. */
    var roomsRead: Map<String, Double> by mutableStateOf(emptyMap())
        private set
    /** Which bot wrote last in each group, by its place there: its picture stands for the group. */
    var speakers: Map<String, String> by mutableStateOf(emptyMap())
        private set
    private var loaded = false

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun preload(context: Context) {
        if (loaded) return
        loaded = true
        val stored = prefs(context)
        pinnedRooms = stored.getStringSet(PINNED, null).orEmpty().toSet()
        botOrder = runCatching { JSONArray(stored.getString(ORDER, "[]")).let { rows -> List(rows.length()) { rows.getString(it) } } }.getOrDefault(emptyList())
        roomsRead = runCatching { JSONObject(stored.getString(READ, "{}").orEmpty()).let { row -> row.keys().asSequence().associateWith { row.getDouble(it) } } }.getOrDefault(emptyMap())
        speakers = runCatching { JSONObject(stored.getString(SPEAKERS, "{}").orEmpty()).let { row -> row.keys().asSequence().associateWith { row.getString(it) } } }.getOrDefault(emptyMap())
    }

    fun noteSpeaker(context: Context, room: String, member: String) {
        preload(context)
        if (speakers[room] == member) return
        speakers = ((speakers - room) + (room to member)).entries.toList().takeLast(MAX_SPEAKERS).associate { it.key to it.value }
        prefs(context).edit().putString(SPEAKERS, JSONObject(speakers).toString()).apply()
    }

    fun pinRoom(context: Context, id: String, pinned: Boolean) {
        pinnedRooms = if (pinned) pinnedRooms + id else pinnedRooms - id
        prefs(context).edit().putStringSet(PINNED, pinnedRooms).apply()
    }

    fun orderBots(context: Context, shown: List<String?>) {
        botOrder = keepOrder(shown, botOrder)
        prefs(context).edit().putString(ORDER, JSONArray(botOrder).toString()).apply()
    }

    /** The list was read: a group never seen before starts out read, and the [open] one is being read. */
    fun noteRooms(context: Context, rooms: List<RoomRow>, open: RoomView?) {
        val next = readMarks(rooms, open, roomsRead)
        if (next == roomsRead) return
        roomsRead = next
        prefs(context).edit().putString(READ, JSONObject(next).toString()).apply()
    }
}

/** The server's own bot among profile names, which are never empty. */
internal const val MAIN_BOT = ""

/** [bots] (null is the main bot) in the user's [order]; one the order does not know yet comes after the others. */
internal fun orderedBots(bots: List<String?>, order: List<String>): List<String?> {
    val places = order.withIndex().associate { (index, name) -> name to index }
    return bots.withIndex().sortedWith(compareBy({ places[it.value ?: MAIN_BOT] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
}

/** The order to store after the user arranged [shown]; a bot that is not there now keeps a place at the end. */
internal fun keepOrder(shown: List<String?>, stored: List<String>): List<String> = shown.map { it ?: MAIN_BOT }.let { now -> now + stored.filterNot { it in now } }

/** [read] with a mark for each of [rooms] that has none, and the [open] one's moved up to what is on screen. */
internal fun readMarks(rooms: List<RoomRow>, open: RoomView?, read: Map<String, Double>): Map<String, Double> {
    val fresh = rooms.filter { it.id !in read || it.id == open?.room?.id }.mapNotNull { room -> room.updatedAt?.let { room.id to it } }
    val seen = open?.let { view -> listOfNotNull(view.lastAt, view.room.updatedAt).maxOrNull()?.let { view.room.id to it } }
    return (read.toList() + fresh + listOfNotNull(seen)).groupBy({ it.first }, { it.second }).mapValues { it.value.max() }
}

/** [faces] with the bot that wrote last in front; as they were when it is not known, or no longer there. */
internal fun speakerFirst(faces: List<RoomFace>, speaker: String?): List<RoomFace> = faces.sortedBy { if (it.id == speaker) 0 else 1 }

/** Whether [room] changed since it was last read here. One never seen before counts as read: its past is not news. */
internal fun roomUnread(room: RoomRow, read: Map<String, Double>): Boolean {
    val seen = read[room.id] ?: return false
    // The room's time and its last event's are written together, but not to the microsecond.
    return (room.updatedAt ?: return false) > seen + 0.5
}
