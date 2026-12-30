package com.hermeswebui.android.launcher

import android.content.Intent

/** What an intent that starts the app asks for. */
internal object AppOpening {
    /**
     * The app was just opened, with nothing in particular asked for: by its icon, from the recent apps, or by
     * an installer's or another app's "Open", which often names neither an action nor a category.
     */
    fun isPlain(action: String?, hasData: Boolean): Boolean = !hasData && (action == null || action == Intent.ACTION_MAIN)
}
