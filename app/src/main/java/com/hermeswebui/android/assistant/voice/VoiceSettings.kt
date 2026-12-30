package com.hermeswebui.android.assistant.voice

enum class VoiceGender(val label: String) { FEMALE("여성"), MALE("남성"), NEUTRAL("중성") }

/** Who a Korean voice sounds like, as Google describes it. */
data class KoreanVoice(val gender: VoiceGender, val age: Int, val busan: Boolean = false)

/**
 * The voices the app offers — the ones `tools/spike_04_voices.py` measured changing the audio on the
 * free key. An unknown name still returns audio, so a free-text field would lie about which voice the
 * user is hearing; a fixed list is the only honest control.
 *
 * Numbers are the final sweep's median F0 (`tools/spike_04_report.txt`), ordered high to low. `Iapetus`
 * is absent on purpose: its timbre fingerprint matched Fenrir's, so it is a fallback, not a voice. The
 * settings screen shows a coarse band rather than the Hz, because F0 moves 10-20 Hz between runs.
 *
 * Those with [korean] are from Google's own list (`GET /v1beta/voices?type=prebuilt`, 2026-12-30): every
 * Korean female and neutral voice, and five male ones. Only some models have them ([LiveModel.koreanVoices]).
 */
enum class Voice(val id: String, val label: String, val pitchHz: Int = 0, val korean: KoreanVoice? = null) {
    ACHERNAR("Achernar", "아케르나르", 274),
    LAOMEDEIA("Laomedeia", "라오메데이아", 233),
    DESPINA("Despina", "데스피나", 220),
    AUTONOE("Autonoe", "아우토노에", 208),
    SADACHBIA("Sadachbia", "사다크비아", 205),
    LEDA("Leda", "레다", 204),
    SULAFAT("Sulafat", "술라파트", 203),
    UMBRIEL("Umbriel", "움브리엘", 202),
    CALLIRRHOE("Callirrhoe", "칼리로에", 200),
    KORE("Kore", "코레", 199),
    ZEPHYR("Zephyr", "제피르", 199),
    VINDEMIATRIX("Vindemiatrix", "빈데미아트릭스", 195),
    AOEDE("Aoede", "아오이데", 187),
    ERINOME("Erinome", "에리노메", 185),
    RASALGETHI("Rasalgethi", "라살게티", 179),
    SCHEDAR("Schedar", "셰다르", 166),
    ORUS("Orus", "오루스", 155),
    ZUBENELGENUBI("Zubenelgenubi", "주베넬게누비", 145),
    PULCHERRIMA("Pulcherrima", "풀케리마", 139),
    GACRUX("Gacrux", "가크룩스", 133),
    ACHIRD("Achird", "아치르드", 131),
    FENRIR("Fenrir", "펜리르", 128),
    PUCK("Puck", "퍽", 120),
    ENCELADUS("Enceladus", "엔켈라두스", 119),
    CHARON("Charon", "카론", 116),
    ALGIEBA("Algieba", "알기에바", 116),
    ALNILAM("Alnilam", "알닐람", 108),
    SADALTAGER("Sadaltager", "사달타거", 97),
    ALGENIB("Algenib", "알게니브", 75),

