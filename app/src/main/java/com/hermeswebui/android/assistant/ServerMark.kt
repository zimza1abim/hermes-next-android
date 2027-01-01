package com.hermeswebui.android.assistant

import android.content.Context
import com.hermeswebui.android.core.security.sha256Hex
import com.hermeswebui.android.data.SettingsRepository

/** Which server something kept on the phone came from, without naming its address. */
internal object ServerMark {
    fun of(url: String?): String? = url?.trim()?.trimEnd('/')?.lowercase()?.takeIf { it.isNotEmpty() }?.let { address ->
        sha256Hex(address).take(16)
    }

    fun current(context: Context): String? = of(SettingsRepository(context).getSettings("", "").serverUrl)
}
