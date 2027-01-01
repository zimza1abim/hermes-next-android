package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.Test

class RoomUploadsTest {
    private val calls = mutableListOf<Pair<JSONObject, (AssistantFrame.Reply?) -> Unit>>()
    private val uploads = RoomUploads { method, params, done -> check(method == "groups.attachment.upload"); calls += params to done }
    private val room = RoomRow("r1", "회의", emptyList(), 1.0, profile = "nova")
    private fun file(name: String = "a.pdf", mime: String = "application/pdf", size: Long = 10) = RoomFileBytes(name, mime, "QUJD", size, null)
    private val receipt = """{"attachment_id":"at1","kind":"pdf","name":"a.pdf","mime":"application/pdf","size":3,"sha256":"x","state":"stored","created_at":1.5,"idempotent":false}"""

    @Test
    fun `a file goes up when it is picked and the message only names it`() {
        uploads.of(room)
        assertThat(uploads.add("u1", file())).isNull()
        assertThat(calls.single().first.toString()).isEqualTo(JSONObject("""{"room_id":"r1","profile":"nova","upload_id":"u1","kind":"pdf","name":"a.pdf","mime":"application/pdf","data_base64":"QUJD"}""").toString())
        assertThat(uploads.settled).isFalse()
        calls.single().second(AssistantFrame.Reply(1, result = JSONObject(receipt)))
        assertThat(uploads.settled).isTrue()
        val payload = JSONObject(RoomProtocol.send(7, "r1", "e", "봐 줘", "nova", uploads.take())).getJSONObject("params").getJSONObject("payload")
        assertThat(payload.getJSONArray("attachments").getJSONObject(0).toString()).isEqualTo(JSONObject("""{"attachment_id":"at1","kind":"pdf","name":"a.pdf","mime":"application/pdf","size":3}""").toString())
        assertThat(uploads.files.value).isEmpty()
    }

    @Test
    fun `one that was not taken holds the message until it is taken out`() {
        uploads.of(room)
        uploads.add("u1", file())
        calls.single().second(AssistantFrame.Reply(1, errorCode = 1))
        assertThat(uploads.files.value.single().failed).isTrue()
        assertThat(uploads.settled).isFalse()
        uploads.remove("u1")
        assertThat(uploads.settled).isTrue()
    }

    @Test
    fun `files go up one after another`() {
        uploads.of(room)
        listOf("u1", "u2", "u3").forEach { uploads.add(it, file("$it.pdf")) }
        assertThat(calls.map { it.first.getString("upload_id") }).containsExactly("u1")
        uploads.remove("u2")
        calls[0].second(AssistantFrame.Reply(1, result = JSONObject(receipt)))
        assertThat(calls.map { it.first.getString("upload_id") }).containsExactly("u1", "u3").inOrder()
        // One that did not get there holds up no other.
        uploads.add("u4", file())
        calls[1].second(null)
        assertThat(calls.last().first.getString("upload_id")).isEqualTo("u4")
        assertThat(uploads.files.value.map { it.failed }).containsExactly(false, true, false).inOrder()
    }

    @Test
    fun `too many, too much and the files of another group stay behind`() {
        assertThat(uploads.add("u", file())).isNotNull()
        uploads.of(room)
        repeat(RoomUploads.MOST) { assertThat(uploads.add("u$it", file())).isNull() }
        assertThat(uploads.add("more", file())).contains("8개")
        uploads.of(room.copy(id = "r2"))
        assertThat(uploads.files.value).isEmpty()
        // An answer for the room before brings nothing back.
        calls.first().second(AssistantFrame.Reply(1, result = JSONObject(receipt)))
        assertThat(uploads.files.value).isEmpty()
        uploads.add("big", file(size = 20_000_000))
        assertThat(uploads.add("big2", file(size = 20_000_000))).contains("너무 커요")
        assertThat(listOf("image/png", "application/pdf", "text/plain").map(RoomUploads::kind)).containsExactly("image", "pdf", "file").inOrder()
    }
}
