package com.hermeswebui.android

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class KoreanTextsTest {
    private fun texts(path: String) = Regex("""<(string|plurals) name="(\w+)"([^>]*)>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL).findAll(File("src/main/res/$path").readText())

    @Test
    fun `every text has its Korean, with the same things to fill in`() {
        val korean = texts("values-ko/strings.xml").associate { it.groupValues[2] to it.groupValues[4] }
        val slots = Regex("""%\d\$[sd]""")
        texts("values/strings.xml").filterNot { "translatable=\"false\"" in it.groupValues[3] || it.groupValues[1] == "plurals" }.forEach { text ->
            val name = text.groupValues[2]
            assertThat(korean).containsKey(name)
            assertThat(slots.findAll(korean.getValue(name)).map { it.value }.toSet()).isEqualTo(slots.findAll(text.groupValues[4]).map { it.value }.toSet())
        }
    }

    /** A text written into a Settings screen would stay English on a Korean phone. */
    @Test
    fun `Settings takes its texts from the resources`() {
        listOf("ui/settings/SettingsScreen.kt", "ui/settings/SettingsSections.kt", "ui/settings/SettingsDialogs.kt", "ui/settings/AppearanceSettings.kt", "ui/web/WebShell.kt").forEach { path ->
            val source = File("src/main/java/com/hermeswebui/android/$path").readText()
            val written = Regex("""(?:Text\(|SectionHeader\(|text = |title = |contentDescription = )\s*"([A-Z][A-Za-z ,.]{3,})"""").findAll(source).map { it.groupValues[1] }.filterNot { it == "Hermes Next" }.toList()
            assertThat(written).isEmpty()
        }
    }
}
