package com.hermeswebui.android

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.launcher.AppShortcuts
import com.hermeswebui.android.launcher.LauncherIcon
import com.hermeswebui.android.launcher.LauncherIconManager
import org.junit.Test
import org.junit.runner.RunWith

@Suppress("DEPRECATION")
@RunWith(AndroidJUnit4::class)
class LauncherIconInstrumentationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val aliases = LauncherIcon.entries.map { ComponentName(context.packageName, it.aliasName) }

    private fun enabled(alias: ComponentName, state: Int) =
        context.packageManager.setComponentEnabledSetting(alias, state, PackageManager.DONT_KILL_APP)

    /** Runs [check] with exactly [icon]'s entry enabled, as on a phone where it was picked, then puts the entries back. */
    private fun with(icon: LauncherIcon, check: () -> Unit) {
        val before = aliases.map { context.packageManager.getComponentEnabledSetting(it) }
        try {
            aliases.sortedByDescending { it.className == icon.aliasName }.forEach { alias ->
                enabled(alias, if (alias.className == icon.aliasName) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
            }
            check()
        } finally {
            aliases.zip(before).sortedByDescending { it.first.className == LauncherIcon.DEFAULT.aliasName }.forEach { (alias, state) -> enabled(alias, state) }
        }
    }

    private fun launchers() = context.packageManager.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0,
    )

    @Test
    fun whicheverEntryAPhoneHasItShowsItsIconAndOpensTheApp() {
        LauncherIcon.entries.forEach { icon ->
            with(icon) {
                assertThat(LauncherIconManager(context).selectedIcon()).isEqualTo(icon)
                val launcher = launchers().single().activityInfo
                assertThat(launcher.name).isEqualTo(icon.aliasName)
                assertThat(launcher.targetActivity).isEqualTo(MainActivity::class.java.name)
                assertThat(launcher.icon).isEqualTo(if (icon == LauncherIcon.BLUE) R.mipmap.ic_launcher_blue else R.mipmap.ic_launcher_agent)
            }
        }
    }

    @Test
    fun theIconThatIsPickedIsTheOnlyOneAlsoWhereTheOldEntryWasEnabled() {
        LauncherIcon.entries.filter { it != LauncherIcon.BLUE }.forEach { from ->
            with(from) {
                val icons = LauncherIconManager(context)
                // What is there already is not touched: the old entry stays.
                assertThat(icons.choose(blue = false)).isTrue()
                assertThat(launchers().single().activityInfo.name).isEqualTo(from.aliasName)
                assertThat(icons.choose(blue = true)).isTrue()
                assertThat(icons.selectedIcon()).isEqualTo(LauncherIcon.BLUE)
                assertThat(launchers().single().activityInfo.icon).isEqualTo(R.mipmap.ic_launcher_blue)
                assertThat(icons.choose(blue = false)).isTrue()
                assertThat(launchers().single().activityInfo.name).isEqualTo(LauncherIcon.DEFAULT.aliasName)
            }
        }
    }

    @Test
    fun theSettingsShortcutFollowsTheEnabledEntryAndOpensTheRecoveryRoute() {
        LauncherIcon.entries.forEach { icon ->
            with(icon) {
                AppShortcuts.publish(context, LauncherIconManager(context).selectedIcon())
                val shortcut = ShortcutManagerCompat.getDynamicShortcuts(context).single { it.id == AppShortcuts.SETTINGS_SHORTCUT_ID }
                assertThat(shortcut.activity).isEqualTo(ComponentName(context.packageName, icon.aliasName))
                assertThat(shortcut.intent.data).isEqualTo(Uri.parse("hermes://app/settings"))
                assertThat(context.packageManager.resolveActivity(shortcut.intent, 0)?.activityInfo?.name).isEqualTo(MainActivity::class.java.name)
            }
        }
        AppShortcuts.publish(context, LauncherIconManager(context).selectedIcon())
    }
}
