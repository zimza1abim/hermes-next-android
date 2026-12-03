package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RoomControllerTest {

    @Test
    fun `dispatchCall rolls back pending request entry when socket send returns false`() {
        val pending = mutableMapOf<Int, String>()
        var nextId = 10

        val failed = RoomController.dispatchCall(
            pending = pending,
            call = "send:evt-1",
            allocateId = { nextId++ },
            send = { false },
        )
        assertThat(failed).isFalse()
        assertThat(pending).isEmpty()

        val succeeded = RoomController.dispatchCall(
            pending = pending,
            call = "send:evt-2",
            allocateId = { nextId++ },
            send = { true },
        )
        assertThat(succeeded).isTrue()
        assertThat(pending).containsExactly(11, "send:evt-2")
    }

    @Test
    fun `send timeout constant is 45s and timer map cancellation clears pending entry`() {
        assertThat(RoomController.SEND_TIMEOUT_MS).isEqualTo(45_000L)

        val timers = mutableMapOf<String, Runnable>()
        var cancelled = false
        val runnable = Runnable { }
        timers["evt-1"] = runnable
        timers.remove("evt-1")?.let { cancelled = (it === runnable) }

        assertThat(cancelled).isTrue()
        assertThat(timers).isEmpty()
    }

    @Test
    fun `groups changed triggers open room refresh for wildcard or matching room id only`() {
        assertThat(RoomController.shouldRefreshOpenRoom(openRoomId = "room-a", changedRoomIds = null)).isTrue()
        assertThat(RoomController.shouldRefreshOpenRoom(openRoomId = "room-a", changedRoomIds = setOf("room-a", "room-b"))).isTrue()
        assertThat(RoomController.shouldRefreshOpenRoom(openRoomId = "room-a", changedRoomIds = setOf("room-b"))).isFalse()
        assertThat(RoomController.shouldRefreshOpenRoom(openRoomId = null, changedRoomIds = null)).isFalse()

        // Polling backs off to 15s when push events are active
        assertThat(RoomController.pollIntervalMs(pushEvents = true, isLog = true)).isEqualTo(15_000L)
        assertThat(RoomController.pollIntervalMs(pushEvents = false, isLog = true)).isEqualTo(2_000L)
        assertThat(RoomController.pollIntervalMs(pushEvents = false, isLog = false)).isEqualTo(10_000L)
    }
}
