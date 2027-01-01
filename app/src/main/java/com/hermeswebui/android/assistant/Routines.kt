package com.hermeswebui.android.assistant

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/*
 * Routines are the server's scheduled jobs (`/api/cron/jobs`), and what came of them is its inbox (`inbox.list`).
 * Here is what the page needs to know about them, without drawing anything.
 */

/** How often a routine runs, as it is picked on the phone. [OTHER] is what the server understands and the picker does not. */
internal enum class Rhythm { DAILY, WEEKDAYS, WEEKLY, OTHER }

/** When a routine runs. [days] are 1 for Monday to 7 for Sunday and matter for [Rhythm.WEEKLY]; [other] is the server's own wording. */
internal data class RoutineTime(val rhythm: Rhythm, val hour: Int = 9, val minute: Int = 0, val days: Set<Int> = emptySet(), val other: String = "") {
    /** What is missing for the server to take it. */
    val complete: Boolean get() = when (rhythm) {
        Rhythm.WEEKLY -> days.isNotEmpty()
        Rhythm.OTHER -> other.isNotBlank()
        else -> true
    }

    /** As a cron expression, where Sunday is 0. */
    fun expression(): String = when (rhythm) {
        Rhythm.DAILY -> "$minute $hour * * *"
        Rhythm.WEEKDAYS -> "$minute $hour * * 1-5"
        Rhythm.WEEKLY -> "$minute $hour * * " + days.map { it % 7 }.sorted().joinToString(",")
        Rhythm.OTHER -> other.trim()
    }

    /** Whether it is set by the clock on the wall, so that it matters where that clock hangs. */
    val byClock: Boolean get() = rhythm != Rhythm.OTHER || other.trim().split(SPACES).size >= 5

    companion object {
        private val SPACES = Regex("\\s+")
        private val NAMES = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")

        /** [expression] as the picker would show it; whatever it cannot show stays word for word. */
        fun of(expression: String?): RoutineTime {
            val text = expression?.trim().orEmpty()
            val other = RoutineTime(Rhythm.OTHER, other = text)
            val parts = text.split(SPACES)
            if (parts.size != 5 || parts[2] != "*" || parts[3] != "*") return other
            val minute = parts[0].toIntOrNull()?.takeIf { it in 0..59 } ?: return other
            val hour = parts[1].toIntOrNull()?.takeIf { it in 0..23 } ?: return other
            if (parts[4] == "*") return RoutineTime(Rhythm.DAILY, hour, minute)
            val days = days(parts[4]) ?: return other
            return when (days.size) {
                7 -> RoutineTime(Rhythm.DAILY, hour, minute)
                else -> if (days == setOf(1, 2, 3, 4, 5)) RoutineTime(Rhythm.WEEKDAYS, hour, minute) else RoutineTime(Rhythm.WEEKLY, hour, minute, days)
            }
        }

        private fun day(name: String): Int? = NAMES.indexOf(name.uppercase()).takeIf { it >= 0 } ?: name.toIntOrNull()?.takeIf { it in 0..7 }

        private fun days(field: String): Set<Int>? = field.split(",").flatMap { part ->
            val ends = part.split("-").map { day(it) ?: return null }
            when (ends.size) {
                1 -> ends
                2 -> if (ends[0] <= ends[1]) (ends[0]..ends[1]).toList() else return null
                else -> return null
            }
        }.map { if (it == 0) 7 else it }.toSet()
    }
}

/** The words for a routine's time; the page gets them from the app's texts, a test brings its own. */
internal object RoutineWords {
    private const val DAYS = "월화수목금토일"
    private val EVERY = Regex("(?:every )?(\\d+)\\s*(m|h|d)[a-z]*", RegexOption.IGNORE_CASE)
    private val MONTHLY = Regex("(\\d{1,2}) (\\d{1,2}) (\\d{1,2}) \\* \\*")
    private val ONCE = Regex("once at (\\d{4}-\\d{2}-\\d{2})[ T](\\d{2}:\\d{2}).*")

    fun clock(hour: Int, minute: Int): String {
        val half = if (hour < 12) "오전" else "오후"
        val shown = if (hour % 12 == 0) 12 else hour % 12
        return if (minute == 0) "$half ${shown}시" else "$half ${shown}시 ${minute}분"
    }

    fun days(days: Set<Int>): String = days.sorted().joinToString("·") { DAYS[it - 1].toString() }

    fun day(day: DayOfWeek): String = DAYS[day.value - 1].toString()

