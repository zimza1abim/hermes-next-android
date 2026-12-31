package com.hermeswebui.android.assistant

import com.hermeswebui.android.webapp.HttpAnswer
import java.io.File
import java.util.concurrent.Executor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal enum class ArtifactKind { IMAGE, FILE, LINK }

/** Something a bot made or gave in a chat: a picture or a file on the Hermes machine, or a web address. */
internal data class Artifact(
    val kind: ArtifactKind,
    /** A path on the Hermes machine or a web address. */
    val value: String,
    val name: String,
    val chat: String,
    val chatTitle: String?,
    val profile: String?,
    /** Unix milliseconds. */
    val at: Long,
)

/**
 * Finds what the bots made in a chat's messages. The server keeps no list of it, so, like Hermes Desktop, the
 * phone reads the chats. A path counts only where the bot hands it over or says it made it: what it merely read
 * or listed is its own working material. Pure; no Android.
 */
internal object ArtifactFinder {
    private val MARKDOWN = Regex("(!?)\\[([^]\\n]*)]\\(\\s*<?((?:[^()\\s<>]|\\([^()\\s]*\\))+)>?(?:\\s+[\"'][^\"'\\n]*[\"'])?\\s*\\)")
    private val MEDIA = Regex("MEDIA:\\s*(\"[^\"\\n]+\"|'[^'\\n]+'|`[^`\\n]+`|\\S+)")
    private val WEB = Regex("https?://[^\\s<>\"'`)\\]]+")
    private val PATH = Regex("(?<![\\w/.~:])((?:~|\\.{1,2})?/[^\\s\"'`<>()|*]+\\.[A-Za-z0-9]{1,8})(?![\\w/])")
    /** Said before a path on its line, it tells that the file was made. */
    private val MADE = Regex("\\b(?:creat|writ|wrote|sav(?:e|ing)|generat|export|render|produc)|저장|만들|생성|작성|내보냈", RegexOption.IGNORE_CASE)
    /** Tools whose answer names what they made. */
    private val MAKER = Regex("(?:^|_)(?:creat(?:e|ion)|download|export|generat(?:e|ion)|render|save|speech|tts|write)(?:_|$)", RegexOption.IGNORE_CASE)
    private val RESULT_KEY = Regex("^(?:artifact|generated|output|result|media|image|audio|video|file|local|download|screenshot)?_?(?:file|files|path|image|url|saved_to|media_tag)$|^files_(?:created|modified|written)$|^saved_to$", RegexOption.IGNORE_CASE)
    private val IMAGES = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "heic")
    private val FILES = setOf(
        "pdf", "txt", "md", "json", "csv", "tsv", "xls", "xlsx", "doc", "docx", "ppt", "pptx", "hwp", "hwpx", "html", "xml", "yaml", "yml", "epub",
        "zip", "tar", "gz", "7z", "apk", "ics", "srt", "mp3", "wav", "m4a", "ogg", "opus", "flac", "mp4", "mov", "webm", "mkv", "avi",
    )
    /** What a package manager fetched is not anybody's work. */
    private val PACKAGE = Regex("\\.whl(?:$|\\?|\\.)|/(?:\\.cache|node_modules|site-packages)/|/packages/.+\\.(?:tar\\.gz|zip)$", RegexOption.IGNORE_CASE)

    fun find(messages: JSONArray, chat: ChatRow): List<Artifact> {
        val found = LinkedHashMap<String, Artifact>()
        for (index in 0 until messages.length()) {
            val row = messages.optJSONObject(index) ?: continue
            val at = AssistantClock.normalize(row.opt("timestamp")) ?: ((chat.lastActiveAt ?: 0.0) * 1000).toLong()
            val values = when (row.opt("role")) {
                "assistant" -> inText(text(row), made = false)
                "tool" -> inTool((row.opt("tool_name") as? String ?: row.opt("name") as? String).orEmpty(), text(row))
                else -> emptyList()
            }
            values.forEach { value ->
                val kind = kind(value) ?: return@forEach
                // The newest mention stands for the thing: a file written twice is the later one.
                found.remove(value)
                found[value] = Artifact(kind, value, name(value), chat.id, chat.title, chat.profile, at)
            }
        }
        return found.values.toList()
    }

    private fun text(row: JSONObject): String = (row.opt("content") as? String)?.takeIf { it.isNotBlank() } ?: (row.opt("text") as? String).orEmpty()

    /** What [text] hands over. [made] says that every path in it was made. */
    fun inText(text: String, made: Boolean): List<String> {
        if ('/' !in text && "MEDIA:" !in text) return emptyList()
        val values = mutableListOf<String>()
        val taken = mutableListOf<IntRange>()
        fun free(range: IntRange) = taken.none { it.first <= range.last && range.first <= it.last }
        MEDIA.findAll(text).forEach { match ->
            taken += match.range
            values += bare(match.groupValues[1])
        }
        MARKDOWN.findAll(text).filter { free(it.range) }.forEach { match ->
            val target = match.groupValues[3]
            val handed = target.startsWith("#media:")
            val value = if (handed) runCatching { java.net.URLDecoder.decode(target.removePrefix("#media:").replace("+", "%2B"), "UTF-8") }.getOrDefault("") else target
            if (handed || match.groupValues[1].isNotEmpty() || isWeb(value) || made || saidMade(text, match.range.first)) {
                taken += match.range
                values += value
            }
        }
        WEB.findAll(text).filter { free(it.range) }.forEach { match ->
            taken += match.range
            values += match.value.trimEnd('.', ',', ';', ':', '!', '?')
        }
        PATH.findAll(text).filter { free(it.range) }.forEach { match -> if (made || saidMade(text, match.range.first)) values += match.groupValues[1] }
        return values.map(::bare).filter { it.isNotEmpty() && !PACKAGE.containsMatchIn(it) }.distinct()
    }

    /** What a tool's answer says it made: the fields that name a result, or its whole text when making things is what it does. */
    fun inTool(tool: String, answer: String): List<String> {
        val maker = MAKER.containsMatchIn(tool)
        if (!maker && tool != "terminal" && tool != "browser_vision") return emptyList()
        val parsed = if (answer.trimStart().startsWith("{") || answer.trimStart().startsWith("[")) runCatching { JSONTokener(answer).nextValue() }.getOrNull() else null
        // Pages a tool only looked up are not results; what it wrote is.
        if (parsed == null) return inText(answer, made = maker).filterNot { maker && isWeb(it) && kind(it) == ArtifactKind.LINK }
        val values = mutableListOf<String>()
        fun walk(value: Any?, key: String) {
            when (value) {
                is JSONObject -> value.keys().forEach { walk(value.opt(it), it) }
                is JSONArray -> for (index in 0 until value.length()) walk(value.opt(index), key)
                is String -> when {
                    tool == "terminal" -> if (key == "output" || key == "stdout") values += inText(value, made = false)
                    "MEDIA:" in value -> values += inText(value, made = maker)
                    RESULT_KEY.matches(key) && '\n' !in value -> values += bare(value)
                }
            }
        }
        walk(parsed, "")
        return values.filter { it.isNotEmpty() && !PACKAGE.containsMatchIn(it) && (kind(it) != ArtifactKind.LINK) }.distinct()
    }

    private fun saidMade(text: String, at: Int): Boolean = MADE.containsMatchIn(text.substring(text.lastIndexOf('\n', (at - 1).coerceAtLeast(0)).let { if (at == 0) 0 else it + 1 }, at)) ||
        // Korean says it after the path: "/x/a.pdf에 저장했어요".
        text.substring(at, text.indexOf('\n', at).let { if (it < 0) text.length else it }).take(160).let { rest -> MADE_AFTER.containsMatchIn(rest) }

    private val MADE_AFTER = Regex("(?:저장|만들|생성|작성|내보)[가-힣]*")

    private fun bare(value: String): String = value.trim().trim('"', '\'', '`', '<', '>').trimEnd(',', ';', '*').let { if (it.startsWith("file://")) runCatching { java.net.URI(it).path }.getOrNull() ?: it.removePrefix("file://") else it }

    fun isWeb(value: String): Boolean = value.startsWith("https://", true) || value.startsWith("http://", true)

    /** What [value] is, or null when it is nothing to show: a path without a known ending, or no path at all. */
    fun kind(value: String): ArtifactKind? {
        if (value.length > MAX_LENGTH || value.startsWith("data:")) return null
        val ending = value.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase()
        if (isWeb(value)) {
            val host = runCatching { java.net.URI(value).host }.getOrNull() ?: return null
            // An address of the Hermes machine itself opens nothing on the phone.
            if (host == "localhost" || host.startsWith("127.") || host == "0.0.0.0" || host == "[::1]") return null
            return if (ending in IMAGES) ArtifactKind.IMAGE else ArtifactKind.LINK
        }
        if (!value.startsWith("/") && !value.startsWith("~/")) return null
        return when (ending) { in IMAGES -> ArtifactKind.IMAGE; in FILES -> ArtifactKind.FILE; else -> null }
    }

    fun name(value: String): String {
        if (!isWeb(value)) return value.trimEnd('/').substringAfterLast('/')
        val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return value
        val last = uri.path.orEmpty().trimEnd('/').substringAfterLast('/')
        return last.ifEmpty { uri.host.orEmpty().removePrefix("www.") }
    }

    private const val MAX_LENGTH = 2_000
}

