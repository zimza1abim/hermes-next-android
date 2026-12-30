package com.hermeswebui.android

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.data.SettingsRepository
import com.hermeswebui.android.webapp.WebappGatewayCoordinator
import java.security.MessageDigest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opened from the icon after the app was ended, only the native chats come up and the page never does. The
 * background monitor has to be wanted all the same, or nothing is told once they are left.
 */
@RunWith(AndroidJUnit4::class)
class NativeStartMonitoringInstrumentationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val server = "http://127.0.0.1:9"
    private val known = context.getSharedPreferences("hermes_monitor_watch", Context.MODE_PRIVATE)
    private val knownKey = "known:" + MessageDigest.getInstance("SHA-256").digest(server.toByteArray()).joinToString("") { "%02x".format(it) }
    private var before = ""

    @Before
    fun aServerThatWasUsedBefore() {
        val repository = SettingsRepository(context)
        before = repository.getSettings("", "").serverUrl
        repository.saveAppUrls(server, server)
        known.edit().putBoolean(knownKey, true).commit()
    }

    @After
    fun putBack() {
        instrumentation.runOnMainSync { WebappGatewayCoordinator.obtain(context).onVisibilityChanged(true) }
        known.edit().remove(knownKey).commit()
        SettingsRepository(context).saveAppUrls(before, before)
    }

    @Test
    fun theChatsAloneKeepTheMonitorWanted() {
        instrumentation.runOnMainSync {
            val coordinator = WebappGatewayCoordinator.obtain(context)
            coordinator.onVisibilityChanged(true)
            assertThat(coordinator.monitoring).isFalse()
            coordinator.startBesideChats()
            assertThat(coordinator.monitoring).isTrue()
            // A service Android brings back finds it wanted and stays.
            WebappGatewayCoordinator.restoreService(context)
            assertThat(coordinator.monitoring).isTrue()
        }
    }
}
