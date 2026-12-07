package dev.roninlink

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.text.format.DateFormat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.roninlink.protocol.MapsParser
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Built-in log collector: everything needed to troubleshoot a ride without other apps.
 * Export bundle = session logs + crash reports + this app's own logcat + a state report.
 */
object Diagnostics {
    private const val KEEP_DAYS = 30
    private val stamp get() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    fun crashDir(c: Context) = File(c.filesDir, "crashes").apply { mkdirs() }

    /** Write a crash report before the app dies, then let Android handle the crash as usual. */
    fun installCrashHandler(c: Context) {
        val app = c.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                val f = File(crashDir(app), "crash-$stamp.txt")
                f.writeText(
                    "Thread: ${thread.name}\nApp ${BuildInfo.VERSION}, Android ${Build.VERSION.RELEASE}\nVisible: ${RideHub.appVisible}\n\n$sw\n" +
                        "--- last log lines ---\n" + RideHub.recentLines(80).joinToString("\n"),
                )
                RideHub.log("CRASH ${error.javaClass.simpleName}: ${error.message}")
                runCatching { CrashGuard.uploadAtCrash(app, f) }
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Delete session logs and crash reports older than [KEEP_DAYS]. */
    fun prune(c: Context) {
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(KEEP_DAYS.toLong())
        listOfNotNull(RideHub.logDir, crashDir(c)).forEach { dir ->
            dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        }
    }

    fun crashCount(c: Context) = crashDir(c).listFiles()?.size ?: 0

    fun logSizeKb(): Long = (RideHub.logDir?.listFiles()?.sumOf { it.length() } ?: 0L) / 1024

    /** This app's own logcat (no extra permission needed for our own process). */
    fun ownLogcat(): String = runCatching {
        val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "--pid=${Process.myPid()}")
            .redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        p.waitFor(5, TimeUnit.SECONDS)
        text
    }.getOrElse { "logcat unavailable: $it" }

    private fun granted(c: Context, p: String) =
        ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

    private fun appVersion(c: Context, pkg: String): String = runCatching {
        val info = c.packageManager.getPackageInfo(pkg, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        "${info.versionName} ($code)"
    }.getOrElse { "not installed / not visible" }

    /** Plain-text snapshot of everything that affects the link. */
    @SuppressLint("MissingPermission")
    fun report(c: Context): String = buildString {
        fun line(k: String, v: Any?) = appendLine("%-28s %s".format(k, v))
        appendLine("RoninLink diagnostics  ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
        appendLine()
        appendLine("[app]")
        line("version", "${BuildInfo.VERSION} / ${appVersion(c, c.packageName)}")
        line("service running", RideService.instance != null)
        line("link", RideHub.link.value)
        line("lab busy", RideHub.labBusy.value)
        line("tx options", RideHub.tx.value)
        line("verbose log", RideHub.verbose.value)
        line("live share", "${LiveShare.status.value.on} to ${Prefs.shareRepo(c)} (token ${if (Prefs.shareToken(c).isBlank()) "not set" else "set"})")
        line("saved bike", "${Prefs.bikeName(c)} ${Prefs.address(c)}")
        line("rider name set", Prefs.riderName(c).isNotBlank())
        line("24h clock (app / phone)", "${Prefs.use24h(c, DateFormat.is24HourFormat(c))} / ${DateFormat.is24HourFormat(c)}")
        line("crash reports", crashCount(c))
        line("wake up near bike", BikePresence.isOn(c))
        appendLine("last app stops (Android):")
        CrashGuard.exitSummary(c).forEach { appendLine("    $it") }
        appendLine()
        appendLine("[phone]")
        line("device", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        line("android", "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) ${Build.DISPLAY}")
        line("time zone / locale", "${TimeZone.getDefault().id} / ${Locale.getDefault()}")
        line("google maps", appVersion(c, MapsParser.MAPS_PACKAGE))
        val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
        line("battery optimisation off", pm.isIgnoringBatteryOptimizations(c.packageName))
        line("notification access", NotificationManagerCompat.getEnabledListenerPackages(c).contains(c.packageName))
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT) }
            else add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        perms.forEach { line(it.substringAfterLast('.'), granted(c, it)) }
        appendLine()
        appendLine("[bluetooth]")
        val adapter = (c.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        line("adapter", if (adapter == null) "none" else if (adapter.isEnabled) "on" else "off")
        val canConnect = Build.VERSION.SDK_INT < 31 || granted(c, Manifest.permission.BLUETOOTH_CONNECT)
        if (adapter != null && canConnect) {
            runCatching {
                val bonded = adapter.bondedDevices.orEmpty().map { "${it.name} ${it.address}" }
                line("paired devices", bonded.size)
                bonded.forEach { appendLine("    $it") }
            }
        }
        appendLine("gatt at last connect:")
        appendLine(RideHub.gattDump.prependIndent("    "))
        appendLine()
        appendLine("[bike data]")
        appendLine(RideHub.telemetry.value.toString())
        appendLine()
        appendLine("[navigation]")
        appendLine(RideHub.nav.value?.toString() ?: "none")
    }

    /** Build the zip to share: logs/, crashes/, logcat.txt, report.txt. Run off the main thread. */
    fun exportBundle(c: Context): File {
        val out = File(c.cacheDir, "export").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val zip = File(out, "RoninLink-diag-$stamp.zip")
        RideHub.log("EXPORT diagnostics")
        ZipOutputStream(zip.outputStream()).use { z ->
            fun put(name: String, bytes: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
            RideHub.logDir?.listFiles()?.sortedBy { it.name }?.forEach { put("logs/${it.name}", it.readBytes()) }
            crashDir(c).listFiles()?.forEach { put("crashes/${it.name}", it.readBytes()) }
            put("report.txt", report(c).toByteArray())
            put("logcat.txt", ownLogcat().toByteArray())
        }
        return zip
    }
}