    /** "매일 오전 7시", "매주 월·수 오후 3시 30분", "2시간마다"; what has no words here is shown as the server has it. */
    fun of(job: CronJob): String? {
        val time = RoutineTime.of(job.scheduleExpr ?: job.schedule)
        return when (time.rhythm) {
            Rhythm.DAILY -> "매일 " + clock(time.hour, time.minute)
            Rhythm.WEEKDAYS -> "평일 " + clock(time.hour, time.minute)
            Rhythm.WEEKLY -> "매주 " + days(time.days) + (if (time.days.size == 1) "요일 " else " ") + clock(time.hour, time.minute)
            Rhythm.OTHER -> job.schedule?.let(::other)
        }
    }

    private fun other(text: String): String {
        EVERY.matchEntire(text.trim())?.let { found ->
            val count = found.groupValues[1].toIntOrNull() ?: return text
            return when (found.groupValues[2].lowercase()) {
                "m" -> if (count >= 60 && count % 60 == 0) "${count / 60}시간마다" else "${count}분마다"
                "h" -> "${count}시간마다"
                else -> "${count}일마다"
            }
        }
        MONTHLY.matchEntire(text.trim())?.let { found ->
            val (minute, hour, day) = found.groupValues.drop(1).map { it.toInt() }
            return "매달 ${day}일 " + clock(hour, minute)
        }
        ONCE.matchEntire(text.trim())?.let { found ->
            val at = runCatching { LocalDateTime.parse(found.groupValues[1] + "T" + found.groupValues[2]) }.getOrNull() ?: return text
            return "한 번만 · ${at.monthValue}월 ${at.dayOfMonth}일 " + clock(at.hour, at.minute)
        }
        return text
    }

    /** How the next run stands at the left of its row: the hour for today and tomorrow, with its day within a week, else the date. */
    fun next(at: ZonedDateTime, today: LocalDate): String {
        val time = "%02d:%02d".format(at.hour, at.minute)
        return when (ChronoUnit.DAYS.between(today, at.toLocalDate())) {
            in Long.MIN_VALUE..1L -> time
            in 2L..6L -> day(at.dayOfWeek) + " " + time
            else -> "${at.monthValue}/${at.dayOfMonth}"
        }
    }

    /** When something was: the hour if it was today, else the day too. */
    fun past(at: ZonedDateTime, today: LocalDate): String {
        val time = "%02d:%02d".format(at.hour, at.minute)
        return when (ChronoUnit.DAYS.between(at.toLocalDate(), today)) {
            0L -> "오늘 $time"
            1L -> "어제 $time"
            else -> "${at.monthValue}월 ${at.dayOfMonth}일 $time"
        }
    }
}

internal fun instantOf(iso: String?): Instant? = iso?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

/** The routines by when their turn is: [today] and [later] by the clock of this phone, and [resting] those that do not run. */
internal data class RoutineDay(val today: List<CronJob>, val later: List<CronJob>, val resting: List<CronJob>) {
    companion object {
        fun of(jobs: List<CronJob>, now: Instant, zone: ZoneId): RoutineDay {
            val (resting, running) = jobs.partition { it.paused || it.done }
            val day = now.atZone(zone).toLocalDate()
            // One without a time is between two runs, or the server is still working it out.
            val (today, later) = running.sortedBy { instantOf(it.nextRun) ?: Instant.MAX }.partition { job -> instantOf(job.nextRun)?.let { it.atZone(zone).toLocalDate() <= day } ?: false }
            return RoutineDay(today, later, resting)
        }
    }
}

/** What is filled in to make a routine, or to change one. */
internal data class RoutineDraft(val task: String, val time: RoutineTime, val profile: String?, val rings: Boolean = true) {
    val ready: Boolean get() = task.isNotBlank() && time.complete
}

/** What came of a routine, as the inbox keeps it: a chat of its own that can be gone on with. */
internal data class RoutineResult(val chat: String, val job: String, val name: String, val at: Double, val preview: String, val unread: Boolean, val running: Boolean, val profile: String?)

internal object RoutineProtocol {
    fun createPath(profile: String?): String = "/api/cron/jobs" + profile?.let { "?profile=" + HermesAdminProtocol.encPath(it) }.orEmpty()

    /** [zone] is the phone's: a routine for seven is meant for seven where its maker is, wherever the server stands. */
    fun createBody(draft: RoutineDraft, zone: String): JSONObject = JSONObject().put("prompt", draft.task.trim()).put("schedule", draft.time.expression()).put("deliver", "inbox").apply {
        // The name is the task's first line; the server would cut it in the middle of it.
        put("name", name(draft.task))
        if (draft.time.byClock) put("timezone", zone)
    }

