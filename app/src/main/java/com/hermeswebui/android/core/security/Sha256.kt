package com.hermeswebui.android.core.security

import java.security.MessageDigest

/** The SHA-256 of [text] as lowercase hex: a name for something kept on the phone that does not give away what it is for. */
internal fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
