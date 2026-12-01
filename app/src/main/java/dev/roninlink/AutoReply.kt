package dev.roninlink

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CallLog
import android.telephony.SmsManager
import androidx.core.content.ContextCompat

/**
 * Optional auto-reply to calls missed while riding: finds the latest missed call in the call log (last 2 minutes)
 * and sends the rider's text once per number per 30 minutes. Needs READ_CALL_LOG and SEND_SMS.
 */
object AutoReply {
    val PERMISSIONS = arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.SEND_SMS)
    private val lastReplied = HashMap<String, Long>()

    fun hasPermissions(c: Context) = PERMISSIONS.all { ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED }

    /** Blocking: call off the main thread. */
    fun replyToLatestMissed(c: Context) {
        if (!hasPermissions(c)) { RideHub.log("AUTOREPLY skipped: permissions not granted"); return }
        val since = System.currentTimeMillis() - 120_000
        val number = runCatching {
            c.contentResolver.query(
                CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE),
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} > ?",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString(), since.toString()),
                "${CallLog.Calls.DATE} DESC",
            )?.use { cur -> if (cur.moveToFirst()) cur.getString(0) else null }
        }.getOrNull()
        if (number.isNullOrBlank()) { RideHub.log("AUTOREPLY no recent missed call with a number"); return }
        val now = System.currentTimeMillis()
        if (now - (lastReplied[number] ?: 0L) < 30 * 60_000) { RideHub.log("AUTOREPLY already replied recently"); return }
        runCatching {
            val sms = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
            sms.sendTextMessage(number, null, Prefs.autoReplyText(c), null, null)
            lastReplied[number] = now
            RideHub.log("AUTOREPLY sent to a missed caller")        // number not logged: logs may be shared
        }.onFailure { RideHub.log("AUTOREPLY failed: ${it.message}") }
    }
}
