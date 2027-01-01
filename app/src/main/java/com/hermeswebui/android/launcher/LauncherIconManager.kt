package com.hermeswebui.android.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * The launcher entries. The first two show the app's own icon: the first is kept only for phones where it was
 * picked before, so their home screen does not lose the app. The third shows the blue one, for who chose it.
 */
enum class LauncherIcon(val aliasName: String) {
    WEBUI("com.hermeswebui.android.WebUiLauncher"),
    AGENT("com.hermeswebui.android.AgentLauncher"),
    BLUE("com.hermeswebui.android.BlueLauncher");

    companion object {
        /** The alias the manifest enables; an install whose user never chose an icon shows this. */
        val DEFAULT = AGENT
    }
}

class LauncherIconManager(context: Context) {
    private val packageManager = context.packageManager
    private val packageName = context.packageName

    fun selectedIcon(): LauncherIcon =
        listOf(LauncherIcon.BLUE, LauncherIcon.AGENT).firstOrNull(::isEnabled) ?: LauncherIcon.WEBUI

    /**
     * Shows the [blue] icon or the app's own, only ever because the user picked it. The entry is enabled before the
     * others go, so there is no moment without one. Returns whether the phone took it.
     */
    fun choose(blue: Boolean): Boolean {
        if (blue == (selectedIcon() == LauncherIcon.BLUE)) return true
        val next = if (blue) LauncherIcon.BLUE else LauncherIcon.DEFAULT
        return runCatching {
            set(next, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            LauncherIcon.entries.filter { it != next }.forEach { set(it, PackageManager.COMPONENT_ENABLED_STATE_DISABLED) }
        }.isSuccess
    }

    private fun set(icon: LauncherIcon, state: Int) =
        packageManager.setComponentEnabledSetting(ComponentName(packageName, icon.aliasName), state, PackageManager.DONT_KILL_APP)

    private fun isEnabled(icon: LauncherIcon): Boolean =
        when (packageManager.getComponentEnabledSetting(ComponentName(packageName, icon.aliasName))) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == LauncherIcon.DEFAULT
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> false
        }
}
