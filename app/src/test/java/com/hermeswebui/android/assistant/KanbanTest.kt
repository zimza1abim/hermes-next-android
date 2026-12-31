package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.webapp.HttpAnswer
import org.json.JSONObject
import org.junit.Test

class KanbanTest {
    private class Http(val method: String, val path: String, val body: JSONObject?, val done: (HttpAnswer) -> Unit) {
        fun ok(json: String) = done(HttpAnswer(200, JSONObject(json)))
        fun refused(code: Int) = done(HttpAnswer(code, null))
    }

    private val calls = mutableListOf<Http>()
    private var kept: String? = null
    private val kanban = KanbanController({ method, path, body, done -> calls += Http(method, path, body, done) }, null) { kept = it }
    private val view get() = kanban.view.value

    private fun board(vararg cards: String) = """{"columns":[{"name":"triage","tasks":[]},{"name":"ready","tasks":[${cards.joinToString(",")}]}],"assignees":["nova","default"],"now":1}"""
    private val card = """{"id":"t 1","title":"가격표","status":"ready","assignee":"nova","priority":3,"comment_count":2,"progress":{"done":1,"total":3},"latest_summary":"초안 끝"}"""

    private fun opened() {
        kanban.open()
        calls.single().ok("""{"boards":[{"slug":"default","name":"Default","total":1},{"slug":"shop","name":"가게","total":4},{"slug":"old","archived":true}],"current":"shop"}""")
        calls.last().ok(board(card))
        calls.clear()
    }

    @Test
    fun `the server's own board is shown first, and every call names the board`() {
        opened()
        assertThat(view.board).isEqualTo("shop")
        assertThat(kept).isEqualTo("shop")
        assertThat(view.boards.map { it.slug }).containsExactly("default", "shop").inOrder()
        assertThat(view.cards).containsExactly(KanbanCard("t 1", "가격표", KanbanColumn.READY, "nova", "초안 끝", 3, 2, 1, 3))
        assertThat(view.assignees).containsExactly("nova", "default").inOrder()
        kanban.show("default")
        assertThat(view.cards).isEmpty()
        assertThat(calls.single().path).isEqualTo("/api/plugins/kanban/board?cards=compact&board=default")
    }

    @Test
    fun `a server without boards says so, one that is not there can be asked again`() {
        kanban.open()
        calls.single().refused(404)
        assertThat(view.missing).isTrue()
        calls.clear()
        kanban.open()
        calls.single().refused(0)
        assertThat(view.missing).isFalse()
        assertThat(view.failed).isTrue()
        assertThat(view.loading).isFalse()
        calls.clear()
        kanban.refresh()
        assertThat(calls.single().path).endsWith("/boards")
    }

    @Test
    fun `a card moves at once and goes back when the server does not take it`() {
        opened()
        val first = view.cards.single()
        kanban.move(first, KanbanColumn.RUNNING)
        assertThat(calls).isEmpty()
        kanban.move(first, KanbanColumn.BLOCKED, " 답을 기다림 ")
        val move = calls.single()
        assertThat(move.method + " " + move.path).isEqualTo("PATCH /api/plugins/kanban/tasks/t%201?board=shop")
        assertThat(move.body.toString()).isEqualTo(JSONObject("""{"status":"blocked","block_reason":"답을 기다림"}""").toString())
        assertThat(view.cards.single().column).isEqualTo(KanbanColumn.BLOCKED)
        // The board read while the move is on its way still has it where it was.
        kanban.refresh(quietly = true)
        calls.last().ok(board(card))
        assertThat(view.cards.single().column).isEqualTo(KanbanColumn.BLOCKED)
        move.refused(409)
        assertThat(view.cards.single().column).isEqualTo(KanbanColumn.READY)
        assertThat(view.notice).contains("옮기지 못했어요")
        assertThat(calls.none { "/dispatch" in it.path }).isTrue()
    }

    @Test
    fun `a card is never finished without a word on how, which the server refuses`() {
        opened()
        kanban.move(view.cards.single(), KanbanColumn.DONE)
        assertThat(calls.single().body!!.getString("summary")).isNotEmpty()
        calls.single().ok("{}")
        assertThat(calls.map { it.path }).contains("/api/plugins/kanban/dispatch?board=shop")
    }

