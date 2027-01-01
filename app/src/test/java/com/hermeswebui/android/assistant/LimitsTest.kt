package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import java.time.Instant
import org.json.JSONObject
import org.junit.Test

class LimitsTest {
    private val now = Instant.parse("2027-01-01T10:00:00Z")
    private val options = JSONObject("""{"provider":"openai-codex","model":"m","providers":[
        {"slug":"openai-codex","name":"ChatGPT","usage":{"windows":[{"label":"5h","used_percent":94,"resets_at":"2027-01-01T11:22:00+00:00","scope":"account"},{"label":"Week","used_percent":40,"resets_at":null,"scope":"account"},{"label":"Big","used_percent":100,"scope":"model"}]}},
        {"slug":"opencode-go","name":"OpenCode Go","usage":{"on_demand":true}},{"slug":"gemini","name":"Gemini"},{"slug":"old","name":"Old","usage":{"last_known":{"windows":[{"label":"d","used_percent":10.5}]}}},{"slug":"out","name":"Out","authenticated":false}]}""")
    private val asked = JSONObject("""{"providers":[{"slug":"opencode-go","name":"OpenCode Go","usage":{"on_demand":true,"unavailable":false,"windows":[{"label":"Rolling","used_percent":29}]}}]}""")

    @Test
    fun `what is left is read for each provider, also from those that only tell when asked`() {
        val limits = LimitProtocol.limits(options, asked, 5)!!
        assertThat(limits.limits.map { it.name to it.tightest?.left }).containsExactly("ChatGPT" to 6, "OpenCode Go" to 71, "Gemini" to null, "Old" to 89).inOrder()
        assertThat(LimitProtocol.limits(options, null, 5)!!.limits[1].tightest).isNull()
        assertThat(LimitProtocol.limits(null, asked, 5)).isNull()
    }

    @Test
    fun `only the bot's own provider warns, and only when little is left`() {
        val limits = LimitProtocol.limits(options, asked, 5)!!
        assertThat(LimitProtocol.nearly(limits, now)?.words).isEqualTo("ChatGPT 한도 6% 남음 · 1시간 22분 뒤 채워져요")
        assertThat(LimitProtocol.nearly(limits.copy(provider = "opencode-go"), now)?.words).isNull()
        assertThat(LimitProtocol.nearly(limits.copy(provider = "gemini"), now)?.words).isNull()
        // It was filled up since it was read.
        assertThat(LimitProtocol.nearly(limits, Instant.parse("2027-01-01T12:00:00Z"))?.words).isNull()
        val none = limits.copy(limits = listOf(ProviderLimit("openai-codex", "ChatGPT", listOf(LimitWindow("w", 100.0, null)))))
        assertThat(LimitProtocol.nearly(none, now)?.words).isEqualTo("ChatGPT 한도를 다 썼어요")
        assertThat(listOf(30L, 60 * 45L, 7200L, 86_400L * 3 + 60).map { LimitProtocol.until(now.plusSeconds(it), now) }).containsExactly("곧", "45분 뒤", "2시간 뒤", "3일 뒤").inOrder()
    }

    @Test
    fun `the providers are asked once in a while and when somebody wants to know`() {
        var time = 1_000_000L
        val calls = mutableListOf<JSONObject>()
        val limits = LimitsController({ _, params, done -> calls += params; done(AssistantFrame.Reply(1, result = if (params.has("picker_usage")) asked else options)) }, { _, then -> then() }, { time })
        limits.read("nova")
        limits.read("nova")
        assertThat(calls).hasSize(4)
        assertThat(limits.view.value["nova"]!!.limits[1].tightest!!.left).isEqualTo(71)
        limits.read("nova", anew = true)
        assertThat(calls).hasSize(8)
        time += 11 * 60_000
        limits.read("nova")
        assertThat(calls).hasSize(12)
    }

