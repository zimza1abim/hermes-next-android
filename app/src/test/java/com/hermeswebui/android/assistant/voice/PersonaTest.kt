package com.hermeswebui.android.assistant.voice

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** AC-15..AC-17: every preset keeps the rules, the order is fixed, per-bot overrides win. */
class PersonaTest {

    private val presets = PersonaPreset.entries

    @Test
    fun `every preset and strength keeps all four rules`() {
        for (preset in presets) {
            for (warmth in Persona.MIN_WARMTH..Persona.MAX_WARMTH) {
                val text = PersonaBuilder.instructions("하늘", "서버 봇", Persona(preset, warmth, "느긋하게"), handOff = true)
                PersonaBuilder.ALWAYS_RULES.forEach { rule ->
                    assertThat(text).contains(rule)
                }
                assertThat(text).contains("말투 강도 $warmth/3")
            }
        }
    }

    @Test
    fun `the time is there to answer with, before the language rule, and small talk is ruled out without examples`() {
        val text = PersonaBuilder.instructions("하늘", null, Persona.DEFAULT, clock = "지금은 20:14.")
        assertThat(text.indexOf("지금은 20:14.")).isGreaterThan(text.indexOf(PersonaBuilder.HANDOFF_RULE))
        assertThat(text.indexOf("지금은 20:14.")).isLessThan(text.indexOf(PersonaBuilder.languageRule(VoiceLanguage.KOREAN)))
        assertThat(text).contains("말을 채우지 않아요")
        // The model said the phrases it was shown as the ones to avoid.
        listOf("오늘 하루도 고생했어", "어떻게 시작했어", "먹었어").forEach { assertThat(text).doesNotContain(it) }
    }

    @Test
    fun `a bot knows its own name, what it is for and its own instructions`() {
        val settings = VoiceSettings(perBot = mapOf("nova" to BotVoice(Voice.PUCK, Persona(PersonaPreset.CALM, 1))))
        val text = PersonaBuilder.instructionsFor("nova", settings, name = "노바", role = "서버를 돌봐요", soul = "너는 꼼꼼한 서버지기다. 사용자를 대장이라고 부른다.")
        assertThat(text).startsWith("너는 노바, Hermes의 음성 비서예요.\n네가 맡은 일: 서버를 돌봐요\n\n")
        // Its tone is still found by its id, though it is called by its name.
        assertThat(text).contains("차분하고 정확한 비서")
        assertThat(text).contains("너 자신의 지침")
        assertThat(text.indexOf("사용자를 대장이라고 부른다")).isGreaterThan(text.indexOf("너 자신의 지침"))
        assertThat(text).doesNotContain("이 사람에 대해")
        assertThat(PersonaBuilder.instructionsFor("nova", settings, soul = "가".repeat(9_000)).count { it == '가' }).isLessThan(6_100)
        assertThat(PersonaBuilder.instructionsFor("nova", settings, soul = " ")).doesNotContain("지침")
    }

    @Test
    fun `the assembly order never changes`() {
        val text = PersonaBuilder.instructions("하늘", "서버 봇", Persona(PersonaPreset.WARM, 2), handOff = true)
        val name = text.indexOf("하늘")
        val preset = text.indexOf("따뜻하고 다정한 성격")
        val strength = text.indexOf("말투 강도 2/3")
        val rules = text.indexOf(PersonaBuilder.ALWAYS_RULES.first())
        val handOff = text.indexOf(PersonaBuilder.HANDOFF_RULE)

        assertThat(name >= 0).isTrue()
        assertThat(name < preset).isTrue()
        assertThat(preset < strength).isTrue()
        assertThat(strength < rules).isTrue()
        assertThat(rules < handOff).isTrue()
    }

    @Test
    fun `write-your-own sits in the preset slot, not after the rules`() {
        val text = PersonaBuilder.instructions("하늘", "서버 봇", Persona(PersonaPreset.CUSTOM, 2, "느긋하게"), handOff = true)
        val name = text.indexOf("하늘")
        val custom = text.indexOf("느긋하게")
        val strength = text.indexOf("말투 강도 2/3")
        val rules = text.indexOf(PersonaBuilder.ALWAYS_RULES.first())
        val handOff = text.indexOf(PersonaBuilder.HANDOFF_RULE)

        assertThat(name).isAtLeast(0)
        assertThat(name < custom).isTrue()
        assertThat(custom < strength).isTrue()
        assertThat(strength < rules).isTrue()
        assertThat(rules < handOff).isTrue()
    }

    @Test
    fun `custom words replace the preset text and never remove the rules`() {
        val text = PersonaBuilder.instructions("하늘", null, Persona(PersonaPreset.CUSTOM, 3, "느긋하고 유머 있게, 존댓말로"))
        assertThat(text).contains("느긋하고 유머 있게, 존댓말로")
        assertThat(text).doesNotContain("따뜻하고 다정한 성격")
        PersonaBuilder.ALWAYS_RULES.forEach { assertThat(text).contains(it) }
    }

    @Test
    fun `empty custom text falls back to the warm preset instead of an empty prompt`() {
        val text = PersonaBuilder.instructions(null, null, Persona(PersonaPreset.CUSTOM, 1, "   "))
        assertThat(text).contains("따뜻하고 다정한 성격")
        PersonaBuilder.ALWAYS_RULES.forEach { assertThat(text).contains(it) }
    }

