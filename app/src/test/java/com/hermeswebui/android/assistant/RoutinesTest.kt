package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class RoutinesTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private fun job(id: String, next: String? = null, expr: String? = null, schedule: String? = expr, paused: Boolean = false, done: Boolean = false, task: String? = null, name: String = id) =
        CronJob(id, name, schedule, next, null, paused, "nova", scheduleExpr = expr, task = task, done = done, deliver = "inbox")

    @Test
    fun `what the picker can show is read and written back as it was`() {
        mapOf(
            "0 7 * * *" to RoutineTime(Rhythm.DAILY, 7, 0),
            "30 18 * * 1-5" to RoutineTime(Rhythm.WEEKDAYS, 18, 30),
            "0 9 * * 1,3" to RoutineTime(Rhythm.WEEKLY, 9, 0, setOf(1, 3)),
            "5 0 * * 0" to RoutineTime(Rhythm.WEEKLY, 0, 5, setOf(7)),
        ).forEach { (expression, time) ->
            assertWithMessage(expression).that(RoutineTime.of(expression)).isEqualTo(time)
            assertThat(time.expression()).isEqualTo(expression)
        }
        // Other ways to say the same.
        assertThat(RoutineTime.of("0 9 * * MON-FRI").rhythm).isEqualTo(Rhythm.WEEKDAYS)
        assertThat(RoutineTime.of("0 9 * * 7").days).containsExactly(7)
        assertThat(RoutineTime.of("0 9 * * 0-6").rhythm).isEqualTo(Rhythm.DAILY)
    }

    @Test
    fun `what the picker cannot show stays word for word`() {
        listOf("every 30m", "0 9 1 * *", "*/5 * * * *", "0 9,18 * * *", "0 9 * * 1#2", "0 9 * * 5-1", "0 25 * * *", "0 0 9 * * *", "", "2027-02-03T14:00:00+09:00").forEach {
            assertWithMessage(it).that(RoutineTime.of(it)).isEqualTo(RoutineTime(Rhythm.OTHER, other = it))
            assertThat(RoutineTime.of(it).expression()).isEqualTo(it)
        }
        assertThat(RoutineTime.of(null).complete).isFalse()
        assertThat(RoutineTime(Rhythm.WEEKLY).complete).isFalse()
    }

    @Test
    fun `a routine's time is said in plain words`() {
        fun said(expr: String?, schedule: String? = expr) = RoutineWords.of(job("a", expr = expr, schedule = schedule))
        assertThat(said("0 7 * * *")).isEqualTo("매일 오전 7시")
        assertThat(said("30 12 * * 1-5")).isEqualTo("평일 오후 12시 30분")
        assertThat(said("0 0 * * 1,7")).isEqualTo("매주 월·일 오전 12시")
        assertThat(said("0 9 * * 1")).isEqualTo("매주 월요일 오전 9시")
        assertThat(said(null, "every 30m")).isEqualTo("30분마다")
        assertThat(said(null, "every 120m")).isEqualTo("2시간마다")
        assertThat(said("2027-02-03T14:00:00+09:00", "once at 2027-02-03 14:00")).isEqualTo("한 번만 · 2월 3일 오후 2시")
        assertThat(said("0 9 1 * *")).isEqualTo("매달 1일 오전 9시")
        assertThat(said("*/5 * * * *")).isEqualTo("*/5 * * * *")
        assertThat(said(null)).isNull()
    }

    @Test
    fun `routines stand by when their turn is, by the phone's clock`() {
        val now = Instant.parse("2027-01-01T10:00:00Z") // 19:00 in Seoul
        val day = RoutineDay.of(
            listOf(
                job("tomorrow", "2027-01-01T22:00:00+00:00"), job("night", "2027-01-01T23:30:00+09:00"), job("soon", "2027-01-01T11:00:00Z"), job("unknown"),
                job("off", paused = true), job("over", done = true),
            ), now, seoul,
        )
        assertThat(day.today.map { it.id }).containsExactly("soon", "night").inOrder()
        assertThat(day.later.map { it.id }).containsExactly("tomorrow", "unknown").inOrder()
        assertThat(day.resting.map { it.id }).containsExactly("off", "over").inOrder()
        val today = LocalDate.of(2027, 1, 1)
        fun next(text: String) = RoutineWords.next(ZonedDateTime.parse(text), today)
        assertThat(listOf("2027-01-02T07:00:00+09:00", "2027-01-04T09:05:00+09:00", "2027-01-12T09:00:00+09:00").map(::next)).containsExactly("07:00", "월 09:05", "1/12").inOrder()
    }

    @Test
    fun `a new routine says when, where and that its result goes to the inbox`() {
        val body = RoutineProtocol.createBody(RoutineDraft("  날씨를 알려 줘\n짧게  ", RoutineTime(Rhythm.DAILY, 7), "nova"), "Asia/Seoul")
        assertThat(body.toString()).isEqualTo(JSONObject("""{"prompt":"날씨를 알려 줘\n짧게","schedule":"0 7 * * *","deliver":"inbox","name":"날씨를 알려 줘","timezone":"Asia/Seoul"}""").toString())
        // Every two hours is the same everywhere.
        assertThat(RoutineProtocol.createBody(RoutineDraft("a", RoutineTime(Rhythm.OTHER, other = "every 2h"), null), "Asia/Seoul").has("timezone")).isFalse()
        assertThat(RoutineProtocol.createPath("a b")).isEqualTo("/api/cron/jobs?profile=a%20b")
        assertThat(RoutineProtocol.name("가".repeat(60))).hasLength(40)
    }

    @Test
    fun `only what was changed is sent`() {
        val job = job("a", expr = "0 7 * * *", task = "날씨", name = "날씨")
        val same = RoutineDraft("날씨 ", RoutineTime(Rhythm.DAILY, 7), "nova")
        assertThat(RoutineProtocol.changeBody(job, same, "Asia/Seoul")).isNull()
        assertThat(RoutineProtocol.changeBody(job, same.copy(task = "일정"), "Asia/Seoul").toString()).isEqualTo(JSONObject("""{"updates":{"prompt":"일정","name":"일정"}}""").toString())
        // A name somebody gave it stays.
        assertThat(RoutineProtocol.changeBody(job.copy(name = "아침"), same.copy(task = "일정"), "Asia/Seoul").toString()).isEqualTo(JSONObject("""{"updates":{"prompt":"일정"}}""").toString())
        val moved = RoutineProtocol.changeBody(job, same.copy(time = RoutineTime(Rhythm.DAILY, 8)), "Asia/Seoul")!!.getJSONObject("updates")
        assertThat(moved.keys().asSequence().toList()).containsExactly("schedule", "timezone")
    }

    @Test
    fun `a failed and a finished routine are told apart from a paused one`() {
        val jobs = HermesAdminProtocol.cronJobs(JSONArray("""[{"id":"a","last_status":"error","last_error":"no key"},{"id":"b","enabled":false,"state":"completed"},{"id":"c","last_status":"delivery_failed"},{"id":"d","last_status":"ok","last_error":null}]"""))!!
        assertThat(jobs.map { it.failed }).containsExactly(true, false, false, false).inOrder()
        assertThat(jobs[1].done).isTrue()
    }

    @Test
    fun `the inbox joins every bot's results, keeps what it could not read and marks one read at once`() {
        val asked = mutableListOf<Pair<JSONObject, (AssistantFrame.Reply?) -> Unit>>()
        val methods = mutableListOf<String>()
        val inbox = RoutineInbox { method, params, done -> methods += method; asked += params to done }
        fun item(id: String, at: Int) = """{"session_id":"$id","job_id":"j","job_name":"아침","delivered_at":$at,"preview":"맑음","unread":true,"running":false}"""
        fun reply(vararg items: String) = AssistantFrame.Reply(1, result = JSONObject("""{"items":[${items.joinToString(",")}],"unread_count":1}"""))
        inbox.refresh(listOf("main", "nova"))
        asked[0].second(reply(item("a", 1)))
        // Half an answer is not shown.
        assertThat(inbox.results.value).isEmpty()
        asked[1].second(reply(item("b", 2)))
        assertThat(inbox.results.value.map { it.chat to it.profile }).containsExactly("b" to "nova", "a" to "main").inOrder()
        inbox.refresh(listOf("main", "nova"))
        asked[2].second(null)
        asked[3].second(AssistantFrame.Reply(1, errorCode = -32601))
        assertThat(inbox.results.value).hasSize(2)
        inbox.read(inbox.results.value.first())
        assertThat(inbox.results.value.map { it.unread }).containsExactly(false, true).inOrder()
        assertThat(methods.last()).isEqualTo("inbox.read")
        assertThat(asked.last().first.toString()).isEqualTo(JSONObject("""{"session_id":"b","profile":"nova"}""").toString())
        inbox.read(inbox.results.value.first())
        assertThat(methods.count { it == "inbox.read" }).isEqualTo(1)
    }

    @Test
    fun `what only the model is told is not shown as somebody's words`() {
        val told = "[IMPORTANT: You are running as a scheduled cron job. If there is nothing new, respond with exactly \"[SILENT]\" (nothing else).]\n\n[CURRENT RUN TIME: Friday, 2027-01-01 17:45 KST (UTC+09:00)]\n\n날씨를 알려 줘\n\n[짧게]"
        assertThat(FileRefs.shown(told)).isEqualTo("날씨를 알려 줘\n\n[짧게]")
        assertThat(FileRefs.shown("[IMPORTANT: 내일까지]\n\n보내 줘")).isEqualTo("[IMPORTANT: 내일까지]\n\n보내 줘")
        val runs = HermesAdminProtocol.cronRuns(JSONObject().put("runs", JSONArray()
            .put(JSONObject().put("id", "local-1").put("preview", "[IMPORTANT: You are running as a scheduled cron job. DELIVER...").put("model_config", """{"cron_inbox":{"job_id":"a","preview":"맑아요"}}"""))
            .put(JSONObject().put("id", "local-2").put("preview", "[IMPORTANT: You are running as a scheduled cron job. DELIVER..."))
            .put(JSONObject().put("id", "local-3").put("preview", "그냥"))))!!
        assertThat(runs.map { it.preview }).containsExactly("맑아요", null, "그냥").inOrder()
    }

    @Test
    fun `a routine whose result goes elsewhere is filed too once it is to ring`() {
        assertThat(listOf(null, "", "local", "inbox").map(RoutineProtocol::filed).toSet()).containsExactly("inbox")
        assertThat(RoutineProtocol.filed("telegram, discord:1")).isEqualTo("telegram,discord:1,inbox")
        val job = job("a", expr = "0 7 * * *", task = "날씨").copy(deliver = "telegram")
        assertThat(RoutineAlerts.rings(job)).isFalse()
        assertThat(RoutineAlerts.rings(job.copy(deliver = "telegram,inbox"))).isTrue()
        val draft = RoutineDraft("날씨", RoutineTime(Rhythm.DAILY, 7), "nova", rings = true)
        assertThat(RoutineProtocol.changeBody(job, draft, "Asia/Seoul")!!.getJSONObject("updates").getString("deliver")).isEqualTo("telegram,inbox")
        assertThat(RoutineProtocol.changeBody(job, draft.copy(rings = false), "Asia/Seoul")).isNull()
        assertThat(CronRun("local-1", null, null, null, false).chat).isTrue()
        assertThat(CronRun("cron_output:ab12:2027", null, null, null, false).chat).isFalse()
    }
}
