package com.hermeswebui.android.server

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.hermeswebui.android.R
import java.io.File
import org.junit.Test

class ServerMessagesTest {
    /** The check says its results in English; one added there must be added here, or people read English. */
    @Test
    fun `every result of a server check has a text in the phone's language`() {
        val source = File("src/main/java/com/hermeswebui/android/data/HermesApiClient.kt").readText()
        val said = Regex("""message = "([A-Z][^"]*)"""").findAll(source).map { it.groupValues[1] }.toList()
        assertThat(said.size).isAtLeast(15)
        said.forEach { text ->
            val example = text.replace("\${redirect.origin}", "https://a.example").replace("\$upgradeUrl", "https://b.example").replace("\$httpStatus", "503")
            assertWithMessage(example).that(ServerMessages.find(example)).isNotNull()
        }
    }

    @Test
    fun `an address and a code go into the text`() {
        assertThat(ServerMessages.find("Hermes returned HTTP 503 from /api/status. Make sure the server is fully initialized.")).isEqualTo(R.string.srv_http to listOf("503"))
        assertThat(ServerMessages.find("This server redirects to https://a.example. Use https://b.example:8443 as the server URL instead."))
            .isEqualTo(R.string.srv_use_other to listOf("https://a.example", "https://b.example:8443"))
        assertThat(ServerMessages.find("Something new.")).isNull()
    }
}
