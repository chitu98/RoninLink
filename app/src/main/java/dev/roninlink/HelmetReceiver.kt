package dev.roninlink

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Helmet trigger (0.22): when one of the voice devices (Settings → Voice: the helmet intercom) connects to the phone,
 * start looking for the bike: you only wear the helmet to ride. Android lets a companion app start its service from
 * the background, so this works once "Wake up when near the bike" is on.
 */
class HelmetReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != BluetoothDevice.ACTION_ACL_CONNECTED || CrashGuard.safeMode(c)) return
        @Suppress("DEPRECATION", "MissingPermission")
        val name = runCatching { i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)?.name?.trim() }.getOrNull() ?: return
        if (name !in Prefs.voiceDevices(c)) return
        val addr = Prefs.address(c) ?: return
        if (RideHub.link.value == Link.READY) return
        RideHub.log("HELMET $name connected: looking for the bike")
        runCatching { RideService.start(c, RideService.ACTION_CONNECT, addr) }
            .onFailure { RideHub.log("HELMET could not start the service: ${it.javaClass.simpleName}") }
    }
}
