package com.hermeswebui.android.assistant

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Batch4bUxTest {

    /** WCAG contrast of two opaque colours. */
    private fun contrast(a: Color, b: Color): Double {
        val (dark, light) = listOf(a.luminance() + 0.05, b.luminance() + 0.05).sorted()
        return light / dark
    }

    /** Runs [check] with [Ink] in every colour theme, light and dark. */
    private fun inEveryTheme(check: (String) -> Unit) {
        val mode = Ink.dark
        val theme = HermesThemes.current
        try {
            InkTheme.entries.forEach { picked ->
                listOf(false, true).forEach { dark ->
                    HermesThemes.current = picked
                    Ink.dark = dark
                    check("${picked.id} ${if (dark) "dark" else "light"}")
                }
            }
        } finally {
            Ink.dark = mode
            HermesThemes.current = theme
        }
    }

    @Test
    fun `text reads on every surface it is drawn on in every theme`() = inEveryTheme { name ->
        listOf("backdrop" to Ink.Backdrop, "canvas" to Ink.Canvas, "fill" to Ink.Fill, "raised" to Ink.Raised).forEach { (on, surface) ->
            assertTrue("$name text on $on", contrast(Ink.Text, surface) >= 7.0)
            assertTrue("$name muted on $on", contrast(Ink.Muted, surface) >= 4.5)
            assertTrue("$name link on $on", contrast(Ink.Accent, surface) >= 4.5)
            assertTrue("$name danger on $on", contrast(Ink.Red, surface) >= 4.5)
        }
        assertTrue("$name main button", contrast(Ink.OnPrimary, Ink.Primary) >= 4.5)
        assertTrue("$name own bubble", contrast(Ink.OnMine, Ink.Mine) >= 7.0)
        assertTrue("$name quiet button and open row", contrast(Ink.Text, Ink.FillStrong) >= 4.5 && contrast(Ink.Muted, Ink.FillStrong) >= 4.5)
        assertTrue("$name done pill", contrast(Ink.Green, Ink.GreenFill) >= 4.5)
        assertTrue("$name code", contrast(Ink.palette.code.text, Ink.palette.code.back) >= 7.0 && contrast(Ink.palette.code.dim, Ink.palette.code.back) >= 4.5)
    }

    @Test
    fun `Material colours are the same palette as the hand drawn screens`() = inEveryTheme { name ->
        val scheme = inkColorScheme(Ink.dark)
        assertEquals(name, Ink.Canvas, scheme.background)
        assertEquals(name, Ink.Fill, scheme.surface)
        assertEquals(name, Ink.Primary, scheme.primary)
        assertEquals(name, Ink.OnPrimary, scheme.onPrimary)
        assertEquals(name, Ink.Text, scheme.onSurface)
        assertEquals(name, Ink.Muted, scheme.onSurfaceVariant)
        assertEquals(name, Ink.Hairline, scheme.outlineVariant)
        assertEquals(name, Ink.Red, scheme.error)
        assertEquals(name, scheme.primary, scheme.secondary)
    }

    @Test
    fun `the Rose theme keeps the original pink`() {
        val light = InkTheme.ROSE.palette(dark = false)
        assertEquals(Color(0xFFFFF9FC), light.canvas)
        assertEquals(Color(0xFFFFFCFD), light.raised)
        assertEquals(Color(0xFFFAEDF3), light.fill)
        assertEquals(Color(0xFFF9E1ED), light.mine)
        assertEquals(Color(0xFFB04F7D), light.primary)
        assertEquals(Color(0xFF643C50), light.text)
        assertEquals(Color(0xFF4A2638), light.strong)
        assertEquals(Color(0xFF7B566A), light.muted)
        assertEquals(Color(0xFFEED6E2), light.hairline)
        assertEquals(Color(0x385C3448), light.scrim)
        val dark = InkTheme.ROSE.palette(dark = true)
        assertEquals(Color(0xFF1A1216), dark.canvas)
        assertEquals(Color(0xFF2E1F27), dark.fill)
        assertEquals(Color(0xFF3D2533), dark.mine)
        assertEquals(Color(0xFFB04F7D), dark.primary)
        assertEquals(Color(0xFFEBD5DF), dark.text)
        assertEquals(Color(0xFFB04F7D), InkTheme.ROSE.call.accent)
        assertEquals(Color(0xFFF3BED4), InkTheme.ROSE.call.highlight)
    }

    @Test
    fun `an unknown or missing stored theme is the default one`() {
        assertEquals(InkTheme.MONO, InkTheme.byId(null))
        assertEquals(InkTheme.MONO, InkTheme.byId("teal"))
        InkTheme.entries.forEach { assertEquals(it, InkTheme.byId(it.id)) }
    }

    @Test
    fun `a quarter of a conversation stays beside the list, less where the list would not fit`() {
        assertEquals(260f, peekOf(1_000f, 500f), 0.01f)
        assertEquals(200f, peekOf(1_000f, 800f), 0.01f)
        // In a sliver of a window there is still something to bring the conversation back by.
        assertEquals(30f, peekOf(200f, 236f), 0.01f)
    }

    @Test
    fun `a released conversation card follows a fling, else the nearer side`() {
        assertTrue(deckOpens(offset = 10f, range = 300f, velocity = 900f, flingAt = 500f))
        assertFalse(deckOpens(offset = 290f, range = 300f, velocity = -900f, flingAt = 500f))
        assertTrue(deckOpens(offset = 200f, range = 300f, velocity = 100f, flingAt = 500f))
        assertFalse(deckOpens(offset = 100f, range = 300f, velocity = 100f, flingAt = 500f))
    }

    @Test
    fun `from its place at the side a card goes away with another pull, back with one the other way, or stays`() {
        fun after(offset: Float, velocity: Float = 0f) = cardAfterPull(offset, range = 300f, width = 400f, velocity = velocity, flingAt = 500f)
        assertEquals(CardPlace.AWAY, after(360f))
        assertEquals(CardPlace.AWAY, after(305f, velocity = 900f))
        // A little push that is let go again, or taken back, changes nothing.
        assertEquals(CardPlace.ASIDE, after(340f))
        assertEquals(CardPlace.ASIDE, after(390f, velocity = -900f))
        assertEquals(CardPlace.ASIDE, after(300f))
        assertEquals(CardPlace.OVER, after(100f))
        assertEquals(CardPlace.OVER, after(290f, velocity = -900f))
    }

    @Test
    fun `recentSections puts pinned chats first and the rest newest first`() {
        val strings = StringResolver { id, _ ->
            when (id) {
                com.hermeswebui.android.R.string.chat_section_pinned -> "pinned"
                com.hermeswebui.android.R.string.chat_section_room -> "groups"
                else -> "recent"
            }
        }
        fun row(id: String, at: Double, pinned: Boolean = false, kind: ChatKind = ChatKind.CHAT) =
            ChatRow(id = id, title = id, preview = null, lastActiveAt = at, pinned = pinned, kind = kind)
        val sections = recentSections(listOf(row("old", 1.0), row("pin", 2.0, pinned = true), row("new", 9.0), row("bot", 5.0, pinned = true, kind = ChatKind.BOT)), strings)
        assertEquals(listOf("pinned", "recent"), sections.map { it.first })
        assertEquals(listOf("pin"), sections[0].second.map { it.id })
        assertEquals(listOf("new", "bot", "old"), sections[1].second.map { it.id })
        assertEquals(listOf("recent"), recentSections(listOf(row("a", 1.0)), strings).map { it.first })
        // Groups have a part of their own, above the day's chats; a pinned one stands with the pinned.
        val groups = recentSections(listOf(row("new", 9.0), row("team", 2.0, kind = ChatKind.ROOM), row("top", 1.0, pinned = true, kind = ChatKind.ROOM)), strings)
        assertEquals(listOf("pinned" to listOf("top"), "groups" to listOf("team"), "recent" to listOf("new")), groups.map { (title, rows) -> title to rows.map { it.id } })
    }

    @Test
    fun `a date stands where a new day begins and names today and yesterday`() {
        val zone = java.util.TimeZone.getTimeZone("Asia/Seoul")
        val strings = StringResolver { id, args ->
            when (id) {
                com.hermeswebui.android.R.string.chat_stamp_today -> "오늘 ${args[0]}"
                com.hermeswebui.android.R.string.chat_stamp_yesterday -> "어제 ${args[0]}"
                com.hermeswebui.android.R.string.chat_stamp_date -> "${args[0]} ${args[1]}"
                else -> "M월 d일"
            }
        }
        // 2026-12-30 00:30 in Seoul is still the 29th in UTC: the phone's own day decides.
        val justAfterMidnight = java.time.ZonedDateTime.of(2026, 12, 30, 0, 30, 0, 0, zone.toZoneId()).toInstant().toEpochMilli()
        val justBefore = justAfterMidnight - 60 * 60_000L
        assertTrue(AssistantClock.newDay(justBefore, justAfterMidnight, zone))
        assertFalse(AssistantClock.newDay(justAfterMidnight, justAfterMidnight + 60_000L, zone))
        assertFalse(AssistantClock.newDay(null, justAfterMidnight, zone))
        val locale = java.util.Locale.KOREA
        assertEquals("오늘 00:30", AssistantClock.stamp(strings, locale, zone, justAfterMidnight, now = justAfterMidnight + 3_600_000L))
        assertEquals("어제 23:30", AssistantClock.stamp(strings, locale, zone, justBefore, now = justAfterMidnight))
        assertEquals("12월 29일 23:30", AssistantClock.stamp(strings, locale, zone, justBefore, now = justAfterMidnight + 3 * 86_400_000L))
    }

    @Test
    fun `InkType Meta meets 12sp minimum`() {
        assertEquals(12.sp, InkType.Meta.fontSize)
        assertEquals(16.sp, InkType.Meta.lineHeight)
    }

    @Test
    fun `a bot keeps its face and the main bot has one of its own`() {
        assertEquals(MarkLook(MarkShape.CIRCLE, null), markLook(null))
        val names = listOf("nova", "atlas", "juno", "research", "coder", "ops", "writer", "비서", "번역가", "scout")
        names.forEach { name ->
            assertEquals(markLook(name), markLook(name.uppercase()))
            assertFalse("$name must not look like the main bot", markLook(name).shape == MarkShape.CIRCLE || markLook(name).color == null)
        }
        // Not one face for everybody: ten names give at least seven different ones.
        assertTrue(names.map(::markLook).toSet().size >= 7)
    }

    @Test
    fun `botPulse prefers a running chat over an unread one`() {
        val quiet = ChatRow(id = "1", title = null, preview = null, lastActiveAt = null)
        assertEquals(BotPulse.QUIET, botPulse(emptyList()))
        assertEquals(BotPulse.QUIET, botPulse(listOf(quiet)))
        assertEquals(BotPulse.UNREAD, botPulse(listOf(quiet, quiet.copy(id = "2", unread = true))))
        assertEquals(BotPulse.RUNNING, botPulse(listOf(quiet.copy(id = "2", unread = true), quiet.copy(id = "3", running = true))))
    }

    @Test
    fun `answerParts keeps running text together and lets code and tables stand alone`() {
        val text = AssistantMarkdown.Block.Paragraph("a")
        val code = AssistantMarkdown.Block.Fence(AssistantMarkdown.Code("", "x"))
        val table = AssistantMarkdown.Block.Table(listOf(listOf("h"), listOf("c")))
        assertEquals(emptyList<IntRange>(), answerParts(emptyList()))
        assertEquals(listOf(0..1), answerParts(listOf(text, text)))
        assertEquals(listOf(0..1, 2..2, 3..3, 4..4), answerParts(listOf(text, text, code, table, text)))
        assertEquals(listOf(0..0, 1..1), answerParts(listOf(code, code)))
    }

    @Test
    fun `sortBotsByRecentActivity orders by latest chat`() {
        val standingB = ChatRow(id = "s-b", title = "Bot B", preview = null, lastActiveAt = 300.0, profile = "b", defaultProfile = false, kind = ChatKind.BOT)
        val botA = ProfileRow(name = "a", title = "Alpha")
        val botB = ProfileRow(name = "b", title = "Beta", chat = standingB)
        val botC = ProfileRow(name = "c", title = "Gamma")
        val botD = ProfileRow(name = "d", title = "Delta")

        val chats = listOf(
            ChatRow(id = "1", title = "Old", preview = null, lastActiveAt = 100.0, profile = "a", defaultProfile = false),
            ChatRow(id = "2", title = "Newest", preview = null, lastActiveAt = 500.0, profile = "c", defaultProfile = false),
            // Duplicate of standingB should not be double-counted
            standingB,
            ChatRow(id = "3", title = "B2", preview = null, lastActiveAt = 200.0, profile = "b", defaultProfile = false),
        )

        val sorted = sortBotsByRecentActivity(listOf(botA, botB, botC, botD), chats)
        assertEquals(listOf("c", "b", "a", "d"), sorted.map { it.name })
    }

    @Test
    fun `the boxes behind inline code stay apart from line to line`() {
        // Two lines of 25 px, letters of 17 px; and a tall font whose letters nearly fill the line.
        listOf(17f to 18f, 24f to 21f).forEach { (em, baseline) ->
            val (top, bottom) = codeBox(baseline, em, lineTop = 0f, lineBottom = 25f, gap = 2f)
            val (next, _) = codeBox(25f + baseline, em, lineTop = 25f, lineBottom = 50f, gap = 2f)
            assertTrue("the box is too small for its letters", bottom - top > em * 0.8f)
            assertTrue("boxes touch: $bottom and $next", next - bottom >= 4f)
        }
    }
}
