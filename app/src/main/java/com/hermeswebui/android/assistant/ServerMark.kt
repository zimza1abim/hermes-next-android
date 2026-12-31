package com.hermeswebui.android.assistant

import android.content.Context
import com.hermeswebui.android.data.SettingsRepository
import java.security.MessageDigest

/** Which server something kept on the phone came from, without naming its address. */
internal object ServerMark {
    fun of(url: String?): String? = url?.trim()?.trimEnd('/')?.lowercase()?.takeIf { it.isNotEmpty() }?.let { address ->
        MessageDigest.getInstance("SHA-256").digest(address.toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it) }
    }

    fun current(context: Context): String? = of(SettingsRepository(context).getSettings("", "").serverUrl)
}
