package com.hermeswebui.android.assistant.voice

/** Main-owned connection epochs; validate queued worker callbacks at delivery time. */
internal class VoiceEventGate(private val post: (() -> Unit) -> Unit) {
    private var generation = 0L
    fun invalidate() { generation++ }
    fun token(): Long = generation
    fun deliver(token: Long, action: () -> Unit) {
        post { if (token == generation) action() }
    }
}