    @Test
    fun `what comes for a board that was left is dropped`() {
        opened()
        val first = view.cards.single()
        kanban.move(first, KanbanColumn.TODO)
        val move = calls.single()
        kanban.refresh()
        val read = calls.last()
        kanban.show("default")
        calls.last().ok(board())
        read.ok(board(card))
        move.refused(500)
        assertThat(view.board).isEqualTo("default")
        assertThat(view.cards).isEmpty()
        assertThat(view.saving).isEmpty()
        assertThat(view.notice).isNull()
    }

    @Test
    fun `an open card is read whole, and closes when it is gone`() {
        opened()
        kanban.openCard("t 1")
        calls.single().ok("""{"task":{"id":"t 1","title":"가격표","status":"running","body":"경쟁사","result":null,"current_run_started_at":50},"comments":[{"author":"me","body":"봤어요","created_at":7}],
            "runs":[{"profile":"nova","status":"reclaimed","outcome":"crashed","error":"boom","started_at":5},{"profile":"nova","status":"running","started_at":9}],"link_tasks":[{"title":"먼저","status":"done"},{"title":"새 단계","status":"cooking"}]}""")
        val detail = view.detail!!
        assertThat(detail.card.runningSince).isEqualTo(50)
        assertThat(detail.notes).containsExactly(KanbanNote("me", "봤어요", 7))
        assertThat(detail.runs.map { it.state }).containsExactly("running", "crashed").inOrder()
        assertThat(detail.linked).containsExactly("먼저" to KanbanColumn.DONE, "새 단계" to null).inOrder()
        kanban.readCard()
        // Unreachable for a moment is not gone.
        calls.last().refused(0)
        assertThat(view.detail).isEqualTo(detail)
        kanban.readCard()
        calls.last().refused(404)
        assertThat(view.opened).isNull()
        assertThat(view.notice).isEqualTo("카드가 없어졌어요")
    }

    @Test
    fun `a comment that did not arrive stays in the field`() {
        opened()
        var sent = 0
        kanban.comment(view.cards.single(), "  ") { sent++ }
        assertThat(calls).isEmpty()
        kanban.comment(view.cards.single(), "봤어요") { sent++ }
        calls.single().refused(0)
        assertThat(sent).isEqualTo(0)
        calls.clear()
        kanban.comment(view.cards.single(), "봤어요") { sent++ }
        calls.single().ok("{}")
        assertThat(sent).isEqualTo(1)
    }

    @Test
    fun `a card being worked on is taken from its bot before another gets it`() {
        opened()
        kanban.assign(view.cards.single().copy(column = KanbanColumn.RUNNING), null)
        assertThat(calls.single().body.toString()).isEqualTo(JSONObject("""{"profile":"","reclaim_first":true}""").toString())
    }

    @Test
    fun `a board opens where something happens`() {
        fun at(vararg columns: KanbanColumn) = kanbanFirstColumn(columns.mapIndexed { index, column -> KanbanCard("$index", "x", column, null) })
        assertThat(at(KanbanColumn.DONE, KanbanColumn.TODO, KanbanColumn.RUNNING)).isEqualTo(KanbanColumn.RUNNING)
        assertThat(at(KanbanColumn.DONE)).isEqualTo(KanbanColumn.DONE)
        assertThat(at()).isEqualTo(KanbanColumn.TODO)
        assertThat(KanbanColumn.entries.none { KanbanColumn.RUNNING in it.moves || it in it.moves }).isTrue()
    }

    @Test
    fun `a server that has no board yet is not waited for`() {
        kanban.open()
        calls.single().ok("""{"boards":[],"current":null}""")
        assertThat(view.loading).isFalse()
        assertThat(view.cards).isEmpty()
    }

    @Test
    fun `while one change is on its way another neither goes out nor shows`() {
        opened()
        val first = view.cards.single()
        kanban.setPriority(first, 5)
        kanban.assign(first, "atlas")
        kanban.move(first, KanbanColumn.BLOCKED)
        assertThat(calls).hasSize(1)
        view.cards.single().let { assertThat(Triple(it.priority, it.assignee, it.column)).isEqualTo(Triple(5, "nova", KanbanColumn.READY)) }
    }
}
