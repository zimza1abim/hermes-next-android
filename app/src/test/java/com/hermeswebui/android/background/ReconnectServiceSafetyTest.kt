package com.hermeswebui.android.background

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReconnectServiceSafetyTest {
    @Test
    fun `approval allow action requires device authentication while deny does not`() {
        val allow = HermesReconnectService.buildApprovalNotificationAction(
            label = "Allow once",
            pendingIntent = null,
            requireAuthentication = true
        )
        val deny = HermesReconnectService.buildApprovalNotificationAction(
            label = "Deny",
            pendingIntent = null,
            requireAuthentication = false
        )
        assertThat(allow.isAuthenticationRequired).isTrue()
        assertThat(deny.isAuthenticationRequired).isFalse()
    }

    @Test
    fun `startForegroundSafely catches IllegalStateException and SecurityException`() {
        assertThat(HermesReconnectService.startForegroundSafely { }).isTrue()
        assertThat(HermesReconnectService.startForegroundSafely {
            throw IllegalStateException("background start not allowed")
        }).isFalse()
        assertThat(HermesReconnectService.startForegroundSafely {
            throw SecurityException("missing permission")
        }).isFalse()
    }

    @Test
    fun `streamReconnectDelayMs backs off exponentially and caps at 30s`() {
        assertThat(HermesReconnectService.streamReconnectDelayMs(1)).isEqualTo(2_000L)
        assertThat(HermesReconnectService.streamReconnectDelayMs(2)).isEqualTo(4_000L)
        assertThat(HermesReconnectService.streamReconnectDelayMs(3)).isEqualTo(8_000L)
        assertThat(HermesReconnectService.streamReconnectDelayMs(4)).isEqualTo(16_000L)
        assertThat(HermesReconnectService.streamReconnectDelayMs(5)).isEqualTo(30_000L)
    }
}