    KO_ASSISTANT_2("ko-kr-assistant-2", "비서 1", korean = KoreanVoice(VoiceGender.FEMALE, 34, busan = true)),
    KO_ASSISTANT_3("ko-kr-assistant-3", "비서 2", korean = KoreanVoice(VoiceGender.FEMALE, 26)),
    KO_ASSISTANT_6("ko-kr-assistant-6", "비서 3", korean = KoreanVoice(VoiceGender.FEMALE, 51, busan = true)),
    KO_ASSISTANT_7("ko-kr-assistant-7", "비서 4", korean = KoreanVoice(VoiceGender.FEMALE, 44)),
    KO_ASSISTANT_9("ko-kr-assistant-9", "비서 5", korean = KoreanVoice(VoiceGender.FEMALE, 44)),
    KO_ASSISTANT_11("ko-kr-assistant-11", "비서 6", korean = KoreanVoice(VoiceGender.FEMALE, 44)),
    KO_CSAGENT_1("ko-kr-csagent-1", "상담원 1", korean = KoreanVoice(VoiceGender.FEMALE, 29)),
    KO_CSAGENT_3("ko-kr-csagent-3", "상담원 2", korean = KoreanVoice(VoiceGender.FEMALE, 57)),
    KO_CSAGENT_5("ko-kr-csagent-5", "상담원 3", korean = KoreanVoice(VoiceGender.FEMALE, 43)),
    KO_CSAGENT_7("ko-kr-csagent-7", "상담원 4", korean = KoreanVoice(VoiceGender.FEMALE, 53)),
    KO_CSAGENT_9("ko-kr-csagent-9", "상담원 5", korean = KoreanVoice(VoiceGender.FEMALE, 33)),
    KO_CSAGENT_10("ko-kr-csagent-10", "상담원 6", korean = KoreanVoice(VoiceGender.FEMALE, 26)),
    KO_CONCIERGE_1("ko-kr-concierge-1", "안내원 1", korean = KoreanVoice(VoiceGender.FEMALE, 36)),
    KO_CONCIERGE_4("ko-kr-concierge-4", "안내원 2", korean = KoreanVoice(VoiceGender.FEMALE, 25)),
    KO_CONCIERGE_5("ko-kr-concierge-5", "안내원 3", korean = KoreanVoice(VoiceGender.FEMALE, 55)),
    KO_CONCIERGE_8("ko-kr-concierge-8", "안내원 4", korean = KoreanVoice(VoiceGender.FEMALE, 59)),
    KO_CONCIERGE_11("ko-kr-concierge-11", "안내원 5", korean = KoreanVoice(VoiceGender.FEMALE, 50)),
    KO_CONCIERGE_12("ko-kr-concierge-12", "안내원 6", korean = KoreanVoice(VoiceGender.FEMALE, 49)),
    KO_PODCASTER_1("ko-kr-podcaster-1", "진행자 1", korean = KoreanVoice(VoiceGender.FEMALE, 36)),
    KO_PODCASTER_4("ko-kr-podcaster-4", "진행자 2", korean = KoreanVoice(VoiceGender.FEMALE, 41)),
    KO_PODCASTER_5("ko-kr-podcaster-5", "진행자 3", korean = KoreanVoice(VoiceGender.FEMALE, 41)),
    KO_PODCASTER_6("ko-kr-podcaster-6", "진행자 4", korean = KoreanVoice(VoiceGender.FEMALE, 31)),
    KO_PODCASTER_7("ko-kr-podcaster-7", "진행자 5", korean = KoreanVoice(VoiceGender.FEMALE, 36)),
    KO_PODCASTER_12("ko-kr-podcaster-12", "진행자 6", korean = KoreanVoice(VoiceGender.FEMALE, 43)),
    KO_STORYTELLER_2("ko-kr-storyteller-2", "이야기꾼 1", korean = KoreanVoice(VoiceGender.FEMALE, 60)),
    KO_STORYTELLER_4("ko-kr-storyteller-4", "이야기꾼 2", korean = KoreanVoice(VoiceGender.FEMALE, 27)),
    KO_STORYTELLER_6("ko-kr-storyteller-6", "이야기꾼 3", korean = KoreanVoice(VoiceGender.FEMALE, 25)),
    KO_STORYTELLER_7("ko-kr-storyteller-7", "이야기꾼 4", korean = KoreanVoice(VoiceGender.FEMALE, 30)),
    KO_STORYTELLER_9("ko-kr-storyteller-9", "이야기꾼 5", korean = KoreanVoice(VoiceGender.FEMALE, 45)),
    KO_STORYTELLER_11("ko-kr-storyteller-11", "이야기꾼 6", korean = KoreanVoice(VoiceGender.FEMALE, 26)),
    KO_TRAINING_1("ko-kr-training-1", "강사 1", korean = KoreanVoice(VoiceGender.FEMALE, 51)),
    KO_TRAINING_3("ko-kr-training-3", "강사 2", korean = KoreanVoice(VoiceGender.FEMALE, 26)),
    KO_TRAINING_6("ko-kr-training-6", "강사 3", korean = KoreanVoice(VoiceGender.FEMALE, 37)),
    KO_TRAINING_7("ko-kr-training-7", "강사 4", korean = KoreanVoice(VoiceGender.FEMALE, 37)),
    KO_TRAINING_8("ko-kr-training-8", "강사 5", korean = KoreanVoice(VoiceGender.FEMALE, 42)),
    KO_TRAINING_9("ko-kr-training-9", "강사 6", korean = KoreanVoice(VoiceGender.FEMALE, 37)),
    KO_TRAINING_10("ko-kr-training-10", "강사 7", korean = KoreanVoice(VoiceGender.NEUTRAL, 31)),
    KO_TUTOR_2("ko-kr-tutor-2", "선생님 1", korean = KoreanVoice(VoiceGender.FEMALE, 49, busan = true)),
    KO_TUTOR_3("ko-kr-tutor-3", "선생님 2", korean = KoreanVoice(VoiceGender.FEMALE, 33)),
    KO_TUTOR_5("ko-kr-tutor-5", "선생님 3", korean = KoreanVoice(VoiceGender.FEMALE, 43)),
    KO_TUTOR_7("ko-kr-tutor-7", "선생님 4", korean = KoreanVoice(VoiceGender.FEMALE, 26)),
    KO_TUTOR_8("ko-kr-tutor-8", "선생님 5", korean = KoreanVoice(VoiceGender.FEMALE, 33)),
    KO_TUTOR_10("ko-kr-tutor-10", "선생님 6", korean = KoreanVoice(VoiceGender.FEMALE, 34)),
    KO_TECHAGENT_1("ko-kr-techagent-1", "기술 상담 1", korean = KoreanVoice(VoiceGender.FEMALE, 43)),
    KO_TECHAGENT_4("ko-kr-techagent-4", "기술 상담 2", korean = KoreanVoice(VoiceGender.FEMALE, 25, busan = true)),
    KO_TECHAGENT_7("ko-kr-techagent-7", "기술 상담 3", korean = KoreanVoice(VoiceGender.FEMALE, 43)),
    KO_TECHAGENT_8("ko-kr-techagent-8", "기술 상담 4", korean = KoreanVoice(VoiceGender.FEMALE, 49)),
    KO_TECHAGENT_10("ko-kr-techagent-10", "기술 상담 5", korean = KoreanVoice(VoiceGender.FEMALE, 52, busan = true)),
    KO_TECHAGENT_12("ko-kr-techagent-12", "기술 상담 6", korean = KoreanVoice(VoiceGender.FEMALE, 42)),
    KO_ADVISOR_2("ko-kr-advisor-2", "전문가 1", korean = KoreanVoice(VoiceGender.FEMALE, 35)),
    KO_ADVISOR_4("ko-kr-advisor-4", "전문가 2", korean = KoreanVoice(VoiceGender.FEMALE, 42)),
    KO_ADVISOR_6("ko-kr-advisor-6", "전문가 3", korean = KoreanVoice(VoiceGender.FEMALE, 39)),
    KO_ADVISOR_7("ko-kr-advisor-7", "전문가 4", korean = KoreanVoice(VoiceGender.FEMALE, 44)),
    KO_ADVISOR_9("ko-kr-advisor-9", "전문가 5", korean = KoreanVoice(VoiceGender.FEMALE, 32)),
    KO_COMMERCIAL_1("ko-kr-commercial-1", "광고 1", korean = KoreanVoice(VoiceGender.FEMALE, 36)),
    KO_COMMERCIAL_3("ko-kr-commercial-3", "광고 2", korean = KoreanVoice(VoiceGender.FEMALE, 60)),
    KO_COMMERCIAL_6("ko-kr-commercial-6", "광고 3", korean = KoreanVoice(VoiceGender.FEMALE, 29)),
    KO_COMMERCIAL_9("ko-kr-commercial-9", "광고 4", korean = KoreanVoice(VoiceGender.FEMALE, 21, busan = true)),
    KO_COMMERCIAL_11("ko-kr-commercial-11", "광고 5", korean = KoreanVoice(VoiceGender.FEMALE, 37)),
    KO_COMMERCIAL_12("ko-kr-commercial-12", "광고 6", korean = KoreanVoice(VoiceGender.FEMALE, 23)),
    KO_STORYTELLER_3("ko-kr-storyteller-3", "이야기꾼 7", korean = KoreanVoice(VoiceGender.MALE, 23)),
    KO_STORYTELLER_8("ko-kr-storyteller-8", "이야기꾼 8", korean = KoreanVoice(VoiceGender.MALE, 33)),
    KO_STORYTELLER_12("ko-kr-storyteller-12", "이야기꾼 9", korean = KoreanVoice(VoiceGender.MALE, 49)),
    KO_TUTOR_9("ko-kr-tutor-9", "선생님 7", korean = KoreanVoice(VoiceGender.MALE, 38)),
    KO_ADVISOR_1("ko-kr-advisor-1", "전문가 6", korean = KoreanVoice(VoiceGender.MALE, 38));

