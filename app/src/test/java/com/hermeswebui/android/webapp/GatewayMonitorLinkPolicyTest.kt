package com.hermeswebui.android.webapp

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GatewayMonitorLinkPolicyTest {
    @Test
    fun `shouldRefreshSignIn waits 6h after success and retries after 5m backoff on failure`() {
        val sixHours = GatewayMonitorLink.SIGN_IN_REFRESH_MS
        val fiveMin = GatewayMonitorLink.SIGN_IN_RETRY_BACKOFF_MS

        assertThat(GatewayMonitorLink.shouldRefreshSignIn(now = sixHours - 1, refreshedAt = 0L, lastAttemptAt = 0L))
            .isFalse()
        assertThat(GatewayMonitorLink.shouldRefreshSignIn(now = sixHours, refreshedAt = 0L, lastAttemptAt = 0L))
            .isTrue()
        // Failed attempt at sixHours: must not retry immediately, must retry after 5m backoff (not 6h).
        assertThat(GatewayMonitorLink.shouldRefreshSignIn(now = sixHours + 1_000L, refreshedAt = 0L, lastAttemptAt = sixHours))
            .isFalse()
        assertThat(GatewayMonitorLink.shouldRefreshSignIn(now = sixHours + fiveMin, refreshedAt = 0L, lastAttemptAt = sixHours))
            .isTrue()
    }

    @Test
    fun `activePollIntervalMs slows down when screen is off`() {
        assertThat(GatewayMonitorLink.activePollIntervalMs(interactive = true))
            .isEqualTo(GatewayMonitorLink.ACTIVE_POLL_MS)
        assertThat(GatewayMonitorLink.activePollIntervalMs(interactive = false))
            .isEqualTo(GatewayMonitorLink.ACTIVE_POLL_IDLE_MS)
    }
}