    @Test
    fun `a provider the server had nothing of yet is asked again, once`() {
        val waiting = mutableListOf<() -> Unit>()
        var answer = JSONObject("""{"provider":"go","providers":[{"slug":"go","name":"Go","usage":null}]}""")
        var asked = 0
        val limits = LimitsController({ _, params, done -> if (!params.has("picker_usage")) asked++; done(AssistantFrame.Reply(1, result = if (params.has("picker_usage")) JSONObject("""{"providers":[]}""") else answer)) }, { _, then -> waiting += then }, { 1_000_000 })
        limits.read("nova")
        assertThat(limits.view.value["nova"]!!.limits.single().tightest).isNull()
        answer = JSONObject("""{"provider":"go","providers":[{"slug":"go","name":"Go","usage":{"windows":[{"label":"Monthly","used_percent":93.0,"resets_at":"2027-01-04T09:46:00+00:00","scope":"account"}]}}]}""")
        waiting.removeAt(0)()
        assertThat(LimitProtocol.nearly(limits.view.value["nova"], now)?.words).isEqualTo("Go 이번 달 한도 7% 남음 · 2일 뒤 채워져요")
        assertThat(waiting).isEmpty()
        assertThat(asked).isEqualTo(2)
        // Its model was changed to one of another provider: that one's limit is not its own any more.
        limits.moved("nova", "codex")
        assertThat(LimitProtocol.nearly(limits.view.value["nova"], now)?.words).isNull()
        limits.moved("luna", "codex")
        assertThat(limits.view.value.keys).containsExactly("nova")
        limits.read("nova", anew = true)
        assertThat(asked).isEqualTo(3)
    }

    @Test
    fun `spare models keep what the app does not know of them`() {
        val config = JSONObject("""{"model":"x","fallback_providers":[{"provider":"custom","model":"a","base_url":"http://127.0.0.1:1/v1","key_env":"K"},{"provider":"gemini","model":"b"}]}""")
        val spares = SpareModel.read(config)!!
        assertThat(spares.map { it.key }).containsExactly("custom/a", "gemini/b").inOrder()
        val body = SpareModel.write(moved(spares, 0, 1) + SpareModel.of(AssistantModel("openai-codex", "c")))
        val rows = body.getJSONObject("config").getJSONArray("fallback_providers")
        assertThat(body.getJSONObject("config").length()).isEqualTo(1)
        assertThat(rows.getJSONObject(1).getString("key_env")).isEqualTo("K")
        assertThat(rows.getJSONObject(2).toString()).isEqualTo(JSONObject("""{"provider":"openai-codex","model":"c"}""").toString())
        assertThat(SpareModel.read(JSONObject("{}"))).isEmpty()
        assertThat(SpareModel.read(null)).isNull()
        assertThat(SpareModel.read(JSONObject("""{"fallback_providers":{"provider":"a","model":"b"}}"""))).isNull()
        assertThat(SpareModel.same(spares, SpareModel.read(JSONObject("""{"fallback_providers":[{"key_env":"K","model":"a","base_url":"http://127.0.0.1:1/v1","provider":"custom"},{"model":"b","provider":"gemini"}]}"""))!!)).isTrue()
        assertThat(SpareModel.same(spares, moved(spares, 0, 1))).isFalse()
        assertThat(SpareModel.read(JSONObject("""{"fallback_providers":["odd"]}"""))).isNull()
    }

    @Test
    fun `that little is left is said once, that nothing is once more, and then not before it is filled up`() {
        val now = Instant.parse("2027-01-01T10:00:00Z"); val full = Instant.parse("2027-01-04T10:00:00Z")
        val little = NearlyUsedUp("codex/weekly", empty = false, full, "")
        val told = LimitTold.of(little, now)
        assertThat(told.covers(little, now.plusSeconds(3_600))).isTrue()
        assertThat(told.covers(little.copy(empty = true), now.plusSeconds(3_600))).isFalse()
        assertThat(LimitTold.of(little.copy(empty = true), now).covers(little, now.plusSeconds(3_600))).isTrue()
        assertThat(told.covers(little, full)).isFalse()
        // Without a time it is not kept quiet for good.
        val open = LimitTold.of(little.copy(resetsAt = null), now)
        assertThat(open.covers(little, now.plusSeconds(23 * 3_600))).isTrue()
        assertThat(open.covers(little, now.plusSeconds(25 * 3_600))).isFalse()
    }
}