    /** Who it sounds like, or three coarse bands, which is as much as a measurement supports on a phone speaker. */
    val detail: String get() = when {
        korean != null -> "${korean.gender.label} · ${korean.age / 10 * 10}대" + if (korean.busan) " · 부산말" else ""
        pitchHz >= 185 -> "높은 편"
        pitchHz >= 140 -> "중간"
        else -> "낮은 편"
    }

    /** This voice, or for a model without it the nearest one every model has: an unknown name is spoken in just any voice, or not at all. */
    fun on(model: LiveModel): Voice = when {
        korean == null || model.koreanVoices -> this
        korean.gender == VoiceGender.MALE -> CHARON
        else -> DEFAULT
    }

    companion object {
        /** Null for a name the server does not offer; the settings screen never lets one be typed. */
        fun fromId(id: String?): Voice? = entries.firstOrNull { it.id == id }

        val DEFAULT: Voice = KORE

        /** The voices every model has, and the Korean ones. */
        val COMMON: List<Voice> = entries.filter { it.korean == null }
        val KOREAN: List<Voice> = entries.filter { it.korean != null }

        /** The six the plan verified first, kept for the settings screen's short list. */
        val VERIFIED: List<Voice> = listOf(KORE, ZEPHYR, LEDA, AOEDE, CHARON, PUCK)
    }
}

