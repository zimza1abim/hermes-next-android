package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.io.path.createTempDirectory

class AssistantMediaSecurityTest {
    @Test
    fun `mediaProxyPath routes http and https urls to proxy and rejects non-web schemes`() {
        assertThat(AssistantController.mediaProxyPath("https://example.com/pic.png"))
            .isEqualTo("/api/media/proxy?url=https%3A%2F%2Fexample.com%2Fpic.png")
        assertThat(AssistantController.mediaProxyPath("http://example.org/a?b=1"))
            .isEqualTo("/api/media/proxy?url=http%3A%2F%2Fexample.org%2Fa%3Fb%3D1")
        assertThat(AssistantController.mediaProxyPath("file:///etc/passwd")).isNull()
        assertThat(AssistantController.mediaProxyPath("javascript:alert(1)")).isNull()
        assertThat(AssistantController.mediaProxyPath("https://")).isNull()
    }

    @Test
    fun `readBytesBounded returns bytes within cap and null when stream exceeds cap`() {
        val within = ByteArray(128) { it.toByte() }
        assertThat(AssistantController.readBytesBounded(ByteArrayInputStream(within), maxBytes = 128))
            .isEqualTo(within)

        val oversized = ByteArray(129) { 1 }
        assertThat(AssistantController.readBytesBounded(ByteArrayInputStream(oversized), maxBytes = 128))
            .isNull()
    }

    @Test
    fun `decodeMediaProxyStream passes within cap and rejects oversized stream or decoded bytes`() {
        val payload = ByteArray(32) { it.toByte() }
        val json = """{"dataUrl":"data:image/png;base64,stub"}""".toByteArray(Charsets.UTF_8)

        val ok = AssistantController.decodeMediaProxyStream(
            input = ByteArrayInputStream(json),
            maxBodyBytes = json.size,
            maxDecodedBytes = 32,
            decode = { payload },
        )
        assertThat(ok).isEqualTo(payload)

        val overStreamCap = AssistantController.decodeMediaProxyStream(
            input = ByteArrayInputStream(json),
            maxBodyBytes = json.size - 1,
            maxDecodedBytes = 32,
            decode = { payload },
        )
        assertThat(overStreamCap).isNull()

        val overDecodedCap = AssistantController.decodeMediaProxyStream(
            input = ByteArrayInputStream(json),
            maxBodyBytes = json.size,
            maxDecodedBytes = 16,
            decode = { payload },
        )
        assertThat(overDecodedCap).isNull()
    }

    @Test
    fun `commitStagedFont renames staged file and deletes leftover temp file on failure`() {
        val dir = createTempDirectory("hermes-fonts-test").toFile()
        try {
            val staged = File(dir, "picked-font.new").apply { writeText("font-bytes") }
            val target = File(dir, "picked-font")
            assertThat(HermesFonts.commitStagedFont(staged, target)).isTrue()
            assertThat(target.exists()).isTrue()
            assertThat(staged.exists()).isFalse()

            val failedStaged = File(dir, "picked-font-fail.new").apply { writeText("temp") }
            val missingParentTarget = File(File(dir, "nonexistent-subdir"), "picked-font")
            assertThat(HermesFonts.commitStagedFont(failedStaged, missingParentTarget)).isFalse()
            assertThat(failedStaged.exists()).isFalse()
        } finally {
            dir.deleteRecursively()
        }
    }
}
