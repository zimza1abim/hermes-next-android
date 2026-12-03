package com.hermeswebui.android.assistant

import android.media.ExifInterface
import androidx.compose.ui.text.TextRange
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.assistant.voice.VoicePreview
import com.hermeswebui.android.data.HermesApiClient
import org.junit.Test

class Batch4aBugFixesTest {
    @Test
    fun `G8 buildDiagnostics strips userinfo and redacts sensitive query parameters`() {
        val diag = HermesApiClient.buildDiagnostics(
            probedUrl = "https://alice:supersecret@example.com:8443/api/status?token=abc123&mode=check",
            httpStatus = 500,
            contentType = "text/plain",
            serverHeader = "nginx",
            locationHeader = "https://bob:pw99@redirect.example.org/login?api_key=xyz&next=home",
            body = "err"
        )
        assertThat(diag).doesNotContain("alice")
        assertThat(diag).doesNotContain("supersecret")
        assertThat(diag).doesNotContain("abc123")
        assertThat(diag).doesNotContain("bob")
        assertThat(diag).doesNotContain("pw99")
        assertThat(diag).doesNotContain("xyz")
        assertThat(diag).contains("https://example.com:8443/api/status?token=REDACTED&mode=check")
        assertThat(diag).contains("https://redirect.example.org/login?api_key=REDACTED&next=home")
    }

    @Test
    fun `G10 computeTableGrid aligns rows across columns when one cell wraps taller`() {
        // 2 columns, 3 rows: row 1 is taller (96px) due to multi-line wrapping in col 0.
        val metrics = computeTableGrid(
            colWidths = intArrayOf(120, 240),
            rowHeights = intArrayOf(40, 96, 40),
        )
        assertThat(metrics.colOffsets.toList()).containsExactly(0, 120).inOrder()
        assertThat(metrics.rowOffsets.toList()).containsExactly(0, 40, 136).inOrder()
        assertThat(metrics.totalWidth).isEqualTo(360)
        assertThat(metrics.totalHeight).isEqualTo(176)
    }

    @Test
    fun `G13 VoicePreview defines bounded timeout and drain check limits`() {
        assertThat(VoicePreview.PREVIEW_TIMEOUT_MS).isEqualTo(15_000L)
        assertThat(VoicePreview.DRAIN_POLL_MS).isGreaterThan(0L)
        assertThat(VoicePreview.MAX_DRAIN_CHECKS).isGreaterThan(0)
    }

    @Test
    fun `G15 safeSelectionText clamps out-of-range selection without throwing`() {
        assertThat(safeSelectionText("short", TextRange(0, 100))).isEqualTo("short")
        assertThat(safeSelectionText("short", TextRange(20, 50))).isEmpty()
        assertThat(safeSelectionText("hello world", TextRange(6, 11))).isEqualTo("world")
        assertThat(safeSelectionText("hello", TextRange(2, 2))).isEmpty()
        assertThat(safeSelectionText("", TextRange(0, 5))).isEmpty()
    }

    @Test
    fun `G16 AssistantImages maps EXIF orientation degrees and horizontal flip`() {
        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_NORMAL)).isEqualTo(0f)
        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_ROTATE_90)).isEqualTo(90f)
        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_ROTATE_180)).isEqualTo(180f)
        assertThat(AssistantImages.exifRotationDegrees(ExifInterface.ORIENTATION_ROTATE_270)).isEqualTo(270f)
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_NORMAL)).isFalse()
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_FLIP_HORIZONTAL)).isTrue()
        assertThat(AssistantImages.exifFlipHorizontal(ExifInterface.ORIENTATION_TRANSPOSE)).isTrue()
    }

    @Test
    fun `G17 HermesAdminProtocol encodes spaces in path segments as percent-20 instead of plus`() {
        assertThat(HermesAdminProtocol.encPath("my session id")).isEqualTo("my%20session%20id")
        assertThat(HermesAdminProtocol.snapshotPath("my session", null))
            .isEqualTo("/api/sessions/my%20session/mutation-snapshot")
        assertThat(HermesAdminProtocol.changePath("room 1"))
            .isEqualTo("/api/sessions/room%201")
        assertThat(HermesAdminProtocol.deletePath("a b", null, "r 1", ChatRevision(true, 1, null)))
            .startsWith("/api/sessions/a%20b?request_id=")
    }
}