/**
 * The languages a call may speak.
 *
 * The six defaults are the ones the plan supports out of the box. Anything else is reachable through
 * [CUSTOM] with a BCP-47 code, so the list never becomes a wall.
 */
enum class VoiceLanguage(val code: String, val label: String, val native: String) {
    KOREAN("ko-KR", "한국어", "한국어"),
    ENGLISH("en-US", "영어", "English"),
    JAPANESE("ja-JP", "일본어", "日本語"),
    SPANISH("es-ES", "스페인어", "Español"),
    FRENCH("fr-FR", "프랑스어", "Français"),
    GERMAN("de-DE", "독일어", "Deutsch"),
    CUSTOM("", "직접 입력", "");

    companion object {
        fun fromId(id: String?): VoiceLanguage = entries.firstOrNull { it.name == id } ?: KOREAN

        /** `ko`, `ko-kr`, `zh-Hant-TW` → `ko-KR`, `ko-KR`, `zh-Hant-TW`; null when it is not a code. */
        fun normalize(raw: String): String? {
            val trimmed = raw.trim()
            if (!Regex("^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$").matches(trimmed)) return null
            val parts = trimmed.split('-')
            // A bare tag ("ko") is valid BCP-47 but the Live API is documented with region tags; the six
            // defaults expand to the variant we know works, anything else is passed through as typed.
            if (parts.size == 1) {
                val known = entries.firstOrNull { it.code.startsWith(parts[0].lowercase() + "-", ignoreCase = true) }
                if (known != null) return known.code
            }
            return parts.mapIndexed { index, part ->
                when {
                    index == 0 -> part.lowercase()
                    part.length == 2 -> part.uppercase()
                    else -> part.replaceFirstChar { it.uppercase() }
                }
            }.joinToString("-")
        }
    }
}

/**
 * The live models a call was made with, newest first; each was run with this app's own setup. The ones that
 * only translate or write down, speak English only, or are not reached over this socket are not offered.
 */
enum class LiveModel(
    val id: String,
    val label: String,
    /** Takes the earlier chat as turns. A model that refuses them reads it in its instructions. */
    val takesHistory: Boolean = true,
    /** `thinkingConfig.thinkingLevel`, for a model that will not start without one. */
    val thinking: String? = null,
    /** Speaks with [Voice.KOREAN]. 3.8 Live took their names and used another voice. */
    val koreanVoices: Boolean = false,
) {
    GEMINI_LIVE_1("gemini-live-1", "Live 1", takesHistory = false),
    GEMINI_4_LIVE("gemini-4-live", "4 Live", koreanVoices = true),
    GEMINI_3_8_LIVE("gemini-3.8-live", "3.8 Live"),
    GEMINI_3_8_THINKING("gemini-3.8-live-extended-thinking", "3.8 Live 추론", thinking = "low"),
    GEMINI_3_1_FLASH("gemini-3.1-flash-live-preview", "3.1 Flash Live");

    companion object {
        fun fromId(id: String?): LiveModel = entries.firstOrNull { it.id == id } ?: GEMINI_3_8_LIVE

        val DEFAULT: LiveModel = GEMINI_3_8_LIVE
    }
}

