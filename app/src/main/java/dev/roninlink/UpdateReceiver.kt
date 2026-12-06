package dev.roninlink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * After an in-app update Android stops the old app and nothing started it again (5 Dec 2026 19:25: engine idling,
 * no bike link for 6 min until the rider opened the app). Android sends MY_PACKAGE_REPLACED to the new version:
 * connect to the saved bike again, as when the app opens.
 */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_MY_PACKAGE_REPLACED || CrashGuard.safeMode(c)) return
        val addr = Prefs.address(c) ?: return
        RideHub.log("UPDATE done: connecting to the bike again")
        runCatching { RideService.start(c, RideService.ACTION_CONNECT, addr) }
            .onFailure { RideHub.log("UPDATE could not restart the service: ${it.javaClass.simpleName}") }
    }
}
