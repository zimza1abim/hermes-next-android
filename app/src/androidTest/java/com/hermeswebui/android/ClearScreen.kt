package com.hermeswebui.android

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.runner.Description
import org.junit.runner.notification.RunListener

/**
 * Puts away what lies over the screen before the first test. A slow emulator starts with "Launcher isn't responding"
 * there, which keeps the focus: screens are drawn under it, but no key reaches them. Named in `app/build.gradle.kts`.
 */
class ClearScreen : RunListener() {
    override fun testRunStarted(description: Description) {
        listOf("cmd statusbar collapse", "am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS", "wm dismiss-keyguard").forEach { command ->
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
                .let { ParcelFileDescriptor.AutoCloseInputStream(it).use { out -> out.readBytes() } }
        }
    }
}