/** A tone of voice. [CUSTOM] uses the user's own words instead of a preset text. */
enum class PersonaPreset(val id: String, val label: String) {
    WARM("warm", "다정·애교"),
    CALM("calm", "차분한 비서"),
    FRIEND("friend", "친구처럼"),
    CUSTOM("custom", "직접 쓰기");

    companion object {
        fun fromId(id: String?): PersonaPreset = entries.firstOrNull { it.id == id } ?: WARM
    }
}

/** A tone setting: which preset, how strong (0..3), and — for [PersonaPreset.CUSTOM] — the user's words. */
data class Persona(
    val preset: PersonaPreset = PersonaPreset.WARM,
    val warmth: Int = 2,
    val custom: String = "",
) {
    init {
        require(warmth in 0..3) { "warmth must be 0..3, was $warmth" }
    }

    companion object {
        val DEFAULT = Persona()
        const val MIN_WARMTH = 0
        const val MAX_WARMTH = 3
    }
}

/** A bot's own voice and tone; a bot without an override uses the app-wide settings. */
data class BotVoice(val voice: Voice, val persona: Persona)

/**
 * What a call runs with. [perBot] is keyed by the bot's profile name (`atlas`, `nova`, ...), which is
 * how the chat screen already identifies the bot the call starts from.
 */
data class VoiceSettings(
    val model: LiveModel = LiveModel.DEFAULT,
    /** How fast the bot speaks: 1.0 is the model's own pace, 0.7 slow, 1.5 quick. */
    val speed: Float = 1.0f,
    val voice: Voice = Voice.DEFAULT,
    val persona: Persona = Persona.DEFAULT,
    val handOff: Boolean = true,
    val subtitles: Boolean = true,
    val speakerOn: Boolean = true,
    val perBot: Map<String, BotVoice> = emptyMap(),
    /** The language the bot answers in; recognition follows what the speaker actually says. */
    val language: VoiceLanguage = VoiceLanguage.KOREAN,
    /** A BCP-47 code, used only when [language] is [VoiceLanguage.CUSTOM]. */
    val customLanguage: String = "",
    /**
     * 통화에서 봇이 자신을 부르는 이름. 봇 프로필 이름이 없는 기본 프로필에서 통화를 걸면 예전엔
     * "헤르메스의 음성 비서"로 시작했다. 비어 있으면 그 문장 그대로 쓴다.
     */
    val assistantName: String = "",
) {
    /** What goes into `speechConfig.languageCode`; falls back to Korean rather than sending garbage. */
    fun languageCode(): String = when (language) {
        VoiceLanguage.CUSTOM -> VoiceLanguage.normalize(customLanguage) ?: VoiceLanguage.KOREAN.code
        else -> language.code
    }

    /** 통화에서 봇이 자신을 부를 이름: 봇 프로필 이름이 먼저, 없으면 설정에 적은 이름. */
    fun nameFor(bot: String?): String? =
        bot?.trim()?.takeIf { it.isNotBlank() } ?: assistantName.trim().takeIf { it.isNotBlank() }

    /** The voice picked for this bot; the override wins, otherwise the app-wide setting. */
    fun pickedFor(bot: String?): Voice = bot?.let { perBot[it]?.voice } ?: voice

    /** The voice this bot is called with: the picked one, as far as [model] has it. */
    fun voiceFor(bot: String?): Voice = pickedFor(bot).on(model)

    /** The tone this bot is called with. */
    fun personaFor(bot: String?): Persona = bot?.let { perBot[it]?.persona } ?: persona

    companion object {
        const val MIN_SPEED = 0.7f
        const val MAX_SPEED = 1.5f

        /** The speeds the settings screen offers; the server's own pace is in the middle. */
        val SPEEDS: List<Float> = listOf(0.7f, 0.85f, 1.0f, 1.15f, 1.3f, 1.5f)
    }
}
