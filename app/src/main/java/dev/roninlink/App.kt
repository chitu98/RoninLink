package dev.roninlink

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        RideHub.init(this)
        Diagnostics.installCrashHandler(this)
        Diagnostics.prune(this)
        RideHub.log("APP start ${BuildInfo.VERSION}")
        CrashGuard.atStart(this)
    }
}
