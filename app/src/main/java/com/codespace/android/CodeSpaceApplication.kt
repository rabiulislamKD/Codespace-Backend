package com.codespace.android

import android.app.Application

class CodeSpaceApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        CrashLog.write(this, "app", "Application.onCreate · v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    }
}
