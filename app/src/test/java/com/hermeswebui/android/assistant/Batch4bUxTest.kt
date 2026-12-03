package com.hermeswebui.android.assistant

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Batch4bUxTest {

    @Test
    fun `Rose light and dark palette tokens match design spec`() {
        val previous = Rose.dark
        try {
            Rose.dark = false
            assertEquals(Color(0xFFFFF9FC), Rose.Panel)
            assertEquals(Color(0xFFFFFCFD), Rose.Field)
            assertEquals(Color(0xFFFAEDF3), Rose.Soft)
            assertEquals(Color(0xFFF9E1ED), Rose.Bubble)
            assertEquals(Color(0xFFF3BED4), Rose.Petal)
            assertEquals(Color(0xFFE8A1C0), Rose.Rose)
            assertEquals(Color(0xFFB04F7D), Rose.Deep)
            assertEquals(Color(0xFF643C50), Rose.Text)
            assertEquals(Color(0xFF4A2638), Rose.Strong)
            assertEquals(Color(0xFF7B566A), Rose.Muted)
            assertEquals(Color(0xFF8E3F66), Rose.ChipText)
            assertEquals(Color(0xFFEED6E2), Rose.Border)
            assertEquals(Color(0xFFF3D5E3), Rose.Disabled)
            assertEquals(Color(0xFF4F9A72), Rose.Online)
            assertEquals(Color(0xFFEFCFDD), Rose.Dots)
            assertEquals(Color(0x385C3448), Rose.Scrim)

            Rose.dark = true
            assertEquals(Color(0xFF1A1216), Rose.Panel)
            assertEquals(Color(0xFF22171D), Rose.Field)
            assertEquals(Color(0xFF2E1F27), Rose.Soft)
            assertEquals(Color(0xFF3D2533), Rose.Bubble)
            assertEquals(Color(0xFF8A4E69), Rose.Petal)
            assertEquals(Color(0xFFB86D90), Rose.Rose)
            assertEquals(Color(0xFFB04F7D), Rose.Deep)
            assertEquals(Color(0xFFEBD5DF), Rose.Text)
            assertEquals(Color(0xFFFFF0F6), Rose.Strong)
            assertEquals(Color(0xFFB896A7), Rose.Muted)
            assertEquals(Color(0xFFF2A9C9), Rose.ChipText)
            assertEquals(Color(0xFF46303C), Rose.Border)
            assertEquals(Color(0xFF3A2A32), Rose.Disabled)
            assertEquals(Color(0xFF6FC296), Rose.Online)
            assertEquals(Color(0xFF3A2731), Rose.Dots)
            assertEquals(Color(0x99080406), Rose.Scrim)
        } finally {
            Rose.dark = previous
        }
    }

    @Test
    fun `RoseSettingsTheme color schemes match design spec`() {
        val light = roseSettingsColorScheme(dark = false)
        assertEquals(Color(0xFFFFF9FC), light.background)
        assertEquals(Color(0xFFFFFCFD), light.surface)
        assertEquals(Color(0xFFFAEDF3), light.surfaceVariant)
        assertEquals(Color(0xFF8E3F66), light.primary)
        assertEquals(Color(0xFFFFFFFF), light.onPrimary)
        assertEquals(Color(0xFFF9E1ED), light.primaryContainer)
        assertEquals(Color(0xFF8E3F66), light.onPrimaryContainer)
        assertEquals(Color(0xFF643C50), light.onSurface)
        assertEquals(Color(0xFF7B566A), light.onSurfaceVariant)
        assertEquals(Color(0xFFE8A1C0), light.outline)
        assertEquals(Color(0xFFEED6E2), light.outlineVariant)
        assertEquals(Color(0xFFBA1A1A), light.error)
        assertEquals(Color(0xFFFFFFFF), light.onError)
        assertEquals(light.primary, light.secondary)

        val dark = roseSettingsColorScheme(dark = true)
        assertEquals(Color(0xFF1A1216), dark.background)
        assertEquals(Color(0xFF22171D), dark.surface)
        assertEquals(Color(0xFF2E1F27), dark.surfaceVariant)
        assertEquals(Color(0xFFF2A9C9), dark.primary)
        assertEquals(Color(0xFF2A0E1C), dark.onPrimary)
        assertEquals(Color(0xFF3D2533), dark.primaryContainer)
        assertEquals(Color(0xFFF2A9C9), dark.onPrimaryContainer)
        assertEquals(Color(0xFFEBD5DF), dark.onSurface)
        assertEquals(Color(0xFFB896A7), dark.onSurfaceVariant)
        assertEquals(Color(0xFFB86D90), dark.outline)
        assertEquals(Color(0xFF46303C), dark.outlineVariant)
        assertEquals(Color(0xFFEF5350), dark.error)
        assertEquals(Color(0xFF1F0505), dark.onError)
        assertEquals(dark.primary, dark.secondary)
    }

    @Test
    fun `RoseType Meta meets 12sp minimum`() {
        assertEquals(12.sp, RoseType.Meta.fontSize)
        assertEquals(16.sp, RoseType.Meta.lineHeight)
    }

    @Test
    fun `bot tab collapse and search thresholds match design spec`() {
        assertFalse(shouldCollapseBotTabs(0))
        assertFalse(shouldCollapseBotTabs(4))
        assertTrue(shouldCollapseBotTabs(5))
        assertTrue(shouldCollapseBotTabs(10))

        assertFalse(shouldShowBotSheetSearch(5))
        assertFalse(shouldShowBotSheetSearch(7))
        assertTrue(shouldShowBotSheetSearch(8))
    }

    @Test
    fun `sortBotsByRecentActivity orders by latest chat and counts standing chat once`() {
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
        assertEquals(1, botChatCount(botA, chats))
        assertEquals(2, botChatCount(botB, chats))
        assertEquals(1, botChatCount(botC, chats))
        assertEquals(0, botChatCount(botD, chats))
    }
}
