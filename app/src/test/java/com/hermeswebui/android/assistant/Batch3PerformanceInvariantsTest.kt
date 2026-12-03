package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.assistant.voice.LiveSocket
import com.hermeswebui.android.data.HermesApiClient
import org.junit.Test
import java.io.ByteArrayInputStream

class Batch3PerformanceInvariantsTest {
    @Test
    fun `LiveSocket defaultClient returns a single shared OkHttpClient instance`() {
        assertThat(LiveSocket.defaultClient()).isSameInstanceAs(LiveSocket.defaultClient())
    }

    @Test
    fun `pictureCacheBytes clamps single shared cache budget to 16MB through 48MB`() {
        assertThat(AssistantController.pictureCacheBytes(64L * 1024 * 1024)).isEqualTo(16 * 1024 * 1024)
        assertThat(AssistantController.pictureCacheBytes(256L * 1024 * 1024)).isEqualTo(32 * 1024 * 1024)
        assertThat(AssistantController.pictureCacheBytes(1024L * 1024 * 1024)).isEqualTo(48 * 1024 * 1024)
    }

    @Test
    fun `stableCapabilityKeys produces stable unique keys even for duplicate names`() {
        val rows = listOf(
            Capability("git", detail = null, enabled = true),
            Capability("git", detail = null, enabled = true),
            Capability("search", detail = null, enabled = false, note = "mcp"),
        )
        assertThat(stableCapabilityKeys("스킬", rows)).containsExactly(
            "스킬:git:",
            "스킬:git:#1",
            "스킬:search:mcp",
        ).inOrder()
    }

    @Test
    fun `shortTime and ago format consistently using shared regex and date formatter`() {
        val strings = StringResolver { id, args ->
            val raw = when (id) {
                com.hermeswebui.android.R.string.chat_time_just_now -> "방금"
                com.hermeswebui.android.R.string.chat_time_minutes_ago -> "%1\$d분 전"
                com.hermeswebui.android.R.string.chat_time_hours_ago -> "%1\$d시간 전"
                com.hermeswebui.android.R.string.chat_time_days_ago -> "%1\$d일 전"
                com.hermeswebui.android.R.string.chat_time_short_date -> "M월 d일"
                else -> error("Unexpected id=$id")
            }
            if (args.isEmpty()) raw else String.format(raw, *args)
        }
        assertThat(shortTime("2026-11-16T09:05:00+09:00")).isEqualTo("11-16 09:05")
        assertThat(ago(1_700_000_000.0, strings, now = 1_700_000_000_000L)).isEqualTo("방금")
        assertThat(ago(1_700_000_000.0, strings, now = 1_700_000_000_000L + 10L * 86_400_000L)).isNotEmpty()
    }

    @Test
    fun `HermesApiClient readBoundedText returns text within cap and empty string over cap`() {
        val ok = "hello status".toByteArray(Charsets.UTF_8)
        assertThat(HermesApiClient.readBoundedText(ByteArrayInputStream(ok), maxBytes = ok.size))
            .isEqualTo("hello status")

        val tooBig = ByteArray(129) { 'a'.code.toByte() }
        assertThat(HermesApiClient.readBoundedText(ByteArrayInputStream(tooBig), maxBytes = 128))
            .isEmpty()
        assertThat(HermesApiClient.readBoundedText(null, maxBytes = 128)).isEmpty()
    }
}
