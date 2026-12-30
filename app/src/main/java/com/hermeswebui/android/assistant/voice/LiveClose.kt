package com.hermeswebui.android.assistant.voice

/**
 * Why the server ended the connection, as far as it decides what to do next. Everything but [DROPPED] and
 * [STALE_HANDLE] would be refused the same way again, so retrying only hides the reason from the caller.
 */
enum class LiveClose(val reason: VoiceEndReason, val notice: String) {
    DROPPED(VoiceEndReason.NETWORK, "연결이 끊겼어요."),
    STALE_HANDLE(VoiceEndReason.NETWORK, "연결이 끊겼어요."),
    // The limit is each model's own: another one still answers.
    QUOTA(VoiceEndReason.QUOTA, "이 음성 모델의 사용 한도를 다 썼어요. 음성 설정에서 다른 모델을 고르면 통화할 수 있어요."),
    KEY_REFUSED(VoiceEndReason.KEY_REFUSED, "Gemini 키가 맞지 않아요. 음성 설정에서 키를 확인해 주세요."),
    MODEL_REFUSED(VoiceEndReason.ERROR, "고른 음성 모델을 쓸 수 없어요. 음성 설정에서 다른 모델을 골라 주세요.");

    companion object {
        private fun String.has(vararg words: String) = words.any { contains(it, ignoreCase = true) }

        /** Reads [LiveSocket]'s close report: the close code or HTTP status, then the server's own words. */
        fun of(report: String?): LiveClose {
            val text = report.orEmpty()
            return when {
                text.has("session not found") -> STALE_HANDLE
                text.has("quota", "RESOURCE_EXHAUSTED", "resource has been exhausted") || text.endsWith(" 429") -> QUOTA
                text.has("API key", "API_KEY", "unregistered callers", "PERMISSION_DENIED", "UNAUTHENTICATED") ||
                    text.endsWith(" 401") || text.endsWith(" 403") -> KEY_REFUSED
                text.has("is not found for API version", "not supported for bidiGenerateContent", "for this model") -> MODEL_REFUSED
                else -> DROPPED
            }
        }
    }
}
