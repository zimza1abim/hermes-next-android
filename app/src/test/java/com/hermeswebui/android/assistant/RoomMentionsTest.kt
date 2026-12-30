package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Mentions by name: what is typed and read says `@김아무개`, what the server gets says `@abd2-122`. */
class RoomMentionsTest {

    private val profiles = listOf(
        ProfileRow("default", "Hermes", own = true), ProfileRow("abd2-122", "김아무개"), ProfileRow("nova", "Nova"), ProfileRow("x9", "x9"),
    )
    private val members = listOf(
        RoomMember("m0", "default", "main", handle = "hermes-main"),
        RoomMember("m1", "abd2-122", "abd2-122", handle = "abd2-122"),
        RoomMember("m2", "nova", "Nova", handle = "nova"),
        RoomMember("m3", "x9", "리서치 봇", handle = "x9"),
    )
    private val roster = RoomRoster.of(members, profiles, "모두")

    /** The server's own rule (`_MENTION_RE`, gateway/hosted_room_discussion.py): what it would read in [text]. */
    private fun serverReads(text: String) = Regex("@([A-Za-z0-9][A-Za-z0-9._:-]*)").findAll(text).map { it.groupValues[1].lowercase() }.toList()

    @Test
    fun `a bot goes by its title here, or by the name the room gives it`() {
        assertThat(roster.faces.map { it.name }).containsExactly("Hermes", "김아무개", "Nova", "리서치 봇").inOrder()
        assertThat(roster.faces.map { it.own }).containsExactly(true, false, false, false).inOrder()
        assertThat(roster.face("m0")!!.seed).isNull()
        assertThat(roster.face("m1")!!.seed).isEqualTo("abd2-122")
    }

    @Test
    fun `a name after an @ reaches the server as the handle`() {
        assertThat(roster.toServer("@김아무개 내일 일정 알려줘")).isEqualTo("@abd2-122 내일 일정 알려줘")
        // A particle right behind the name, a line break, two at once, and the name with a space in it.
        assertThat(serverReads(roster.toServer("@김아무개한테 물어봐"))).containsExactly("abd2-122")
        assertThat(serverReads(roster.toServer("정리해 줘\n@리서치 봇 그리고 @hermes"))).containsExactly("x9", "hermes-main").inOrder()
        assertThat(serverReads(roster.toServer("@모두 안녕"))).containsExactly("all")
    }

    @Test
    fun `a handle stays readable for the server whatever follows the name`() {
        listOf("@김아무개.", "@김아무개: 부탁해", "@김아무개-야", "(@Nova)", "@Nova, 봐줘", "@Nova.").forEach { text ->
            val read = serverReads(roster.toServer(text)).single()
            assertThat(read).isAnyOf("abd2-122", "nova")
        }
    }

    @Test
    fun `what only looks like a mention is left alone`() {
        listOf("mail kim@nova.dev", "@Novation 뉴스", "@없는사람 안녕", "그냥 글", "@", "a @ b").forEach { assertThat(roster.toServer(it)).isEqualTo(it) }
        // A handle somebody types by hand still works.
        assertThat(roster.toServer("@abd2-122 안녕")).isEqualTo("@abd2-122 안녕")
    }

    @Test
    fun `handles in the log are read as names, each with its bot`() {
        val text = "@abd2-122 확인했어요. @nova. 그리고 @all, @김아무개도"
        assertThat(roster.toReader(text)).isEqualTo("@김아무개 확인했어요. @Nova. 그리고 @모두, @김아무개도")
        val spots = roster.spots(text)
        assertThat(spots.map { text.substring(it.range.first, it.range.last + 1) }).containsExactly("@abd2-122", "@nova", "@all", "@김아무개").inOrder()
        assertThat(spots.map { it.face?.id }).containsExactly("m1", "m2", null, "m1").inOrder()
        assertThat(roster.spots("**@abd2-122**: 확인").single().range).isEqualTo(2..10)
    }

