package com.hermeswebui.android.assistant

import com.hermeswebui.android.webapp.HttpAnswer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Where a card stands. The order is the board's. */
enum class KanbanColumn(val key: String) {
    TRIAGE("triage"), TODO("todo"), SCHEDULED("scheduled"), READY("ready"), RUNNING("running"), BLOCKED("blocked"), REVIEW("review"), DONE("done");

    /** Where a person may move a card from here (hermes-agent `kanban_workflow.DEFAULT_WORKFLOW`). Only the server starts one. */
    val moves: List<KanbanColumn>
        get() = when (this) {
            TRIAGE -> listOf(TODO, READY)
            TODO -> listOf(TRIAGE, SCHEDULED, READY)
            SCHEDULED -> listOf(TRIAGE, TODO, READY)
            READY -> listOf(TRIAGE, TODO, SCHEDULED, BLOCKED, REVIEW, DONE)
            RUNNING -> listOf(TRIAGE, TODO, SCHEDULED, READY, BLOCKED, REVIEW, DONE)
            BLOCKED -> listOf(TRIAGE, TODO, SCHEDULED, READY, DONE)
            REVIEW -> listOf(TRIAGE, READY, DONE)
            DONE -> listOf(TRIAGE, TODO, READY)
        }

    companion object {
        fun of(key: String?): KanbanColumn? = entries.firstOrNull { it.key == key }
    }
}

internal data class KanbanCard(
    val id: String,
    val title: String,
    val column: KanbanColumn,
    /** The profile of the bot that has it; null for nobody. */
    val assignee: String?,
    val text: String? = null,
    val priority: Int = 0,
    val comments: Int = 0,
    /** Cards that belong under it: how many are done, of how many. */
    val done: Int = 0,
    val parts: Int = 0,
    val warnings: Int = 0,
    /** Unix seconds: when the run under way began. */
    val runningSince: Long? = null,
)

internal data class KanbanBoard(val slug: String, val name: String, val total: Int)

internal data class KanbanNote(val author: String, val text: String, val at: Long)

internal data class KanbanRun(val profile: String?, val state: String, val summary: String?, val error: String?, val from: Long, val to: Long?)

/** A card opened: everything about it. */
internal data class KanbanDetail(
    val card: KanbanCard,
    val body: String,
    val result: String?,
    val createdAt: Long?,
    val notes: List<KanbanNote>,
    val runs: List<KanbanRun>,
    val linked: List<Pair<String, KanbanColumn?>>,
)

internal data class KanbanView(
    val boards: List<KanbanBoard> = emptyList(),
    /** The board shown; null until the server named its own. */
    val board: String? = null,
    val cards: List<KanbanCard> = emptyList(),
    val assignees: List<String> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    /** The server has no boards: its kanban plugin is off, or it is an older one. */
    val missing: Boolean = false,
    val read: Boolean = false,
    /** The card open over the board, by id, and what was read of it. */
    val opened: String? = null,
    val detail: KanbanDetail? = null,
    val detailFailed: Boolean = false,
    /** Cards being changed, by id; [NEW] while one is being made. */
    val saving: Set<String> = emptySet(),
    val notice: String? = null,
) {
    companion object {
        const val NEW = ""
    }
}

/** The kanban plugin's answers (`/api/plugins/kanban`). Pure parsing; no Android. */
internal object KanbanProtocol {
    const val ROOT = "/api/plugins/kanban"

    fun boards(reply: Any?): Pair<List<KanbanBoard>, String?>? {
        val answer = reply as? JSONObject ?: return null
        val boards = rows(answer.optJSONArray("boards")) { row ->
            val slug = text(row, "slug") ?: return@rows null
            if (row.opt("archived") == true) null else KanbanBoard(slug, text(row, "name") ?: slug, int(row, "total"))
        } ?: return null
        return boards.distinctBy { it.slug } to text(answer, "current")
    }

