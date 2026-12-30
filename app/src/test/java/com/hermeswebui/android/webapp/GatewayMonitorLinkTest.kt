package com.hermeswebui.android.webapp

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GatewayMonitorLinkTest {

    @Test
    fun `shouldRefreshSignIn retries after 5m backoff on failure and waits 6h after success`() {
        val sixHours = GatewayMonitorLink.SIGN_IN_REFRESH_MS
        val fiveMin = GatewayMonitorLink.SIGN_IN_RETRY_BACKOFF_MS

        assertThat(GatewayMonitorLink.shouldRefreshSignIn(now = sixHours - 1L, refreshedAt = 0L, lastAttemptAt = 0L)).isFalse()
        assertThat(GatewayMonitorLink.shouldRefreshSignIn(now = sixHours, refreshedAt = 0L, lastAttemptAt = 0L)).isTrue()
        assertThat(GatewayMonitorLink.shouldRefreshSignIn(now = sixHours + fiveMin - 1L, refreshedAt = 0L, lastAttemptAt = sixHours)).isFalse()
        assertThat(GatewayMonitorLink.shouldRefreshSignIn(now = sixHours + fiveMin, refreshedAt = 0L, lastAttemptAt = sixHours)).isTrue()
    }

    @Test
    fun `answerTimeoutResult delivers uncertain failure for expired answer deadline`() {
        val id = RpcId.of("req-42")!!
        val result = GatewayMonitorLink.answerTimeoutResult(id)

        assertThat(result).isEqualTo(WebappInput.SendResult(id, ok = false, uncertain = true))
        assertThat(GatewayMonitorLink.RESPONSE_TIMEOUT_MS).isEqualTo(30_000L)
    }

    @Test
    fun `isCurrentGeneration rejects stale generation callbacks`() {
        assertThat(GatewayMonitorLink.isCurrentGeneration(eventGen = 3, activeGen = 3)).isTrue()
        assertThat(GatewayMonitorLink.isCurrentGeneration(eventGen = 2, activeGen = 3)).isFalse()
        assertThat(GatewayMonitorLink.isCurrentGeneration(eventGen = -1, activeGen = 0)).isFalse()
    }

    @Test
    fun `the monitor looks and pings seldom, and seldom at all when the server tells of changes`() {
        assertThat(GatewayMonitorLink.activePollIntervalMs(interactive = true)).isEqualTo(10_000L)
        assertThat(GatewayMonitorLink.activePollIntervalMs(interactive = false)).isEqualTo(60_000L)
        assertThat(GatewayMonitorLink.activePollIntervalMs(interactive = true, changeEvents = true)).isEqualTo(120_000L)
        assertThat(GatewayMonitorLink.activePollIntervalMs(interactive = false, changeEvents = true)).isEqualTo(600_000L)
        // A proxy that ends a silent connection after a minute must hear from it before.
        assertThat(GatewayMonitorLink.PING_INTERVAL_S).isLessThan(60L)
        assertThat(GatewayMonitorLink.PING_INTERVAL_S).isAtLeast(30L)
    }

    @Test
    fun `a change names its chats and groups, or any of them`() {
        fun chats(json: String) = GatewayMonitorLink.changedChats(org.json.JSONObject(json))
        assertThat(chats("""{"changes":[{"profile":"a","session_ids":["1","2"]},{"profile":"b","session_ids":["3"]}]}""")).containsExactly("1", "2", "3")
        assertThat(chats("""{"changes":[{"profile":"a","session_ids":["1"]},{"profile":"b","full_refresh":true}]}""")).isNull()
        assertThat(chats("{}")).isNull()
        assertThat(GatewayMonitorLink.changedRooms(org.json.JSONObject("""{"room_ids":["r"]}"""))).containsExactly("r")
        assertThat(GatewayMonitorLink.changedRooms(org.json.JSONObject("{}"))).isNull()
    }

    @Test
    fun `MonitorEndpoint preserves subpath and rejects unsupported schemes`() {
        val endpoint = MonitorEndpoint.from("https://example.test:8443/hermes/")!!
        assertThat(endpoint.origin).isEqualTo("https://example.test:8443")
        assertThat(endpoint.ticketUrl).isEqualTo("https://example.test:8443/hermes/api/webapp/socket-ticket?socket=gateway")
        assertThat(endpoint.socketUrl).isEqualTo("wss://example.test:8443/hermes/api/ws?native_dial=browser")
        assertThat(endpoint.api("/api/health")).isEqualTo("https://example.test:8443/hermes/api/health")

        assertThat(MonitorEndpoint.from("javascript:alert(1)")).isNull()
        assertThat(MonitorEndpoint.from("ftp://example.test")).isNull()
    }
}
