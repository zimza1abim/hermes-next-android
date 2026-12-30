package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class BrightnessTest {
    @Test
    fun `the app is as the phone is until light or dark is picked`() {
        listOf(true, false).forEach { phone ->
            assertThat(Brightness.PHONE.isDark(phone)).isEqualTo(phone)
            assertThat(Brightness.LIGHT.isDark(phone)).isFalse()
            assertThat(Brightness.DARK.isDark(phone)).isTrue()
        }
        Brightness.entries.forEach { assertThat(Brightness.byId(it.id)).isEqualTo(it) }
        assertThat(Brightness.byId(null)).isEqualTo(Brightness.PHONE)
        assertThat(Brightness.byId("else")).isEqualTo(Brightness.PHONE)
    }

    /** A screen that asks the phone itself would stay light in a dark app. */
    @Test
    fun `only the theme asks what the phone is`() {
        val asking = File("src/main/java").walkTopDown().filter { it.extension == "kt" && "isSystemInDarkTheme()" in it.readText() }.map { it.name }.toList()
        assertThat(asking).containsExactly("AssistantTheme.kt")
    }
}
