package dev.roninlink

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app updates from the repo's "latest" GitHub release.
 * version.json (published by CI next to the APK) says which build is there; if its versionCode is higher than this
 * app's, the APK is downloaded and handed to Android's installer. Android always asks the rider to confirm.
 * Works only between builds signed with the same RoninLink key.
 */
object Updater {
    private const val BASE = "https://github.com/chitu98/RoninLink/releases/download/latest"

    data class Available(val versionCode: Int, val versionName: String, val sha: String, val size: Long)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Found(val update: Available) : State
        data class Downloading(val percent: Int) : State
        data object Installing : State
        data class Failed(val reason: String) : State
    }

    val state = MutableStateFlow<State>(State.Idle)
    @Volatile var lastCheck = 0L

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "RoninLink/${BuildConfig.VERSION_NAME}")
        }

    /** Blocking: call off the main thread. */
    fun check() {
        lastCheck = System.currentTimeMillis()
        state.value = State.Checking
        state.value = runCatching {
            val c = open("$BASE/version.json")
            if (c.responseCode != 200) error("server said ${c.responseCode}")
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            val a = Available(j.getInt("versionCode"), j.getString("versionName"), j.optString("sha"), j.optLong("size"))
            RideHub.log("UPDATE check: installed ${BuildConfig.VERSION_CODE}, latest ${a.versionCode} (${a.versionName})")
            if (a.versionCode > BuildConfig.VERSION_CODE) State.Found(a) else State.UpToDate
        }.getOrElse { State.Failed("Could not check: ${it.message}") }
    }

    /** Android 8+: the rider must allow "Install unknown apps" for RoninLink once. */
    fun canInstall(c: Context) = c.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(c: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))

    /** Blocking: download the APK and start the system installer. Call off the main thread. */
    fun downloadAndInstall(c: Context, a: Available) {
        val app = c.applicationContext
        val file = File(app.cacheDir, "update/RoninLink.apk").apply { parentFile?.mkdirs(); delete() }
        runCatching {
            val conn = open("$BASE/RoninLink-debug.apk")
            if (conn.responseCode != 200) error("server said ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: a.size
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct != lastPct) { state.value = State.Downloading(pct); lastPct = pct }
                    }
                }
            }
            if (a.size > 0 && file.length() != a.size) error("download incomplete (${file.length()} of ${a.size} bytes)")
            RideHub.log("UPDATE downloaded ${file.length()} bytes, installing ${a.versionName}")
            state.value = State.Installing
            install(app, file)
        }.onFailure {
            RideHub.log("UPDATE failed: ${it.message}")
            state.value = State.Failed("Update failed: ${it.message}")
        }
    }

    private fun install(c: Context, apk: File) {
        val installer = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("RoninLink.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(c, id, Intent(c, InstallResultReceiver::class.java), flags)
            session.commit(pi.intentSender)
        }
    }
}

/** Receives the installer's answer; asks the rider to confirm when Android needs it. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { context.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> RideHub.log("UPDATE installed")
            else -> {
                RideHub.log("UPDATE install failed status=$status $msg")
                Updater.state.value = Updater.State.Failed(
                    if (status == PackageInstaller.STATUS_FAILURE_CONFLICT || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE)
                        "Android refused: signed with a different key. Uninstall once and install from the release link."
                    else "Install failed: ${msg ?: status}",
                )
            }
        }
    }
}
