package com.hermeswebui.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.assistant.ChatActivity
import com.hermeswebui.android.assistant.NativeHome
import com.hermeswebui.android.data.SettingsRepository
import com.hermeswebui.android.launcher.AppShortcuts
import com.hermeswebui.android.update.HermesAppUpdateCoordinator
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings opened from the native chats leads back to them, and opening the app never shows the server's web page. */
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

    private fun resumed(): Activity? {
        var found: Activity? = null
        instrumentation.runOnMainSync { found = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() }
        return found
    }

    private fun settingsShown() = compose.onAllNodesWithText(context.getString(R.string.settings_theme_title)).fetchSemanticsNodes().isNotEmpty()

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

    /** Chats that are there already are uncovered, not opened once more over Settings. */
    @Test
    fun settingsOpenedFromTheChatsLeavesThemWhereTheyWere() {
        instrumentation.removeMonitor(monitor)
        val chats = instrumentation.startActivitySync(Intent(context, ChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ChatActivity
        instrumentation.addMonitor(monitor)
        try {
            instrumentation.runOnMainSync { chats.startActivity(AppShortcuts.settingsIntent(chats).putExtra(AppShortcuts.EXTRA_FROM_CHATS, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            compose.waitUntil(10_000) { chats.lifecycle.currentState == Lifecycle.State.CREATED && settingsShown() }
            // A key goes to the window that has the focus; on a slow phone Settings is drawn before it has it.
            compose.waitUntil(10_000) { resumed()?.hasWindowFocus() == true }
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5_000) { chats.lifecycle.currentState == Lifecycle.State.RESUMED }
            assertThat(started).isEmpty()
        } finally {
            instrumentation.runOnMainSync { chats.finish() }
        }
    }

    @Test
    fun openingTheAppShowsTheChatsWhoeverOpensIt() {
        // An installer's "Open" and other apps often name neither an action nor a category.
        listOf(Intent(), Intent(Intent.ACTION_MAIN), Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)).forEach { intent ->
            started.clear()
            ActivityScenario.launch<MainActivity>(intent.setClass(context, MainActivity::class.java)).use {
                compose.waitUntil(5_000) { started.isNotEmpty() }
            }
        }
    }

    @Test
    fun whatAnotherAppSharesGoesToTheChatsWithItsText() {
        val share = Intent(Intent.ACTION_SEND).setClass(context, MainActivity::class.java).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://example.com")
        ActivityScenario.launch<MainActivity>(share).use {
            compose.waitUntil(5_000) { started.isNotEmpty() }
            assertThat(started.single().action).isEqualTo(Intent.ACTION_SEND)
            assertThat(started.single().getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("https://example.com")
        }
    }

    @Test
    fun anUpdatesNotificationGoesOnInSettingsAndThenBackToTheChats() {
        val intent = Intent(context, MainActivity::class.java).setAction(HermesAppUpdateCoordinator.ACTION_INSTALL_DOWNLOADED_APP_UPDATE)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            compose.waitUntil(5_000) { settingsShown() }
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntil(5_000) { started.isNotEmpty() }
        }
    }
}
