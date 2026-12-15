package com.katha.storyteller

import android.app.Application

class KathaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs(this).applyTheme()
    }
}
