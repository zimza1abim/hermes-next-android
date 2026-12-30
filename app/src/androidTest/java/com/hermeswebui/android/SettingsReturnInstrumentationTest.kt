package com.hermeswebui.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.assistant.ChatActivity
import com.hermeswebui.android.assistant.NativeHome
import com.hermeswebui.android.data.SettingsRepository
import com.hermeswebui.android.launcher.AppShortcuts
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings opened from the native chats leads back to them; the server's web page shows only when asked for. */
@RunWith(AndroidJUnit4::class)
class SettingsReturnInstrumentationTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val server = "http://127.0.0.1:9"
    private val known = context.getSharedPreferences("hermes_monitor_watch", Context.MODE_PRIVATE)
    private val knownKey = "known:" + MessageDigest.getInstance("SHA-256").digest(server.toByteArray()).joinToString("") { "%02x".format(it) }
    private var before = ""

    /** The chats being started, instead of them. */
    private val started = CopyOnWriteArrayList<Intent>()
    private val monitor = object : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.component?.className != ChatActivity::class.java.name) return null
            started += intent
            return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
        }
    }

    @Before
    fun aKnownServerWithTheChatsAsHome() {
        val repository = SettingsRepository(context)
        before = repository.getSettings("", "").serverUrl
        repository.saveAppUrls(server, server)
        repository.markWelcomeGuideSeen()
        known.edit().putBoolean(knownKey, true).commit()
        NativeHome.set(context, true)
        instrumentation.addMonitor(monitor)
    }

    @After
    fun putBack() {
        instrumentation.removeMonitor(monitor)
        known.edit().remove(knownKey).commit()
        SettingsRepository(context).saveAppUrls(before, before)
    }

    private fun openSettings() = ActivityScenario.launch<MainActivity>(AppShortcuts.settingsIntent(context).putExtra(AppShortcuts.EXTRA_FROM_CHATS, true))

    private fun settingsShown() = compose.onAllNodesWithText(context.getString(R.string.settings_web_open)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun backFromSettingsGoesToTheChatsAndNotToTheWebPage() {
        openSettings().use { scenario ->
            compose.waitUntil(5_000) { settingsShown() }
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntil(5_000) { started.isNotEmpty() }
            assertThat(started).hasSize(1)
            // The page's screen left the task, so nothing of it waits behind the chats.
            compose.waitUntil(5_000) { scenario.state == Lifecycle.State.DESTROYED || runCatching { var ending = false; scenario.onActivity { ending = it.isFinishing }; ending }.getOrDefault(true) }
        }
    }

    @Test
    fun theWebVersionOpensOnlyFromItsButton() {
        openSettings().use { scenario ->
            compose.waitUntil(5_000) { settingsShown() }
            compose.onNodeWithText(context.getString(R.string.settings_web_open)).performScrollTo().performClick()
            compose.waitUntil(5_000) { !settingsShown() }
            scenario.onActivity { assertThat(it.isFinishing).isFalse() }
            assertThat(started).isEmpty()
        }
    }
}
