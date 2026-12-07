package dev.roninlink

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Every Android permission the app uses, in one list (0.22.6, 7 Dec 2026: after clearing data the menu's CALL failed
 * three times with "CALL permission missing" and nobody noticed). Runtime ones are asked with [Item.runtime];
 * special ones open their Android settings page ([Item.settings]).
 */
object Perms {
    data class Item(
        val id: String, val title: String, val why: String, val needed: Boolean,
        val runtime: List<String> = emptyList(), val settings: ((Context) -> Intent)? = null, val granted: (Context) -> Boolean,
    )

    private fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

    val all: List<Item> = buildList {
        val bt = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT) else emptyList()
        add(Item("bt", "Bluetooth", "Connect to the bike", true, runtime = bt) { c -> bt.all { has(c, it) } })
        if (Build.VERSION.SDK_INT >= 33) add(Item("notif", "Notifications", "Ride status, chain and refuel reminders", true,
            runtime = listOf(Manifest.permission.POST_NOTIFICATIONS)) { c -> has(c, Manifest.permission.POST_NOTIFICATIONS) })
        add(Item("listener", "Notification access", "Read Google Maps directions and songs", true,
            settings = { Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) { c -> NotificationManagerCompat.getEnabledListenerPackages(c).contains(c.packageName) })
        add(Item("call", "Phone calls", "CALL in the menu", true, runtime = listOf(Manifest.permission.CALL_PHONE)) { c -> has(c, Manifest.permission.CALL_PHONE) })
        add(Item("answer", "Answer calls", "ANSWER / REJECT in the menu", true, runtime = listOf(Manifest.permission.ANSWER_PHONE_CALLS)) { c -> has(c, Manifest.permission.ANSWER_PHONE_CALLS) })
        add(Item("sms", "SMS", "SHARE ETA and the auto-reply", true, runtime = listOf(Manifest.permission.SEND_SMS)) { c -> has(c, Manifest.permission.SEND_SMS) })
        add(Item("mic", "Microphone", "REPORT by voice", true, runtime = listOf(Manifest.permission.RECORD_AUDIO)) { c -> has(c, Manifest.permission.RECORD_AUDIO) })
        add(Item("overlay", "Display over other apps", "Open Maps and the assistant with the phone locked", true,
            settings = { c -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")) }) { c -> Settings.canDrawOverlays(c) })
        add(Item("unlock", "Phone stays unlocked while riding", "Maps and the assistant open from the menu with the phone in your pocket. " +
            "Turn on Extend Unlock (on-body detection or your watch); ✓ once the app saw the lock lift", false,
            settings = { Intent(Settings.ACTION_SECURITY_SETTINGS) }) { c -> Prefs.bool(c, "unlockSeen", false) })
        add(Item("calllog", "Call log", "Auto-reply to calls missed while riding (optional)", false,
            runtime = listOf(Manifest.permission.READ_CALL_LOG)) { c -> has(c, Manifest.permission.READ_CALL_LOG) })
        add(Item("location", "Location", "Your position in SHARE ETA (optional)", false,
            runtime = listOf(Manifest.permission.ACCESS_FINE_LOCATION)) { c -> has(c, Manifest.permission.ACCESS_FINE_LOCATION) })
    }

    fun missing(c: Context, neededOnly: Boolean = true): List<Item> =
        all.filter { (!neededOnly || it.needed) && !runCatching { it.granted(c) }.getOrDefault(true) }

    /** Cluster text when a menu action failed: what to allow if a permission is the cause. */
    fun failText(c: Context, a: IAction): String {
        fun missingId(id: String) = all.firstOrNull { it.id == id }?.let { !runCatching { it.granted(c) }.getOrDefault(true) } == true
        return when {
            a == IAction.CALL && missingId("call") -> "ALLOW CALLS"
            (a == IAction.ANSWER || a == IAction.REJECT) && missingId("answer") -> "ALLOW CALLS"
            a == IAction.SHARE_ETA && missingId("sms") -> "ALLOW SMS"
            a == IAction.REPORT && missingId("mic") -> "ALLOW MIC"
            (a == IAction.ASSIST || a == IAction.HOME) && missingId("overlay") -> "NO OVERLAY"
            else -> "${a.menu} FAILED"       // longer ones scroll
        }
    }
}