    @Test
    fun `code, links and addresses in the log are not rewritten`() {
        listOf("`@nova`", "```\ngit@nova\n@nova\n```", "kim@nova.dev", "https://x.dev/@nova", "[@nova](https://x.dev)", "`@김아무개`", "@stranger").forEach {
            assertThat(roster.spots(it)).isEmpty()
            assertThat(roster.toReader(it)).isEqualTo(it)
        }
    }

    @Test
    fun `in a chat with one bot the others are known too, but nobody is everyone`() {
        val server = RoomRoster.ofServer(profiles)
        val text = "You are @hermes, one participant with @abd2-122 and @all"
        assertThat(server.spots(text).map { it.face?.name }).containsExactly("Hermes", "김아무개").inOrder()
    }

    @Test
    fun `what was sent reads back as it was written`() {
        listOf("@김아무개 안녕", "@리서치 봇 @Nova 둘이 정해", "@모두 회의하자").forEach { assertThat(roster.toReader(roster.toServer(it))).isEqualTo(it) }
    }

    @Test
    fun `two bots with one name are told apart`() {
        val twins = RoomRoster.of(
            listOf(RoomMember("a", "a1", "Kim", handle = "a1"), RoomMember("b", "b2", "Kim", handle = "b2"), RoomMember("c", "c3", "모두", handle = "c3")), emptyList(), "모두",
        )
        assertThat(twins.faces.map { it.name }).containsExactly("Kim (a1)", "Kim (b2)", "모두 (c3)").inOrder()
        assertThat(twins.toServer("@Kim (b2) 어때")).isEqualTo("@b2 어때")
        assertThat(twins.toServer("@모두 어때")).isEqualTo("@all 어때")
    }

    @Test
    fun `a bot of another machine does not borrow a local bot's name or picture`() {
        val far = RoomRoster.of(listOf(RoomMember("p", "nova", "Nova · Mac", handle = "nova-mac", remote = true)), profiles, "모두").faces.single()
        assertThat(far.name).isEqualTo("Nova · Mac")
        assertThat(far.profile).isNull()
    }

    @Test
    fun `the menu opens at an @ and closes once the name is complete`() {
        fun typing(text: String) = roster.query(text, text.length)
        assertThat(typing("안녕 @")).isEqualTo(MentionQuery(3, ""))
        assertThat(roster.suggest("").map { it?.name }).containsExactly("Hermes", "김아무개", "Nova", "리서치 봇", null).inOrder()
        assertThat(typing("kim@no")).isNull()
        assertThat(typing("그냥 글")).isNull()
        assertThat(typing("@ 띄움")).isNull()
        assertThat(roster.suggest(typing("@김아무개 ")!!.typed)).isEmpty()
        assertThat(roster.suggest(typing("@리서치 ")!!.typed).map { it?.name }).containsExactly("리서치 봇")
    }

    @Test
    fun `a name is found on the way to its first syllable`() {
        // The keyboard passes through each of these while 김 is typed.
        listOf("ㄱ", "기", "김", "김ㅇ", "김아").forEach { assertThat(roster.suggest(it).first()?.name).isEqualTo("김아무개") }
        assertThat(roster.suggest("ab").map { it?.name }).containsExactly("김아무개")
        assertThat(roster.suggest("쿄")).isEmpty()
        assertThat(Hangul.letters("값과 a")).isEqualTo("ㄱㅏㅂㅅㄱㅗㅏ a")
    }

    @Test
    fun `picking a name completes it where it is typed`() {
        val draft = "안녕 @기 잘 지내?"
        val query = roster.query(draft, 5)!!
        assertThat(roster.complete(draft, query, roster.face("m1"))).isEqualTo("안녕 @김아무개 잘 지내?" to 9)
        assertThat(roster.complete("@", MentionQuery(0, ""), null)).isEqualTo("@모두 " to 4)
        assertThat(roster.spots("안녕 @김아무개 @아무나").map { it.range }).containsExactly(3..7)
    }
}