internal data class ArtifactsView(
    val rows: List<Artifact> = emptyList(),
    val loading: Boolean = false,
    /** Chats read so far, of how many, while they are read for the first time. */
    val seen: Int = 0,
    val total: Int = 0,
    val failed: Boolean = false,
    val notice: String? = null,
)

/**
 * Gathers the artifacts of the recent chats, one chat after another, and keeps them on the phone: a chat is only
 * read again when something was written in it since. It reads while its page is on screen and stops when it is
 * left. Main thread only; files and parsing are on [worker].
 */
internal class ArtifactsController(
    private val http: (method: String, path: String, body: JSONObject?, done: (HttpAnswer) -> Unit) -> Unit,
    /** Where they are kept: another file for another server. */
    private val place: () -> File,
    private val worker: Executor,
    private val main: Executor,
) {
    /** What was found in one chat, and when the chat was last written in at that time. */
    private data class Kept(val at: Double, val rows: List<Artifact>)

    /** What one chat had; not [whole] when a page of it could not be read. */
    private class Found(val rows: List<Artifact>, val whole: Boolean)

    private val _view = MutableStateFlow(ArtifactsView())
    val view: StateFlow<ArtifactsView> = _view
    private var kept: MutableMap<String, Kept>? = null
    private var file: File = place()
    private var run = 0

    /** Reads what is new in the latest of [chats], or in those of one bot. */
    fun refresh(chats: List<ChatRow>, only: String? = null) {
        val mine = ++run
        place().let { now -> if (now != file) { file = now; kept = null; _view.value = ArtifactsView() } }
        val readable = chats.filter { it.kind == ChatKind.CHAT || it.kind == ChatKind.BOT || it.kind == ChatKind.MESSAGING }
        val wanted = readable.filter { only == null || it.profile == only }.sortedByDescending { it.lastActiveAt ?: 0.0 }.distinctBy { key(it) }.take(CHATS)
        _view.value = _view.value.copy(loading = true, failed = false, seen = 0, total = 0)
        loaded {
            if (mine != run) return@loaded
            val known = kept!!
            // Only chats the list still has are kept, so the file does not grow for ever.
            if (readable.isNotEmpty()) known.keys.retainAll(readable.map(::key).toSet())
            show()
            val stale = wanted.filter { (known[key(it)]?.at ?: -1.0) < (it.lastActiveAt ?: 0.0) }
            _view.value = _view.value.copy(total = stale.size)
            next(mine, stale, 0, failures = 0)
        }
    }

    /** The page was left: what is not read yet waits for the next time. */
    fun stop() {
        run++
        _view.value = _view.value.copy(loading = false)
    }

    fun say(notice: String?) {
        _view.value = _view.value.copy(notice = notice)
    }

    private fun next(mine: Int, stale: List<ChatRow>, index: Int, failures: Int) {
        if (mine != run) return
        val chat = stale.getOrNull(index)
        if (chat == null) {
            _view.value = _view.value.copy(loading = false, failed = failures > 0 && failures == stale.size)
            if (index > failures) save()
            return
        }
        read(mine, chat, emptyList(), null, 0) { found ->
            // Of a chat read in part everything found is shown, with what was known before, and it is read again next time.
            if (found != null) kept!![key(chat)] = if (found.whole) Kept(chat.lastActiveAt ?: 0.0, found.rows)
                else Kept(-1.0, (found.rows + kept!![key(chat)]?.rows.orEmpty()).distinctBy { it.value })
            _view.value = _view.value.copy(seen = index + 1)
            if (found != null) show()
            next(mine, stale, index + 1, if (found == null) failures + 1 else failures)
        }
    }

    /** One chat, newest page first, a few pages at most. */
    private fun read(mine: Int, chat: ChatRow, found: List<Artifact>, before: String?, page: Int, done: (Found?) -> Unit) {
        val path = "/api/sessions/${HermesAdminProtocol.encPath(chat.id)}/messages?limit=$PAGE&order=latest&include_compacted=true&inline_images=false&tool_preview_chars=6000" +
            chat.profile?.let { "&profile=" + enc(it) }.orEmpty() + before?.let { "&before_cursor=" + enc(it) }.orEmpty()
        http("GET", path, null) { answer ->
            if (mine != run) return@http
            val reply = answer.body as? JSONObject
            val messages = reply?.optJSONArray("messages") ?: return@http done(if (page > 0) Found(found, whole = false) else null)
            worker.execute {
                val rows = ArtifactFinder.find(messages, chat)
                main.execute {
                    if (mine != run) return@execute
                    // Newer pages were read first; what they have wins.
                    val all = (found + rows).distinctBy { it.value }
                    val more = reply.optJSONObject("pagination")?.takeIf { it.opt("has_more") == true }?.opt("next_cursor") as? String
                    if (more != null && page + 1 < PAGES) read(mine, chat, all, more, page + 1, done) else done(Found(all, whole = true))
                }
            }
        }
    }

    /** Everything kept, newest first; a file two chats name is shown once. */
    private fun show() {
        val rows = kept.orEmpty().values.flatMap { it.rows }.sortedByDescending { it.at }.distinctBy { it.profile to it.value }
        _view.value = _view.value.copy(rows = rows)
    }

    private fun loaded(then: () -> Unit) {
        if (kept != null) return then()
        worker.execute {
            val from = file
            val read = runCatching { parse(from.readText()) }.getOrDefault(emptyMap())
            main.execute {
                if (from != file) return@execute
                if (kept == null) kept = read.toMutableMap()
                then()
            }
        }
    }

    private fun save() {
        val now = kept?.toMap() ?: return
        val to = file
        worker.execute {
            runCatching {
                to.parentFile?.mkdirs()
                // Written beside and moved over, so a cut-off write does not leave half a file.
                val fresh = File(to.path + ".new")
                fresh.writeText(write(now))
                if (!fresh.renameTo(to)) fresh.delete()
            }
        }
    }

    private fun write(chats: Map<String, Kept>): String = JSONObject().put("v", FORMAT).put("chats", JSONArray(chats.map { (key, kept) ->
        JSONObject().put("key", key).put("at", kept.at).put("rows", JSONArray(kept.rows.map {
            JSONObject().put("k", it.kind.name).put("v", it.value).put("c", it.chat).put("t", it.chatTitle).put("p", it.profile).put("a", it.at)
        }))
    })).toString()

    private fun parse(stored: String): Map<String, Kept> {
        val root = JSONObject(stored)
        // Found by other rules: read again.
        if (root.optInt("v") != FORMAT) return emptyMap()
        val chats = root.getJSONArray("chats")
        return (0 until chats.length()).associate { index ->
            val chat = chats.getJSONObject(index)
            val rows = chat.getJSONArray("rows")
            chat.getString("key") to Kept(chat.getDouble("at"), (0 until rows.length()).map { at ->
                val row = rows.getJSONObject(at)
                val value = row.getString("v")
                Artifact(ArtifactKind.valueOf(row.getString("k")), value, ArtifactFinder.name(value), row.getString("c"), row.opt("t") as? String, row.opt("p") as? String, row.getLong("a"))
            })
        }
    }

    private fun key(chat: ChatRow) = "${chat.profile.orEmpty()}/${chat.id}"

    private fun enc(value: String) = java.net.URLEncoder.encode(value, "UTF-8")

    private companion object {
        const val FORMAT = 1
        /** As many chats as Hermes Desktop looks through. */
        const val CHATS = 30
        const val PAGE = 300
        const val PAGES = 4
    }
}
