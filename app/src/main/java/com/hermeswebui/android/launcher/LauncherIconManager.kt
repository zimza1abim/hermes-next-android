package com.hermeswebui.android.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * The launcher entries. There is one icon, and both entries show it: the first is kept only for phones where
 * it was picked before, so their home screen does not lose the app.
 */
enum class LauncherIcon(val aliasName: String) {
    WEBUI("com.hermeswebui.android.WebUiLauncher"),
    AGENT("com.hermeswebui.android.AgentLauncher");

    companion object {
        /** The alias the manifest enables; an install whose user never chose an icon shows this. */
        val DEFAULT = AGENT
    }
}

class LauncherIconManager(context: Context) {
    private val packageManager = context.packageManager
    private val packageName = context.packageName

    fun selectedIcon(): LauncherIcon =
        if (isEnabled(LauncherIcon.AGENT)) LauncherIcon.AGENT else LauncherIcon.WEBUI

    private fun isEnabled(icon: LauncherIcon): Boolean =
        when (packageManager.getComponentEnabledSetting(ComponentName(packageName, icon.aliasName))) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == LauncherIcon.DEFAULT
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> false
        }
}
