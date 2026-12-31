package com.hermeswebui.android.assistant

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

/** On a phone without animations nothing moves, as it should; the test emulators are such phones. For a test that looks at movement. */
class AnimationsOn : ExternalResource() {
    private var scale = ""

    private fun shell(command: String) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        .let { ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().use { out -> out.readText().trim() } }

    override fun before() {
        scale = shell("settings get global animator_duration_scale")
        shell("settings put global animator_duration_scale 1")
    }

    override fun after() {
        shell(if (scale == "null") "settings delete global animator_duration_scale" else "settings put global animator_duration_scale $scale")
    }
}
