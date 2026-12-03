package com.hermeswebui.android.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.IOException
import java.security.GeneralSecurityException

class EncryptedPrefsFactoryTest {
    @Test
    fun `createWithFallback retries once on transient keystore failure and returns recovered prefs`() {
        var attempts = 0
        val expected = InMemorySharedPreferences().apply {
            edit().putString("k", "v").apply()
        }
        val actual = EncryptedPrefsFactory.createWithFallback("test_prefs") {
            attempts++
            if (attempts == 1) throw GeneralSecurityException("transient keystore error")
            expected
        }
        assertThat(attempts).isEqualTo(2)
        assertThat(actual).isSameInstanceAs(expected)
        assertThat(actual.getString("k", null)).isEqualTo("v")
    }

    @Test
    fun `createWithFallback falls back to in-memory prefs after repeated failures without throwing`() {
        var attempts = 0
        val fallback = EncryptedPrefsFactory.createWithFallback("test_prefs") {
            attempts++
            throw IOException("corrupted keyset")
        }
        assertThat(attempts).isEqualTo(2)
        assertThat(fallback).isInstanceOf(InMemorySharedPreferences::class.java)
        assertThat(fallback.getString("missing", "default")).isEqualTo("default")
        fallback.edit().putString("temp", "ok").apply()
        assertThat(fallback.getString("temp", null)).isEqualTo("ok")
    }
}
