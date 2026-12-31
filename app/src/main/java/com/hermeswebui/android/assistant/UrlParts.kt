package com.hermeswebui.android.assistant

import java.net.URLDecoder
import java.net.URLEncoder

/** [value] as one part of an address. */
internal fun urlEncoded(value: String): String = URLEncoder.encode(value, "UTF-8")

/** [value] with its percent signs read, or null when they make no sense; a plus stays a plus, as in a file's name. */
internal fun percentDecoded(value: String): String? = runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrNull()