    /** The cards of a board, in the order the server gives each column. */
    fun cards(reply: Any?): List<KanbanCard>? = rows((reply as? JSONObject)?.optJSONArray("columns")) { column ->
        val at = KanbanColumn.of(text(column, "name"))
        rows(column.optJSONArray("tasks")) { card(it, at) }
    }?.flatten()?.distinctBy { it.id }

    fun assignees(reply: Any?): List<String> = (reply as? JSONObject)?.optJSONArray("assignees")
        ?.let { list -> (0 until list.length()).mapNotNull { (list.opt(it) as? String)?.takeIf(String::isNotBlank) } }.orEmpty().distinct()

    private fun card(row: JSONObject, at: KanbanColumn?): KanbanCard? {
        val id = text(row, "id") ?: return null
        // A column this app does not know is shown where the server puts such cards too.
        val column = KanbanColumn.of(text(row, "status")) ?: at ?: KanbanColumn.TODO
        val progress = row.optJSONObject("progress")
        return KanbanCard(
            id, text(row, "title") ?: id, column, text(row, "assignee"), (text(row, "latest_summary") ?: text(row, "body"))?.trim(),
            int(row, "priority"), int(row, "comment_count"), progress?.let { int(it, "done") } ?: 0, progress?.let { int(it, "total") } ?: 0,
            row.optJSONObject("warnings")?.let { int(it, "count") } ?: 0,
            (row.opt("current_run_started_at") as? Number)?.toLong()?.takeIf { it > 0 && column == KanbanColumn.RUNNING },
        )
    }

    fun detail(reply: Any?): KanbanDetail? {
        val answer = reply as? JSONObject ?: return null
        val task = answer.optJSONObject("task") ?: return null
        val card = card(task, null) ?: return null
        val notes = rows(answer.optJSONArray("comments")) { row -> text(row, "body")?.let { KanbanNote(text(row, "author").orEmpty(), it.trim(), long(row, "created_at") ?: 0) } }.orEmpty()
        val runs = rows(answer.optJSONArray("runs")) { row ->
            KanbanRun(text(row, "profile"), text(row, "outcome") ?: text(row, "status").orEmpty(), text(row, "summary"), text(row, "error"), long(row, "started_at") ?: 0, long(row, "ended_at"))
        }.orEmpty()
        val linked = rows(answer.optJSONArray("link_tasks")) { row -> text(row, "title")?.let { it to KanbanColumn.of(text(row, "status")) } }.orEmpty()
        return KanbanDetail(card.copy(comments = notes.size), text(task, "body").orEmpty(), text(task, "result"), long(task, "created_at"), notes, runs.sortedByDescending { it.from }, linked)
    }

    private fun <T : Any> rows(list: JSONArray?, read: (JSONObject) -> T?): List<T>? =
        list?.let { (0 until it.length()).mapNotNull { index -> it.optJSONObject(index)?.let(read) } }

    private fun text(obj: JSONObject, name: String): String? = (obj.opt(name) as? String)?.takeIf { it.isNotBlank() }

    private fun int(obj: JSONObject, name: String): Int = (obj.opt(name) as? Number)?.toInt() ?: 0

    private fun long(obj: JSONObject, name: String): Long? = (obj.opt(name) as? Number)?.toLong()?.takeIf { it > 0 }
}

/**
 * The server's kanban boards. Every call names its board, so what is looked at here never changes the board the
 * server itself works on. An answer for a board or a card that is no longer shown is dropped. Main thread only.
 */
