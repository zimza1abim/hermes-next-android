package com.hermeswebui.android.assistant

/** A bot of a group as this app shows it: under the name and with the picture it has everywhere else. */
data class RoomFace(
    val id: String,
    /** What people read and type after `@`; no two bots of a group share it. */
    val name: String,
    /** What the server reads after `@`; null when it cannot be addressed. */
    val handle: String?,
    /** Its profile on this server, for its picture; null for a bot of another machine. */
    val profile: String?,
    /** The server's own bot, which has the plain face. */
    val own: Boolean = false,
) {
    /** What its drawn face is made from: the same as in the bots' strip. */
    val seed: String? get() = if (own) null else profile ?: handle ?: name
}

/** A mention in a text, `@` included, and whom it means; a null face is everyone. */
data class MentionSpot(val range: IntRange, val face: RoomFace?)

/** An `@` being typed: where it stands and what follows it up to the cursor. */
data class MentionQuery(val at: Int, val typed: String)

/**
 * The names in a group. The server only knows a mention as `@handle` in ASCII, and a handle can be an id
 * nobody would type. So everything a person reads or writes here has `@name`, and it is turned into the
 * handle on its way out and back into the name on its way in. Outside a [group] nobody can be addressed as everyone.
 */
class RoomRoster(val faces: List<RoomFace>, val everyone: String, private val group: Boolean = true) {

    private val byId = faces.associateBy { it.id }
    /** Longest first, so "Kim Jr" is not taken for "Kim". */
    private val outgoing: List<Pair<String, String>> =
        (faces.mapNotNull { face -> face.handle?.let { face.name to it } } + if (group) listOf(everyone to ALL) else emptyList()).sortedByDescending { it.first.length }
    /** Each word the server takes after an `@`, and whom it means; a null face is everyone. */
    private val incoming: Map<String, Holder> = buildMap {
        // A profile's own name also addresses its bot, unless a handle or another bot has that word. The
        // unnamed default profile answers to "hermes" too.
        faces.flatMap { face -> listOfNotNull(face.profile, "hermes".takeIf { face.own }).map { it.lowercase() to face } }.groupBy({ it.first }, { it.second })
            .forEach { (word, named) -> named.distinct().singleOrNull()?.let { put(word, Holder(it)) } }
        faces.forEach { face -> face.handle?.let { put(it.lowercase(), Holder(face)) } }
        if (group) listOf(ALL, "everyone").forEach { put(it, Holder(null)) }
    }

    private class Holder(val value: RoomFace?)

    fun face(memberId: String?): RoomFace? = byId[memberId]

    /** [text] as the server must get it: each `@name` becomes the `@handle` it stands for. */
    fun toServer(text: String): String {
        val out = StringBuilder()
        var index = 0
        while (index < text.length) {
            val hit = if (text[index] == '@' && startsMention(text, index)) named(text, index + 1) else null
            if (hit == null) {
                out.append(text[index++])
                continue
            }
            out.append('@').append(hit.second)
            index += 1 + hit.first.length
            // The server reads a handle as far as such characters go, so one right behind it needs a gap.
            if (index < text.length && text[index].isHandlePart()) out.append(' ')
        }
        return out.toString()
    }

    private fun named(text: String, from: Int): Pair<String, String>? = outgoing.firstOrNull { (name, _) ->
        val end = from + name.length
        // "@Novation" does not mean Nova. A Korean particle may follow a name directly.
        text.regionMatches(from, name, 0, name.length, ignoreCase = true) &&
            !(name.last().isAsciiWord() && end < text.length && text[end].isAsciiWord())
    }

    /**
     * Who [text] names and where, whether by handle, as bots and the server write it, or by name. Code,
     * links and addresses are passed over.
     */
    fun spots(text: String): List<MentionSpot> {
        if ('@' !in text) return emptyList()
        val found = mutableListOf<MentionSpot>()
        val closed = mutableListOf<IntRange>()
        for (match in READ.findAll(text)) {
            val token = match.groups[1]
            val start = match.range.first
            if (token == null) {
                closed += match.range
                continue
            }
            if (start > 0 && (text[start - 1].isHandlePart() || text[start - 1] in "/@")) {
                closed += match.range
                continue
            }
            // A full stop after a handle is the sentence's, not the handle's.
            var word = token.value
            while (word.isNotEmpty() && word.lowercase() !in incoming && !word.last().isAsciiWord()) word = word.dropLast(1)
            val face = incoming[word.lowercase()] ?: continue
            found += MentionSpot(start..start + word.length, face.value)
        }
        text.forEachIndexed { index, char ->
            if (char != '@' || !startsMention(text, index) || closed.any { index in it } || found.any { index in it.range }) return@forEachIndexed
            named(text, index + 1)?.let { (name, _) -> found += MentionSpot(index..index + name.length, faces.firstOrNull { it.name == name }) }
        }
        return found.sortedBy { it.range.first }
    }

    /** [text] from the room's log for reading: handles become names. */
    fun toReader(text: String): String {
        val out = StringBuilder()
        var cursor = 0
        spots(text).forEach { spot ->
            out.append(text, cursor, spot.range.first).append('@').append(nameOf(spot.face))
            cursor = spot.range.last + 1
        }
        return out.append(text, cursor, text.length).toString()
    }

    fun nameOf(face: RoomFace?): String = face?.name ?: everyone

