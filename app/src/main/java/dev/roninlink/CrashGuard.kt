package dev.roninlink

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 0.22.4 (rider 6 Dec 2026: "app crashes upon opening until I clear data"). Runs first at every app start:
 *  * logs Android's own record of why the app stopped since the last start (crash, freeze, killed, …), so a crash that
 *    left no report still shows in the log and the diagnostics zip;
 *  * after 2 crashes within 10 minutes, turns "Wake up near the bike" off, so a crash that Android's bike wake-ups
 *    keep repeating cannot lock the rider out of the app.
 */
object CrashGuard {
    private const val WINDOW_MS = 10 * 60_000L
    private val fmt get() = SimpleDateFormat("d MMM HH:mm:ss", Locale.US)

    fun atStart(c: Context) {
        runCatching { logExits(c) }.onFailure { RideHub.log("EXIT reasons not readable: ${it.javaClass.simpleName}") }
        runCatching {
            val now = System.currentTimeMillis()
            val recent = (crashFiles(c).count { now - it.lastModified() < WINDOW_MS }).coerceAtLeast(exitCrashes(c, now))
            if (recent >= 2 && BikePresence.isOn(c)) {
                BikePresence.off(c)
                Prefs.setBool(c, "presenceAutoOff", true)
                RideHub.log("CRASH GUARD: $recent crashes in 10 min, Wake up near the bike turned off")
            }
        }
    }

    fun crashFiles(c: Context): List<File> = Diagnostics.crashDir(c).listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()

    /** Newest crash report text, null when none. */
    fun lastCrash(c: Context): File? = crashFiles(c).firstOrNull()

    private fun exits(c: Context): List<ApplicationExitInfo> =
        if (Build.VERSION.SDK_INT < 30) emptyList()
        else (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getHistoricalProcessExitReasons(c.packageName, 0, 10)

    private fun exitCrashes(c: Context, now: Long): Int = if (Build.VERSION.SDK_INT < 30) 0 else exits(c).count {
        now - it.timestamp < WINDOW_MS && it.reason in setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR)
    }

    /** "EXIT 6 Dec 22:26:01 CRASH (…)" for each stop since the last start, oldest first; also kept for the report. */
    private fun logExits(c: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val seen = c.getSharedPreferences("crashguard", Context.MODE_PRIVATE)
        val last = seen.getLong("lastExit", 0L)
        val list = exits(c)
        list.filter { it.timestamp > last }.sortedBy { it.timestamp }.forEach { e ->
            RideHub.log("EXIT ${fmt.format(Date(e.timestamp))} ${reason(e.reason)} ${e.description.orEmpty().take(200)}")
        }
        list.maxOfOrNull { it.timestamp }?.let { seen.edit().putLong("lastExit", it).apply() }
    }

    /** The last 10 stops, for report.txt. */
    fun exitSummary(c: Context): List<String> = runCatching {
        exits(c).map { e -> "${fmt.format(Date(e.timestamp))} ${reason(e.reason)} ${e.description.orEmpty().take(160)}" }
    }.getOrDefault(emptyList())

    private fun reason(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "FROZE (ANR)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "CLOSED_BY_USER"
        ApplicationExitInfo.REASON_USER_STOPPED -> "FORCE_STOPPED"
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "KILLED"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "TOO_MUCH_BATTERY"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "START_FAILED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "REASON_$r"
    }
}
