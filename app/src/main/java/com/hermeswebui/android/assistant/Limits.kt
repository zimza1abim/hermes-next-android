package com.hermeswebui.android.assistant

import android.content.Context
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One allowance of an account: how much of it is [used], in percent, and when it is filled up again. */
internal data class LimitWindow(val label: String, val used: Double, val resetsAt: Instant?) {
    val left: Int get() = (100 - used).coerceIn(0.0, 100.0).toInt()

    /** What it is counted over, as people say it; null for a name this app does not know. */
    val span: String? get() = when (label.trim().lowercase()) {
        "monthly", "month" -> "이번 달"
        "weekly", "week", "current week" -> "이번 주"
        "daily", "day" -> "오늘"
        else -> null
    }
}

/** What is left at a provider; no [windows] when it does not say. */
internal data class ProviderLimit(val slug: String, val name: String, val windows: List<LimitWindow>) {
    /** The one that runs out first. */
    val tightest: LimitWindow? get() = windows.maxByOrNull { it.used }
}

/** The limits a bot has, and the provider its own model is from. */
internal data class BotLimits(val provider: String?, val limits: List<ProviderLimit>, val readAt: Long)

/** An allowance with a tenth or less left. [key] is the same for every bot that uses it; [words] say so. */
internal data class NearlyUsedUp(val key: String, val empty: Boolean, val resetsAt: Instant?, val words: String)

/**
 * What the user was told of an allowance, kept on the phone: once that little is left and once that nothing is, and no
 * more [until] it is filled up again.
 */
internal data class LimitTold(val until: Long, val empty: Boolean) {
    fun covers(near: NearlyUsedUp, now: Instant): Boolean = now.toEpochMilli() < until && (empty || !near.empty)

    companion object {
        private const val PREFS = "hermes_limits_told"
        private const val DAY_MS = 24 * 60 * 60_000L

        fun of(near: NearlyUsedUp, now: Instant) = LimitTold(near.resetsAt?.toEpochMilli() ?: (now.toEpochMilli() + DAY_MS), near.empty)

        fun read(context: Context, key: String): LimitTold? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, null)?.split(' ')?.let { (until, empty) -> LimitTold(until.toLongOrNull() ?: return null, empty == "true") }

        fun keep(context: Context, key: String, told: LimitTold) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, "${told.until} ${told.empty}").apply()

        @androidx.annotation.VisibleForTesting
        fun forget(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }
}

internal object LimitProtocol {
    /** [options] is the answer to `model.options`; [asked] the one to the same call for those that are only read when somebody looks. */
    fun limits(options: JSONObject?, asked: JSONObject?, now: Long): BotLimits? {
        if (options == null) return null
        val extra = rows(asked).associateBy { it.optString("slug") }
        val limits = rows(options).filter { it.opt("authenticated") != false && it.optString("slug").isNotEmpty() }.map { row ->
            val slug = row.getString("slug")
            val usage = extra[slug]?.optJSONObject("usage") ?: row.optJSONObject("usage")
            ProviderLimit(slug, row.optString("name").ifBlank { slug }, windows(usage?.optJSONArray("windows") ?: usage?.optJSONObject("last_known")?.optJSONArray("windows")))
        }
        return BotLimits((options.opt("provider") as? String)?.takeIf { it.isNotBlank() }, limits, now)
    }

    private fun rows(answer: JSONObject?): List<JSONObject> = answer?.optJSONArray("providers")?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it) } }.orEmpty()

    /** Only what stops the whole account; an allowance of one model is not the bot's. */
    private fun windows(rows: JSONArray?): List<LimitWindow> = if (rows == null) emptyList() else (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.mapNotNull { row ->
        val used = (row.opt("used_percent") as? Number)?.toDouble() ?: return@mapNotNull null
        if (row.opt("scope").let { it is String && it != "account" }) return@mapNotNull null
        LimitWindow((row.opt("label") as? String).orEmpty(), used, instantOf(row.opt("resets_at") as? String))
    }

    /** "1시간 22분 뒤", "3일 뒤"; null when it is over or not known. */
    fun until(at: Instant?, now: Instant): String? {
        val minutes = at?.let { java.time.Duration.between(now, it).toMinutes() }?.takeIf { it >= 0 } ?: return null
        return when {
            minutes < 1 -> "곧"
            minutes < 60 -> "${minutes}분 뒤"
            minutes < 24 * 60 -> "${minutes / 60}시간" + (if (minutes % 60 > 0) " ${minutes % 60}분" else "") + " 뒤"
            else -> "${minutes / (24 * 60)}일 뒤"
        }
    }

    /** What to say over the field when the bot's own provider is nearly used up; null while there is enough. */
    fun nearly(limits: BotLimits?, now: Instant): NearlyUsedUp? {
        val own = limits?.limits?.firstOrNull { it.slug == limits.provider } ?: return null
        val tight = own.tightest?.takeIf { it.used >= NEARLY && (it.resetsAt == null || it.resetsAt > now) } ?: return null
        val what = listOfNotNull(own.name, tight.span).joinToString(" ")
        val again = until(tight.resetsAt, now)?.let { " · $it 채워져요" }.orEmpty()
        return NearlyUsedUp(
            "${own.slug}/${tight.label}", empty = tight.left <= 0, tight.resetsAt,
            if (tight.left <= 0) "$what 한도를 다 썼어요$again" else "$what 한도 ${tight.left}% 남음$again",
        )
    }

    private const val NEARLY = 90.0
}