internal class KanbanController(
    private val http: (method: String, path: String, body: JSONObject?, done: (HttpAnswer) -> Unit) -> Unit,
    /** The board this phone showed last. */
    private var kept: String? = null,
    private val keep: (String) -> Unit = {},
) {
    private val _view = MutableStateFlow(KanbanView())
    val view: StateFlow<KanbanView> = _view
    private var reads = 0
    private var details = 0
    /** A board read is on its way; the next one waits for it rather than pile up. */
    private var reading = false

    /** Reads the boards, then the one shown. */
    fun open() {
        if (_view.value.board != null) refresh()
        http("GET", "${KanbanProtocol.ROOT}/boards", null) { answer ->
            val (boards, current) = KanbanProtocol.boards(answer.body) ?: return@http update {
                it.copy(missing = answer.code == 404, failed = answer.code != 404 && !it.read, loading = false)
            }
            update { it.copy(boards = boards, missing = false) }
            val wanted = _view.value.board ?: kept
            val shown = boards.firstOrNull { it.slug == wanted } ?: boards.firstOrNull { it.slug == current } ?: boards.firstOrNull()
                // A server can have none yet; that is an answer too.
                ?: return@http update { it.copy(loading = false, read = true) }
            if (shown.slug != _view.value.board) show(shown.slug)
        }
        if (_view.value.board == null) update { it.copy(loading = true, failed = false) }
    }

    fun show(slug: String) {
        if (slug == _view.value.board) return
        kept = slug
        keep(slug)
        update { it.copy(board = slug, cards = emptyList(), read = false, opened = null, detail = null) }
        reading = false
        refresh()
    }

    /** Reads the board again; [quietly] for the regular look while it is on screen, which says nothing when it fails. */
    fun refresh(quietly: Boolean = false) {
        val board = _view.value.board ?: return if (quietly) Unit else open()
        if (reading && quietly) return
        reading = true
        val read = ++reads
        if (!quietly) update { it.copy(loading = true, failed = false) }
        http("GET", "${KanbanProtocol.ROOT}/board?cards=compact&board=${enc(board)}", null) { answer ->
            if (read != reads) return@http
            reading = false
            val cards = KanbanProtocol.cards(answer.body)
            update { now ->
                when {
                    cards != null -> now.copy(
                        // A card being changed keeps where the user put it until the server answered.
                        cards = cards.map { card -> if (card.id in now.saving) now.cards.firstOrNull { it.id == card.id } ?: card else card },
                        assignees = KanbanProtocol.assignees(answer.body), loading = false, failed = false, read = true, missing = false,
                    )
                    quietly -> now
                    else -> now.copy(loading = false, failed = true)
                }
            }
        }
    }

    fun openCard(id: String) {
        update { it.copy(opened = id, detail = it.detail?.takeIf { detail -> detail.card.id == id }, detailFailed = false) }
        readCard()
    }

    fun closeCard() = update { it.copy(opened = null, detail = null, detailFailed = false) }

    fun readCard() {
        val id = _view.value.opened ?: return
        val read = ++details
        http("GET", task(id), null) { answer ->
            if (read != details || _view.value.opened != id) return@http
            val detail = KanbanProtocol.detail(answer.body)
            if (detail == null && answer.code == 404) {
                closeCard()
                update { it.copy(notice = "카드가 없어졌어요") }
                refresh(quietly = true)
            } else update { it.copy(detail = detail ?: it.detail, detailFailed = detail == null) }
        }
    }

    fun add(title: String, body: String, assignee: String?, column: KanbanColumn, made: () -> Unit) {
        val name = title.trim().ifEmpty { return }
        val board = _view.value.board ?: return
        val call = JSONObject().put("title", name).put("priority", 0)
            // The same card twice, after an answer that got lost, is the same card.
            .put("idempotency_key", java.util.UUID.randomUUID().toString())
        if (body.isNotBlank()) call.put("body", body.trim())
        if (assignee != null) call.put("assignee", assignee)
        if (column == KanbanColumn.TRIAGE) call.put("triage", true)
        change(KanbanView.NEW, "POST", "${KanbanProtocol.ROOT}/tasks?board=${enc(board)}", call, "카드를 만들지 못했어요") {
            made()
            update { it.copy(notice = "카드를 만들었어요") }
            nudge()
        }
    }

    /** Moves [card]. [note] says how it was finished or what it waits for; the server takes no finished card without one. */
    fun move(card: KanbanCard, to: KanbanColumn, note: String = "") {
        if (to !in card.column.moves || card.id in _view.value.saving) return
        show(card.id) { it.copy(column = to) }
        val call = JSONObject().put("status", to.key)
        when (to) {
            KanbanColumn.DONE, KanbanColumn.REVIEW -> call.put("summary", note.trim().ifEmpty { "앱에서 직접 옮겼어요" })
            KanbanColumn.BLOCKED, KanbanColumn.SCHEDULED -> if (note.isNotBlank()) call.put("block_reason", note.trim())
            else -> Unit
        }
        change(card.id, "PATCH", task(card.id), call, "옮기지 못했어요. 먼저 끝나야 하는 카드가 있을 수 있어요", back = card) { nudge() }
    }

    /** Gives [card] to a bot, or to nobody. One that is being worked on is taken from its bot first. */
    fun assign(card: KanbanCard, profile: String?) {
        if (profile == card.assignee || card.id in _view.value.saving) return
        show(card.id) { it.copy(assignee = profile) }
        val call = JSONObject().put("profile", profile.orEmpty()).put("reclaim_first", card.column == KanbanColumn.RUNNING)
        change(card.id, "POST", task(card.id, "/reassign"), call, "담당을 바꾸지 못했어요", back = card) { nudge() }
    }

    fun write(card: KanbanCard, title: String, body: String) {
        val name = title.trim().ifEmpty { return }
        change(card.id, "PATCH", task(card.id), JSONObject().put("title", name).put("body", body.trim()), "카드를 고치지 못했어요") {}
    }

    fun setPriority(card: KanbanCard, priority: Int) {
        if (card.id in _view.value.saving) return
        show(card.id) { it.copy(priority = priority) }
        change(card.id, "PATCH", task(card.id), JSONObject().put("priority", priority), "순위를 바꾸지 못했어요", back = card) {}
    }

    /** [sent] runs only when the server has it, so the words stay in the field otherwise. */
    fun comment(card: KanbanCard, text: String, sent: () -> Unit) {
        val words = text.trim().ifEmpty { return }
        change(card.id, "POST", task(card.id, "/comments"), JSONObject().put("body", words), "댓글을 남기지 못했어요") { sent() }
    }

    fun delete(card: KanbanCard) {
        change(card.id, "DELETE", task(card.id), null, "카드를 지우지 못했어요") {
            if (_view.value.opened == card.id) closeCard()
            update { now -> now.copy(cards = now.cards.filterNot { it.id == card.id }, notice = "카드를 지웠어요") }
        }
    }

    fun noticeShown() = update { it.copy(notice = null) }

    /** One change on its way; [back] is the card as it was, to show again when the server does not take it. */
    private fun change(id: String, method: String, path: String, body: JSONObject?, refused: String, back: KanbanCard? = null, done: () -> Unit) {
        if (id in _view.value.saving) return
        val board = _view.value.board
        update { it.copy(saving = it.saving + id) }
        http(method, path, body) { answer ->
            if (_view.value.board != board) return@http update { it.copy(saving = it.saving - id) }
            update { it.copy(saving = it.saving - id) }
            if (answer.ok) done() else {
                if (back != null) show(id) { back }
                update { it.copy(notice = if (answer.code == 404) "카드가 없어졌어요" else refused) }
            }
            refresh(quietly = true)
            if (_view.value.opened == id) readCard()
        }
    }

    /** The server looks for work once a minute; after a change it looks now, as when a card is moved in Desktop. */
    private fun nudge() {
        val board = _view.value.board ?: return
        http("POST", "${KanbanProtocol.ROOT}/dispatch?board=${enc(board)}", null) { }
    }

    private fun show(id: String, change: (KanbanCard) -> KanbanCard) = update { now ->
        now.copy(
            cards = now.cards.map { if (it.id == id) change(it) else it },
            detail = now.detail?.let { if (it.card.id == id) it.copy(card = change(it.card)) else it },
        )
    }

    private fun task(id: String, then: String = "") = "${KanbanProtocol.ROOT}/tasks/${HermesAdminProtocol.encPath(id)}$then?board=${enc(_view.value.board.orEmpty())}"

    private fun enc(value: String) = java.net.URLEncoder.encode(value, "UTF-8")

    private inline fun update(change: (KanbanView) -> KanbanView) {
        _view.value = change(_view.value)
    }
}
