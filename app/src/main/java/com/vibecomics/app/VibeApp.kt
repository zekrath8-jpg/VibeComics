package com.vibecomics.app

import android.app.Application
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.net.Ocr

class VibeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        Ocr.mode = Prefs.ocrMode
    }

    companion object {
        lateinit var instance: VibeApp
            private set
    }
}
