package com.hermeswebui.android.assistant.voice

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** What a closed connection means for the call, from the reports [LiveSocket] makes. */
class LiveCloseTest {

    @Test
    fun `a refused key is named instead of looking like a lost connection`() {
        listOf(
            "closed 1007 API key not valid. Please pass a valid API key.",
            "closed 1008 Your API key was reported as leaked. Please use another API key.",
            "connection failure 401",
            "connection failure 403",
        ).forEach { assertThat(LiveClose.of(it)).isEqualTo(LiveClose.KEY_REFUSED) }
        assertThat(LiveClose.KEY_REFUSED.reason).isEqualTo(VoiceEndReason.KEY_REFUSED)
    }

    @Test
    fun `quota is told apart from a wrong key and a wrong model`() {
        listOf(
            "closed 1011 You exceeded your current quota, please check your plan and billing details.",
            "closed 1011 Resource has been exhausted (e.g. check quota).",
            "connection failure 429",
        ).forEach { assertThat(LiveClose.of(it)).isEqualTo(LiveClose.QUOTA) }
        assertThat(LiveClose.of("closed 1008 models/x is not found for API version v1beta, or is not supported for bidiGenerateContent."))
            .isEqualTo(LiveClose.MODEL_REFUSED)
        // What a model answers to a setup it does not take; the same setup is refused every time.
        listOf("closed 1007 Unsupported BidiGenerateContent field(s) for this model: setup.history_config", "closed 1007 Thinking level must be specified for this model.")
            .forEach { assertThat(LiveClose.of(it)).isEqualTo(LiveClose.MODEL_REFUSED) }
    }

    @Test
    fun `only what a retry can fix is retried`() {
        assertThat(LiveClose.of("closed 1008 BidiGenerateContent session not found")).isEqualTo(LiveClose.STALE_HANDLE)
        listOf(null, "", "closed 1000", "closed 1011 Internal error encountered.", "connection failure 0", "connection failure 503")
            .forEach { assertThat(LiveClose.of(it)).isEqualTo(LiveClose.DROPPED) }
    }
}
