package com.hermeswebui.android

import android.view.WindowManager
import androidx.activity.ComponentActivity
import com.hermeswebui.android.data.SettingsRepository

open class SecureNativeActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        if (SettingsRepository(this).isBlockScreenshotsEnabled()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