    @Test
    fun `hand-off rule appears only when hand-off is on`() {
        assertThat(PersonaBuilder.instructions("하늘", null, Persona.DEFAULT, handOff = true))
            .contains(PersonaBuilder.HANDOFF_RULE)
        assertThat(PersonaBuilder.instructions("하늘", null, Persona.DEFAULT, handOff = false))
            .doesNotContain(PersonaBuilder.HANDOFF_RULE)
    }

    @Test
    fun `a bot with an override uses its own voice and tone`() {
        val settings = VoiceSettings(
            voice = Voice.KORE,
            persona = Persona(PersonaPreset.WARM, 2),
            perBot = mapOf("atlas" to BotVoice(Voice.PUCK, Persona(PersonaPreset.CALM, 1))),
        )
        assertThat(settings.voiceFor("atlas")).isEqualTo(Voice.PUCK)
        assertThat(settings.personaFor("atlas").preset).isEqualTo(PersonaPreset.CALM)
        assertThat(settings.personaFor("atlas").warmth).isEqualTo(1)

        assertThat(settings.voiceFor("nova")).isEqualTo(Voice.KORE)
        assertThat(settings.personaFor("nova").preset).isEqualTo(PersonaPreset.WARM)
        assertThat(settings.voiceFor(null)).isEqualTo(Voice.KORE)
    }

    @Test
    fun `instructionsFor applies the override of the bot on the call`() {
        val settings = VoiceSettings(
            persona = Persona(PersonaPreset.WARM, 3),
            perBot = mapOf("atlas" to BotVoice(Voice.PUCK, Persona(PersonaPreset.CALM, 0))),
        )
        val atlas = PersonaBuilder.instructionsFor("atlas", settings, role = "서버 봇")
        assertThat(atlas).contains("차분하고 정확한 비서")
        assertThat(atlas).contains("말투 강도 0/3")
        assertThat(atlas).doesNotContain("따뜻하고 다정한 성격")

        val nova = PersonaBuilder.instructionsFor("nova", settings, role = "친구 봇")
        assertThat(nova).contains("따뜻하고 다정한 성격")
        assertThat(nova).contains("말투 강도 3/3")
    }

    @Test
    fun `the voice list is a fixed list and refuses an unknown name`() {
        assertThat(Voice.fromId("Kore")).isEqualTo(Voice.KORE)
        assertThat(Voice.fromId("NoSuchVoice")).isNull()
        assertThat(Voice.fromId(null)).isNull()

        // Every voice here was measured to change the audio (tools/spike_04_voices.py); the invalid name
        // that produced no distinct voice is not in the list.
        // The final sweep (spike_04_report.txt): 29 names changed the audio; Iapetus matched Fenrir and
        // the invalid name produced no voice of its own.
        assertThat(Voice.COMMON).hasSize(29)
        assertThat(Voice.entries.map { it.id }).containsAtLeast("Kore", "Zephyr", "Leda", "Aoede", "Charon", "Puck")
        assertThat(Voice.entries.map { it.id }).doesNotContain("NoSuchVoiceXYZ")
        assertThat(Voice.entries.map { it.id }).doesNotContain("Iapetus")
    }

    @Test
    fun `the Korean voices are every female and neutral one and five male ones, each told apart by its name`() {
        assertThat(Voice.KOREAN.groupingBy { it.korean!!.gender }.eachCount())
            .containsExactly(VoiceGender.FEMALE, 59, VoiceGender.NEUTRAL, 1, VoiceGender.MALE, 5)
        Voice.KOREAN.forEach { assertThat(it.id).matches("ko-kr-[a-z]+-\\d+") }
        assertThat(Voice.entries.map { it.id }).containsNoDuplicates()
        assertThat(Voice.entries.map { it.label }).containsNoDuplicates()
        assertThat(Voice.fromId("ko-kr-assistant-2")!!.detail).isEqualTo("여성 · 30대 · 부산말")
        assertThat(Voice.KORE.detail).isEqualTo("높은 편")
    }

    @Test
    fun `a model without Korean voices is called with one it has, and the picked one is not forgotten`() {
        val picked = VoiceSettings(
            voice = Voice.KO_ASSISTANT_3, model = LiveModel.GEMINI_4_LIVE,
            perBot = mapOf("atlas" to BotVoice(Voice.KO_TUTOR_9, Persona.DEFAULT), "nova" to BotVoice(Voice.PUCK, Persona.DEFAULT)),
        )
        assertThat(picked.voiceFor(null)).isEqualTo(Voice.KO_ASSISTANT_3)
        assertThat(picked.voiceFor("atlas")).isEqualTo(Voice.KO_TUTOR_9)

        LiveModel.entries.filterNot { it.koreanVoices }.also { assertThat(it).hasSize(3) }.forEach { model ->
            val other = picked.copy(model = model)
            assertThat(other.voiceFor(null)).isEqualTo(Voice.KORE)
            assertThat(other.voiceFor("atlas")).isEqualTo(Voice.CHARON)
            assertThat(other.voiceFor("nova")).isEqualTo(Voice.PUCK)
            assertThat(other.pickedFor("atlas")).isEqualTo(Voice.KO_TUTOR_9)
        }
    }

    @Test
    fun `warmth outside 0 to 3 is a programming error, not a silent clamp`() {
        try {
            Persona(PersonaPreset.WARM, 4)
            throw AssertionError("warmth 4 should not be constructible")
        } catch (expected: IllegalArgumentException) {
            assertThat(expected).hasMessageThat().contains("warmth")
        }
    }
}
