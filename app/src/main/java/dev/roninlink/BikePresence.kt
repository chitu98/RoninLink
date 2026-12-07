package dev.roninlink

import android.app.Activity
import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.content.Context
import android.content.IntentSender
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * "Wake up when near the bike" (0.22, rider 5 Dec 2026: battery at home). The bike is associated once through
 * Android's companion-device dialog; then Android itself watches for the bike's Bluetooth signal and wakes
 * [BikePresenceService] when it appears (ignition on), so the app does not have to run or scan at home.
 * Android 12+ (presence observing); on older phones the button is hidden and the old background connect stays.
 */
object BikePresence {
    val supported get() = Build.VERSION.SDK_INT >= 31

    private fun cdm(c: Context) = c.getSystemService(CompanionDeviceManager::class.java)

    /** Is the saved bike associated (Android watches for it)? */
    fun isOn(c: Context): Boolean {
        val addr = Prefs.address(c) ?: return false
        if (!supported) return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= 33) cdm(c).myAssociations.any { it.deviceMacAddress?.toString().equals(addr, ignoreCase = true) }
            else @Suppress("DEPRECATION") cdm(c).associations.any { it.equals(addr, ignoreCase = true) }
        }.getOrDefault(false)
    }

    /**
     * Ask Android to associate the saved bike: shows the system dialog through [launch] (an IntentSender), then
     * [onDone] once the rider accepted (the screen calls [observe] then).
     */
    fun associate(a: Activity, launch: (IntentSender) -> Unit, onError: (String) -> Unit) {
        val addr = Prefs.address(a) ?: return onError("Pick your bike first (Ride tab → Scan).")
        if (!supported) return onError("Needs Android 12 or newer.")
        val filter = BluetoothLeDeviceFilter.Builder().setScanFilter(ScanFilter.Builder().setDeviceAddress(addr).build()).build()
        // 0.22.3: also by name (TVS…), in case the address filter finds nothing
        val byName = BluetoothLeDeviceFilter.Builder().setNamePattern(java.util.regex.Pattern.compile("TVS.*")).build()
        val req = AssociationRequest.Builder().addDeviceFilter(filter).addDeviceFilter(byName).setSingleDevice(false).build()
        val cb = object : CompanionDeviceManager.Callback() {
            @Deprecated("Android 12 and older")
            override fun onDeviceFound(sender: IntentSender) { launch(sender) }
            override fun onAssociationPending(sender: IntentSender) { launch(sender) }
            override fun onFailure(error: CharSequence?) { onError(error?.toString() ?: "Android did not find the bike: switch the ignition on, then retry.") }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) cdm(a).associate(req, a.mainExecutor, cb)
            else @Suppress("DEPRECATION") cdm(a).associate(req, cb, null)
        }.onFailure { onError("Could not ask Android: ${it.javaClass.simpleName}") }
    }

    /** Start watching for the bike (after the dialog, and again at app start). */
    @RequiresApi(31)
    fun observe(c: Context): Boolean {
        val addr = Prefs.address(c) ?: return false
        return runCatching {
            @Suppress("DEPRECATION") cdm(c).startObservingDevicePresence(addr)
            RideHub.log("PRESENCE watching for the bike (Android wakes the app when it appears)")
            true
        }.getOrElse { RideHub.log("PRESENCE not started: ${it.javaClass.simpleName}"); false }
    }

    /** Stop watching and forget the association. */
    fun off(c: Context) {
        val addr = Prefs.address(c) ?: return
        if (!supported) return
        runCatching {
            @Suppress("DEPRECATION") cdm(c).stopObservingDevicePresence(addr)
            if (Build.VERSION.SDK_INT >= 33) cdm(c).myAssociations.filter { it.deviceMacAddress?.toString().equals(addr, ignoreCase = true) }.forEach { cdm(c).disassociate(it.id) }
            else @Suppress("DEPRECATION") cdm(c).disassociate(addr)
            RideHub.log("PRESENCE off")
        }
    }
}

/** Android wakes this when the associated bike's Bluetooth appears (ignition on near the phone). */
@RequiresApi(31)
class BikePresenceService : CompanionDeviceService() {
    @Deprecated("Android 12")
    override fun onDeviceAppeared(address: String) = appeared(address)

    @RequiresApi(33)
    override fun onDeviceAppeared(info: AssociationInfo) = appeared(info.deviceMacAddress?.toString())

    @Deprecated("Android 12")
    override fun onDeviceDisappeared(address: String) { RideHub.log("PRESENCE bike gone") }

    @RequiresApi(33)
    override fun onDeviceDisappeared(info: AssociationInfo) { RideHub.log("PRESENCE bike gone") }

    private var lastAppearedAt = 0L

    private fun appeared(address: String?) = runCatching {
        // 0.22.6: Android 16 calls both the old and the new callback: one wake-up per appearance
        val now = System.currentTimeMillis()
        if (now - lastAppearedAt < 3_000) return@runCatching
        lastAppearedAt = now
        val addr = (Prefs.address(this) ?: address ?: return@runCatching).uppercase()     // 0.22.4: upper case (crash fix)
        if (RideHub.link.value == Link.READY || CrashGuard.safeMode(this)) return@runCatching
        RideHub.log("PRESENCE bike appeared: connecting")
        RideService.start(this, RideService.ACTION_CONNECT, addr)
    }.onFailure { RideHub.log("PRESENCE could not start the service: ${it.javaClass.simpleName}: ${it.message}") }.let { }
}
