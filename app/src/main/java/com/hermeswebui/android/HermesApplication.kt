package com.hermeswebui.android

import android.app.Application
import com.hermeswebui.android.assistant.SteadyFrames

class HermesApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SteadyFrames.install()
    }
}
