package dev.roninlink

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        if (isSafeProcess()) { Diagnostics.installCrashHandler(this); return }     // SafeActivity: nothing else starts
        RideHub.init(this)
        Diagnostics.installCrashHandler(this)
        Diagnostics.prune(this)
        RideHub.log("APP start ${BuildInfo.VERSION}")
        CrashGuard.atStart(this)
    }

    private fun isSafeProcess(): Boolean = runCatching {
        val name = if (android.os.Build.VERSION.SDK_INT >= 28) getProcessName()
        else java.io.File("/proc/self/cmdline").readText().trim('\u0000', ' ')
        name.endsWith(":safe")
    }.getOrDefault(false)
}
