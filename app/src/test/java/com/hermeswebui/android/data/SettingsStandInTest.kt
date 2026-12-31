package com.hermeswebui.android.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test

class SettingsStandInTest {
    /** The real settings, as far as this is concerned: anything that is not the stand-in. */
    private class Real(private val inner: SharedPreferences = InMemorySharedPreferences()) : SharedPreferences by inner

    private val context: Context = object : ContextWrapper(null) { override fun getApplicationContext(): Context = this }
    private var now = 1_000L
    private var opens = 0

    @Before @After
    fun fresh() = SettingsRepository.resetCacheForTest()

    private fun open(real: SharedPreferences?) = SettingsRepository.sharedPrefs(context, { _, _ -> opens++; real ?: InMemorySharedPreferences() }) { now }

    @Test
    fun `settings that could not be opened are tried again, and get what was set meanwhile`() {
        val real = Real().apply { edit().putString("kept", "old").putString("server", "before").apply() }
        open(null).edit().putString("server", "typed").putBoolean("on", true).apply()
        // Not with every look: each try is slow.
        now += 1_000
        assertThat(open(real).getString("server", null)).isEqualTo("typed")
        assertThat(opens).isEqualTo(1)
        now += 60_000
        val opened = open(real)
        assertThat(opened).isSameInstanceAs(real)
        assertThat(opened.getString("kept", null)).isEqualTo("old")
        assertThat(opened.getString("server", null)).isEqualTo("typed")
        assertThat(opened.getBoolean("on", false)).isTrue()
        now += 60_000
        assertThat(open(null)).isSameInstanceAs(real)
        assertThat(opens).isEqualTo(2)
    }
}
