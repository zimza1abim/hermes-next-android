package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.Test

class RoomControllerLogicTest {
    @Test
    fun `dispatchCall removes pending entry when socket send returns false`() {
        val pending = mutableMapOf<Int, String>()
        var nextId = 1

        val failed = RoomController.dispatchCall(pending, "list", { nextId++ }) { false }
        assertThat(failed).isFalse()
        assertThat(pending).isEmpty()

        val succeeded = RoomController.dispatchCall(pending, "list", { nextId++ }) { true }
        assertThat(succeeded).isTrue()
        assertThat(pending).containsExactly(2, "list")
    }

    @Test
    fun `pollIntervalMs backs off to 15s when groups changed push events are active`() {
        assertThat(RoomController.pollIntervalMs(pushEvents = false, isLog = true))
            .isEqualTo(RoomController.LOG_POLL_MS)
        assertThat(RoomController.pollIntervalMs(pushEvents = false, isLog = false))
            .isEqualTo(RoomController.LIST_POLL_MS)
        assertThat(RoomController.pollIntervalMs(pushEvents = true, isLog = true))
            .isEqualTo(RoomController.BACKSTOP_POLL_MS)
        assertThat(RoomController.pollIntervalMs(pushEvents = true, isLog = false))
            .isEqualTo(RoomController.BACKSTOP_POLL_MS)
    }

    @Test
    fun `RoomProtocol encodes groups state and parses change_events flag`() {
        val req = JSONObject(RoomProtocol.state(7, "room-1"))
        assertThat(req.getString("method")).isEqualTo("groups.state")
        assertThat(req.getJSONObject("params").getString("room_id")).isEqualTo("room-1")
        assertThat(RoomProtocol.changeEvents(JSONObject("""{"change_events":true}"""))).isTrue()
        assertThat(RoomProtocol.changeEvents(JSONObject("""{"change_events":false}"""))).isFalse()
        assertThat(RoomProtocol.changeEvents(null)).isFalse()
    }
}