/** Reads how much each bot has left. The server asks the providers for it, so it is not done more often than it is worth. Main thread only. */
internal class LimitsController(
    private val rpc: (String, JSONObject, (AssistantFrame.Reply?) -> Unit) -> Unit,
    private val later: (Long, () -> Unit) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val view = MutableStateFlow<Map<String, BotLimits>>(emptyMap())
    private val reading = mutableSetOf<String>()

    fun read(profile: String, anew: Boolean = false) {
        if (profile.isEmpty() || profile in reading || (!anew && now() - (view.value[profile]?.readAt ?: 0L) < FRESH_MS)) return
        reading += profile
        ask(profile, again = true)
    }

    /** The server looks a provider up only once somebody asked, and has it for the next question: one that says nothing is asked [again]. */
    private fun ask(profile: String, again: Boolean) {
        rpc("model.options", JSONObject().put("profile", profile)) { options ->
            val first = options?.takeIf { it.ok }?.result
            if (first == null) {
                reading -= profile
                return@rpc
            }
            rpc("model.options", JSONObject().put("profile", profile).put("picker_usage", true)) { asked ->
                val limits = LimitProtocol.limits(first, asked?.takeIf { it.ok }?.result, now())
                if (limits != null) view.value = view.value + (profile to limits)
                if (again && limits != null && limits.limits.any { it.windows.isEmpty() }) later(AGAIN_MS) { ask(profile, again = false) } else reading -= profile
            }
        }
    }

    /** The bot of [profile] answers with a model of [provider] from now on; what is left there was read already. */
    fun moved(profile: String, provider: String) {
        view.value[profile]?.let { view.value = view.value + (profile to it.copy(provider = provider)) }
    }

    fun clear() { view.value = emptyMap() }

    private companion object {
        const val FRESH_MS = 10 * 60_000L
        const val AGAIN_MS = 4_000L
    }
}

/** A model that takes over when the bot's own does not answer. [entry] is the server's whole row: it may hold an address or a key's name this app knows nothing of. */
internal data class SpareModel(val provider: String, val model: String, val entry: String) {
    val key: String get() = "$provider/$model"

    companion object {
        fun of(model: AssistantModel): SpareModel = SpareModel(model.provider, model.model, JSONObject().put("provider", model.provider).put("model", model.model).toString())

        /** From `/api/config` as it is saved; null when it could not be read. */
        fun read(config: Any?): List<SpareModel>? {
            val saved = config as? JSONObject ?: return null
            if (saved.isNull("fallback_providers")) return emptyList()
            // An older form this app would overwrite is left alone.
            val rows = saved.optJSONArray("fallback_providers") ?: return null
            return (0 until rows.length()).map { index ->
                val row = rows.optJSONObject(index) ?: return null
                // A row this app does not understand must not be lost when the order is written back.
                SpareModel((row.opt("provider") as? String).orEmpty(), (row.opt("model") as? String).orEmpty(), row.toString())
            }
        }

        /** Whether both are the same rows in the same order, whatever the order of the fields in them. */
        fun same(one: List<SpareModel>, other: List<SpareModel>): Boolean =
            one.size == other.size && one.zip(other).all { (a, b) -> fields(a) == fields(b) }

        private fun fields(spare: SpareModel) = JSONObject(spare.entry).let { row -> row.keys().asSequence().associateWith { row.get(it).toString() } }

        fun write(spares: List<SpareModel>): JSONObject = JSONObject().put("config", JSONObject().put("fallback_providers", JSONArray(spares.map { JSONObject(it.entry) })))
    }
}