    /** The mention being typed at [cursor], or null when there is none. */
    fun query(draft: String, cursor: Int): MentionQuery? {
        val at = draft.lastIndexOf('@', (cursor - 1).coerceAtLeast(-1)).takeIf { it in 0 until cursor } ?: return null
        val typed = draft.substring(at + 1, cursor)
        if (!startsMention(draft, at) || typed.length > MAX_QUERY || '\n' in typed || typed.firstOrNull()?.isWhitespace() == true) return null
        return MentionQuery(at, typed)
    }

    /** Who [typed] can mean, best first; a null face is everyone. A half-typed syllable already finds its name. */
    fun suggest(typed: String): List<RoomFace?> {
        val key = Hangul.letters(typed.lowercase())
        fun rank(vararg words: String?): Int? = words.filterNotNull().mapNotNull { word ->
            Hangul.letters(word.lowercase()).indexOf(key).takeIf { it >= 0 }?.coerceAtMost(1)
        }.minOrNull()
        val people = faces.filter { it.handle != null }.mapNotNull { face -> rank(face.name, face.handle)?.let { it to face } }.sortedBy { it.first }.map { it.second }
        return people + if (rank(everyone, ALL) != null) listOf(null) else emptyList()
    }

    /** [draft] with the mention being typed completed to [face], or to everyone; and where the cursor goes. */
    fun complete(draft: String, query: MentionQuery, face: RoomFace?): Pair<String, Int> {
        val insert = "@${face?.name ?: everyone} "
        val rest = draft.substring((query.at + 1 + query.typed.length).coerceAtMost(draft.length)).removePrefix(" ")
        return draft.substring(0, query.at) + insert + rest to query.at + insert.length
    }

    companion object {
        private const val ALL = "all"
        private const val MAX_QUERY = 40
        /** How the server spells a handle (`_MENTION_RE` of its group discussions). */
        private val HANDLE = Regex("[A-Za-z0-9][A-Za-z0-9._:-]*")
        /** Code and links, which are passed over, or an `@handle`. */
        private val READ = Regex("```[\\s\\S]*?(?:```|$)|`[^`\\n]*`|\\[[^\\]\\n]*]\\([^)\\n]*\\)|https?://\\S+|@(${HANDLE.pattern})")

        private fun Char.isAsciiWord() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this == '_'
        private fun Char.isHandlePart() = isAsciiWord() || this in ".:-"
        /** An `@` inside an e-mail address does not start a mention. */
        private fun startsMention(text: String, at: Int) = at == 0 || !text[at - 1].isAsciiWord()

        /** Every bot of the server, for a chat with one of them that names another. */
        fun ofServer(profiles: List<ProfileRow>): RoomRoster =
            RoomRoster(of(profiles.map { RoomMember(it.name, it.name, it.title, handle = it.name) }, profiles, "").faces, "", group = false)

        /**
         * The bots of a room under the names the app already uses for them: the title of the profile, else
         * the name the room gives. Names that would mean two bots carry their handle as well.
         */
        fun of(members: List<RoomMember>, profiles: List<ProfileRow>, everyone: String): RoomRoster {
            val plain = members.map { member ->
                val row = member.profile?.takeUnless { member.remote }?.let { name -> profiles.firstOrNull { it.name.equals(name, ignoreCase = true) } }
                val name = (row?.title?.takeIf { it.isNotBlank() && it != row.name } ?: member.name).replace(Regex("\\s+"), " ").trim().ifEmpty { member.id }
                RoomFace(
                    id = member.id,
                    name = name,
                    handle = listOf(member.handle, member.profile.takeUnless { member.remote }).firstOrNull { it != null && HANDLE.matches(it) },
                    profile = member.profile?.takeUnless { member.remote }?.let { row?.name ?: it },
                    own = row?.own == true || (row == null && !member.remote && member.profile == "default"),
                )
            }
            val taken = setOf(ALL, "everyone", everyone.lowercase())
            return RoomRoster(plain.map { face ->
                val word = face.name.lowercase()
                val unclear = word in taken || plain.any { it !== face && (it.name.lowercase() == word || it.handle?.lowercase() == word) }
                if (unclear && face.handle != null) face.copy(name = "${face.name} (${face.handle})") else face
            }, everyone)
        }
    }
}

/** Korean syllables taken apart into the letters they are typed with, so "기" is found on the way to "김". */
internal object Hangul {
    private val first = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ".map { it.toString() }
    private val middle = listOf("ㅏ", "ㅐ", "ㅑ", "ㅒ", "ㅓ", "ㅔ", "ㅕ", "ㅖ", "ㅗ", "ㅗㅏ", "ㅗㅐ", "ㅗㅣ", "ㅛ", "ㅜ", "ㅜㅓ", "ㅜㅔ", "ㅜㅣ", "ㅠ", "ㅡ", "ㅡㅣ", "ㅣ")
    private val last = listOf("", "ㄱ", "ㄲ", "ㄱㅅ", "ㄴ", "ㄴㅈ", "ㄴㅎ", "ㄷ", "ㄹ", "ㄹㄱ", "ㄹㅁ", "ㄹㅂ", "ㄹㅅ", "ㄹㅌ", "ㄹㅍ", "ㄹㅎ", "ㅁ", "ㅂ", "ㅂㅅ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ")

    fun letters(text: String): String = buildString {
        text.forEach { char ->
            val code = char.code - 0xAC00
            if (code !in 0 until 11_172) append(char)
            else append(first[code / 588]).append(middle[code % 588 / 28]).append(last[code % 28])
        }
    }
}