    fun name(task: String): String = task.trim().lineSequence().first().trim().let { if (it.length > NAME) it.take(NAME - 1).trimEnd() + "…" else it }

    /** Only what was changed: a schedule that is sent again starts anew. A name that came from the task follows it. */
    fun changeBody(job: CronJob, draft: RoutineDraft, zone: String): JSONObject? {
        val task = draft.task.trim()
        val updates = JSONObject()
        if (task != job.task?.trim()) {
            updates.put("prompt", task)
            if (job.task != null && job.name == name(job.task)) updates.put("name", name(task))
        }
        if (draft.time != RoutineTime.of(job.scheduleExpr ?: job.schedule)) {
            updates.put("schedule", draft.time.expression())
            if (draft.time.byClock) updates.put("timezone", zone)
        }
        if (draft.rings && !job.filed) updates.put("deliver", filed(job.deliver))
        return if (updates.length() == 0) null else JSONObject().put("updates", updates)
    }

    /** [deliver] with the inbox added; where else the result goes stays as it is. */
    fun filed(deliver: String?): String = deliver?.split(",")?.map { it.trim() }?.filterNot { it.isEmpty() || it == "local" || it == "inbox" }.orEmpty().plus("inbox").joinToString(",")

    fun results(reply: JSONObject?, profile: String?): List<RoutineResult>? {
        val rows = reply?.optJSONArray("items") ?: return null
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val chat = (row.opt("session_id") as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            RoutineResult(
                chat, row.optString("job_id"), row.optString("job_name").ifBlank { row.optString("job_id") }, (row.opt("delivered_at") as? Number)?.toDouble() ?: 0.0,
                row.optString("preview"), row.opt("unread") == true, row.opt("running") == true, profile,
            )
        }
    }

    private const val NAME = 40
}

/** The results of every bot's routines. A server without an inbox has none, and nothing is said about it. Main thread only. */
internal class RoutineInbox(private val ask: (String, JSONObject, (AssistantFrame.Reply?) -> Unit) -> Unit) {
    val results = MutableStateFlow<List<RoutineResult>>(emptyList())
    private var round = 0

    fun refresh(profiles: List<String>) {
        if (profiles.isEmpty()) return
        val mine = ++round
        val found = mutableMapOf<String, List<RoutineResult>>()
        var left = profiles.size
        profiles.forEach { profile ->
            ask("inbox.list", JSONObject().put("profile", profile).put("limit", SHOWN)) { reply ->
                if (mine != round) return@ask
                // What could not be read keeps what it last showed.
                found[profile] = reply?.takeIf { it.ok }?.let { RoutineProtocol.results(it.result, profile) } ?: results.value.filter { it.profile == profile }
                if (--left == 0) results.value = found.values.flatten().sortedByDescending { it.at }
            }
        }
    }

    /** It is being looked at: here at once, and at the server for every other device. */
    fun read(result: RoutineResult) {
        if (!result.unread) return
        results.value = results.value.map { if (it.chat == result.chat && it.profile == result.profile) it.copy(unread = false) else it }
        ask("inbox.read", JSONObject().put("session_id", result.chat).apply { result.profile?.let { put("profile", it) } }) { }
    }

    private companion object {
        const val SHOWN = 30
    }
}

/**
 * The routines that end without a sound on this phone. The server has no such switch, so the one who posts the
 * alerts asks here first. Kept as `profile/id`. Main thread only.
 */
internal object RoutineAlerts {
    private const val PREFS = "hermes_routines"
    private const val QUIET = "quiet"

    var quiet: Set<String> by mutableStateOf(emptySet())
        private set
    private var loaded = false

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun preload(context: Context) {
        if (loaded) return
        loaded = true
        quiet = prefs(context).getStringSet(QUIET, null).orEmpty().toSet()
    }

    fun key(id: String, profile: String?): String = "${profile.orEmpty()}/$id"

    /** Only what is filed in the inbox can be told of. */
    fun rings(job: CronJob): Boolean = job.filed && key(job.id, job.profile) !in quiet

    fun set(context: Context, id: String, profile: String?, rings: Boolean) {
        preload(context)
        val next = if (rings) quiet - key(id, profile) else quiet + key(id, profile)
        if (next == quiet) return
        quiet = next
        prefs(context).edit().putStringSet(QUIET, next).apply()
    }

    fun isQuiet(context: Context, id: String, profile: String): Boolean {
        preload(context)
        return key(id, profile) in quiet
    }
}
