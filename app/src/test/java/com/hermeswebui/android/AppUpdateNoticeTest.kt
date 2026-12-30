package com.hermeswebui.android

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.update.AppUpdateNotice
import java.io.File
import org.junit.Test

class AppUpdateNoticeTest {
    private val hour = 60 * 60 * 1_000L

    @Test
    fun `the chats look for a new version at once and then every few hours`() {
        assertThat(AppUpdateNotice.isDue(lookedAt = null, now = 5)).isTrue()
        assertThat(AppUpdateNotice.isDue(lookedAt = 5, now = 5 + hour)).isFalse()
        assertThat(AppUpdateNotice.isDue(lookedAt = 5, now = 5 + 6 * hour)).isTrue()
    }

    /** The chats are the home, and Settings alone would tell only who opens it. */
    @Test
    fun `the chats look when they come up`() {
        val chats = File("src/main/java/com/hermeswebui/android/assistant/ChatActivity.kt").readText()
        assertThat(chats.substringAfter("override fun onStart()").substringBefore("override fun")).contains("AppUpdateNotice.look(")
    }
}
