package com.hermeswebui.android.assistant

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * The bots as this phone last saw them: their names, their pictures and whose each chat is. It is kept, so
 * what works without the chats on screen, a notification above all, can still say which bot it is about.
 * Main thread only.
 */
internal object BotDirectory {
    private const val PREFS = "hermes_bots"
    private const val KEY = "bots"

    private var bots: List<ProfileRow>? = null
    /** Stored chat id to the profile it belongs to, from the chats list. */
    private var owners: Map<String, String> = emptyMap()

    /** Keeps [rows], the server's roster. */
    fun keep(context: Context, rows: List<ProfileRow>) {
        val plain = rows.map { ProfileRow(it.name, it.title, it.own) }
        if (plain.isEmpty() || plain == known(context)) return
        bots = plain
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, write(plain)).apply()
    }

    /** The bots were another server's. */
    fun forget(context: Context) {
        bots = emptyList()
        owners = emptyMap()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    fun noteChats(rows: List<ChatRow>) {
        owners = rows.mapNotNull { row -> row.profile?.let { row.id to it } }.toMap()
    }

    fun ownerOf(storedId: String?): String? = storedId?.let(owners::get)

    /** The bots as last seen, the server's own first. */
    fun known(context: Context): List<ProfileRow> = bots ?: read(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)).also { bots = it }

    /** The name [profile] goes by, as everywhere in the app. */
    fun title(context: Context, profile: String): String = titleOf(profile, known(context))

    /** Whether [profile] is the server's own bot, which has the plain face. */
    fun isOwn(context: Context, profile: String): Boolean = known(context).firstOrNull { it.name == profile }?.own ?: (profile == "default")

    /** Where the picture of [profile]'s bot is kept, if it has one. */
    fun avatarFile(context: Context, profile: String): File = File(File(context.filesDir, "bot-avatars"), avatarName(profile) + ".img")

    /** The file-safe form of a profile name. */
    fun avatarName(profile: String): String = profile.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)

    internal fun titleOf(profile: String, rows: List<ProfileRow>): String =
        rows.firstOrNull { it.name == profile }?.title?.takeIf { it.isNotBlank() } ?: if (profile == "default") "Hermes" else profile

    internal fun write(rows: List<ProfileRow>): String =
        JSONArray(rows.map { JSONObject().put("name", it.name).put("title", it.title).put("own", it.own) }).toString()

    internal fun read(stored: String?): List<ProfileRow> = runCatching {
        val rows = JSONArray(stored ?: return emptyList())
        List(rows.length()) { index -> rows.getJSONObject(index).let { ProfileRow(it.getString("name"), it.getString("title"), it.optBoolean("own")) } }
    }.getOrDefault(emptyList())
}
