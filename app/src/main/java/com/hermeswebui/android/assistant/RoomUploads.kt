package com.hermeswebui.android.assistant

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A photo or a file on its way into a group. [manifest] is how the message names it once the server has it. */
internal data class RoomUpload(
    val id: String,
    val name: String,
    val thumbnail: ImageBitmap?,
    val size: Long,
    val manifest: String? = null,
    val failed: Boolean = false,
) {
    val ready: Boolean get() = manifest != null
}

/** What was read from the phone for an upload. */
internal class RoomFileBytes(val name: String, val mime: String, val base64: String, val size: Long, val thumbnail: ImageBitmap?)

/**
 * The files of the message that is being written. Each goes to the server as soon as it is picked and is only named by
 * the message, as in Desktop; one that is taken out again stays there unused, and the server clears it away. Main thread only.
 */
internal class RoomUploads(private val ask: (String, JSONObject, (AssistantFrame.Reply?) -> Unit) -> Unit) {
    val files = MutableStateFlow<List<RoomUpload>>(emptyList())
    private var room: RoomRow? = null

    /** What was picked and waits for the one before it: all at once would be more than the connection holds, and it would close. */
    private val waiting = LinkedHashMap<String, RoomFileBytes>()
    private var sending: String? = null

    /** Another room, or none: what was picked was meant for the one before. */
    fun of(next: RoomRow?) {
        if (next?.id != room?.id) {
            files.value = emptyList()
            waiting.clear()
        }
        room = next
    }

    /** Why [file] cannot go along, or null once it is on its way. */
    fun add(id: String, file: RoomFileBytes): String? {
        val into = room ?: return "그룹을 먼저 열어 주세요"
        if (files.value.size >= MOST) return "한 번에 ${MOST}개까지 보낼 수 있어요"
        if (files.value.sumOf { it.size } + file.size > ALL_BYTES) return "한 번에 보내기에는 너무 커요"
        files.value = files.value + RoomUpload(id, file.name, file.thumbnail, file.size)
        waiting[id] = file
        next()
        return null
    }

    private fun next() {
        if (sending != null) return
        val into = room ?: return
        val (id, file) = waiting.entries.firstOrNull() ?: return
        waiting -= id
        sending = id
        ask("groups.attachment.upload", RoomProtocol.upload(into.id, id, file, into.profile)) { reply ->
            val manifest = reply?.takeIf { it.ok }?.result?.let(RoomProtocol::manifest)
            files.value = files.value.map { if (it.id == id) it.copy(manifest = manifest, failed = manifest == null) else it }
            sending = null
            next()
        }
    }

    fun remove(id: String) {
        waiting -= id
        files.value = files.value.filterNot { it.id == id }
    }

    /** Whether the message can go: nothing is still on its way, and nothing failed to get there. */
    val settled: Boolean get() = files.value.all { it.ready }

    /** What the message names, which is now sent and no longer being written. */
    fun take(): List<String> = files.value.mapNotNull { it.manifest }.also { files.value = emptyList() }

    companion object {
        const val MOST = 8
        private const val ALL_BYTES = 25_000_000L

        fun kind(mime: String): String = if (mime.startsWith("image/")) "image" else if (mime == "application/pdf") "pdf" else "file"

        fun array(manifests: List<String>): JSONArray = JSONArray(manifests.map { JSONObject(it) })
    }
}
