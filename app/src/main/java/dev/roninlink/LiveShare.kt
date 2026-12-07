package dev.roninlink

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Share live": every [dev.roninlink.protocol.ShareInterval] period the new lines of today's session log are uploaded as a new file to a private
 * GitHub repo the rider owns (live/<session>/0001.txt, 0002.txt …), so a helper can follow a test as it happens.
 * Uses a fine-grained token limited to that one repo. One file per chunk, so no read-modify-write is needed.
 */
object LiveShare {
    private const val HEARTBEAT_MS = 60_000L
    private const val MAX_CHUNK_BYTES = 200_000
    private const val MAX_PARTS = 60   // ~12 MB a day at most

    data class Status(
        val on: Boolean = false,
        val session: String? = null,
        val chunks: Int = 0,
        val lastUpload: String? = null,       // time of the last successful upload
        val lastWhat: String? = null,         // "chunk 3 · 4.1 KB" / "manual log" …
        val lastOk: Boolean? = null,          // result of the last attempt
        val lastAttempt: String? = null,      // time of the last attempt (success or not)
        val nextAtMs: Long = 0,               // when the next automatic upload runs
        val idleNote: String? = null,         // "nothing new since 13:19:39"
        val busy: Boolean = false,
        val error: String? = null,
        /** "Upload now": parts that failed after 3 tries ("log-03, log-07"), null when all went up. */
        val failedParts: String? = null,
    )

    val status = MutableStateFlow(Status())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        RideHub.log("ERROR in live share: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
    })
    private var job: Job? = null
    private val kick = Channel<Unit>(Channel.CONFLATED)
    private val stamp get() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    private val clock get() = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
    private val day get() = SimpleDateFormat("dd-MM-yyyy", Locale.US).format(Date())

    private fun kb(n: Int) = if (n < 1024) "$n B" else "%.1f KB".format(n / 1024.0)

    fun start(c: Context) {
        val app = c.applicationContext
        if (job?.isActive == true) return
        val session = stamp
        status.value = Status(on = true, session = session)
        RideHub.log("SHARE live on, session $session")
        job = scope.launch {
            var seq = 0
            var fileName = "$day.txt"
            var offset = RideHub.logDir?.let { File(it, fileName).length() } ?: 0L
            var reportSent = false
            var lastBeat = 0L
            while (isActive) {
                // the state report first, retried until it goes through
                if (!reportSent) reportSent = upload(app, "live/$session/0000-report.txt", Diagnostics.report(app), "session report")

                // heartbeat: a status line every minute, so the helper sees the app is alive and what it sees
                val now = System.currentTimeMillis()
                if (now - lastBeat >= HEARTBEAT_MS) { lastBeat = now; RideHub.log("SHARE beat ${beat()}") }

                val today = "$day.txt"
                if (today != fileName) { fileName = today; offset = 0 }       // midnight: new log file
                val f = RideHub.logDir?.let { File(it, fileName) }
                if (f != null && f.exists() && f.length() > offset) {
                    val bytes = RandomAccessFile(f, "r").use { r ->
                        r.seek(offset)
                        val n = minOf(r.length() - offset, MAX_CHUNK_BYTES.toLong()).toInt()
                        ByteArray(n).also { r.readFully(it) }
                    }
                    val ok = upload(app, "live/$session/%04d.txt".format(seq + 1), String(bytes), "chunk ${seq + 1} · ${kb(bytes.size)}")
                    if (ok) { seq++; offset += bytes.size; status.value = status.value.copy(chunks = seq, idleNote = null) }
                } else if (status.value.lastUpload != null) {
                    status.value = status.value.copy(idleNote = "nothing new since ${status.value.lastUpload}")
                }

                // wait for the next round, or until "Upload now" is tapped
                val waitFrom = System.currentTimeMillis()
                val wait = dev.roninlink.protocol.ShareInterval.ms(
                    Prefs.shareEvery(app), RideHub.link.value == Link.READY, RideHub.nav.value != null,
                    if (RideHub.lastMovingAt > 0) waitFrom - RideHub.lastMovingAt else -1,
                )
                status.value = status.value.copy(nextAtMs = waitFrom + wait)
                withTimeoutOrNull(wait) { kick.receive() }
            }
        }
    }

    fun stop(c: Context) {
        val app = c.applicationContext
        val s = status.value
        job?.cancel(); job = null
        RideHub.log("SHARE live off")
        status.value = s.copy(on = false, nextAtMs = 0)
        // closing report so the helper sees the final state
        s.session?.let { session -> scope.launch { upload(app, "live/$session/9999-report-end.txt", Diagnostics.report(app), "end report") } }
    }

    /**
     * "Upload now". While sharing: run the next round immediately. Not sharing: send today's whole log (last 200 KB)
     * and a state report as live/manual-<time>/.
     */
    fun uploadNow(c: Context) {
        val app = c.applicationContext
        if (job?.isActive == true) { RideHub.log("SHARE upload now"); kick.trySend(Unit); return }
        scope.launch {
            val folder = "live/manual-$stamp"
            RideHub.log("SHARE manual upload $folder")
            // whole day, in parts of ~200 KB cut at line ends (rider 2 Dec 2026: before this only the last 200 KB went up,
            // so an earlier ride the same day was missing)
            val f = RideHub.logDir?.let { File(it, "$day.txt") }
            upload(app, "$folder/report.txt", Diagnostics.report(app), "manual report")
            if (f == null || !f.exists()) { upload(app, "$folder/log.txt", "(no log today)\n", "manual log"); return@launch }
            val bytes = f.readBytes()
            // cut into parts first, then send the newest first (the latest ride matters most), each tried 3 times with
            // backoff and ~1 s between parts; a failed part no longer stops the rest (2 Dec: both uploads ended at part 11)
            val parts = mutableListOf<Pair<Int, Int>>()
            var start = 0
            while (start < bytes.size && parts.size < MAX_PARTS) {
                var end = minOf(bytes.size, start + MAX_CHUNK_BYTES)
                if (end < bytes.size) {
                    var nl = end - 1
                    while (nl > start && bytes[nl] != '\n'.code.toByte()) nl--
                    if (nl > start) end = nl + 1
                }
                parts += start to end; start = end
            }
            val failed = mutableListOf<String>()
            status.value = status.value.copy(failedParts = null)
            for (i in parts.indices.reversed()) {
                val (a, b) = parts[i]
                val text = String(bytes, a, b - a)
                val name = if (parts.size == 1) "log.txt" else "log-%02d.txt".format(i + 1)
                var ok = false
                for (attempt in 1..3) {
                    ok = upload(app, "$folder/$name", text, "manual log ${i + 1}/${parts.size} · ${kb(text.length)}" + if (attempt > 1) " (try $attempt)" else "")
                    if (ok) break
                    delay(2_000L shl (attempt - 1))
                }
                if (!ok) { failed += name.removeSuffix(".txt"); status.value = status.value.copy(failedParts = failed.joinToString(", ")) }
                delay(1_000)
            }
            RideHub.log("SHARE manual upload done: ${parts.size} part(s)" + if (failed.isEmpty()) "" else ", failed ${failed.joinToString(", ")}")
        }
    }

    /** One line of what the app sees right now. */
    private fun beat(): String {
        val t = RideHub.telemetry.value
        val n = RideHub.nav.value
        return "link=${RideHub.link.value} speed=${t.speedKmh ?: "-"} rpm=${t.rpm ?: "-"} gear=${t.gear ?: "-"} " +
            "frames=${t.framesOk} nav=${n?.let { "${it.maneuver}/${it.distanceM}" } ?: "none"} lab=${RideHub.labBusy.value}"
    }

    /** One-off upload to check the repo name and token. Blocking: call off the main thread. */
    fun test(c: Context): String {
        val ok = upload(c.applicationContext, "live/test-$stamp.txt", "RoninLink ${BuildConfig.VERSION_NAME} test upload at $clock\n", "test")
        return if (ok) "Test upload worked" else status.value.error ?: "Test upload failed"
    }

    /** PUT one new file through the GitHub contents API. Never logs the token. */
    private fun upload(c: Context, path: String, text: String, what: String): Boolean = upload(c, path, text.toByteArray(), what)

    /** A crash report as live/crash-<file name> (0.22.5: sent at the crash, so the rider has nothing to do). Blocking. */
    fun uploadCrash(c: Context, f: java.io.File): Boolean =
        runCatching { upload(c.applicationContext, "live/crash-${f.name}", f.readBytes(), "crash report ${f.name}") }.getOrDefault(false)

    /**
     * The same zip as Log → Export diagnostics (all days' logs, crashes, logcat, report), uploaded to
     * live/diag-<time>/RoninLink-diag.zip (rider 2 Dec 2026: live logs lacked what the zip has).
     */
    fun uploadBundle(c: Context) {
        val app = c.applicationContext
        scope.launch {
            val folder = "live/diag-$stamp"
            RideHub.log("SHARE diagnostics bundle $folder")
            val zip = runCatching { Diagnostics.exportBundle(app) }.getOrNull()
            if (zip == null) { status.value = status.value.copy(error = "Could not collect diagnostics", lastOk = false); return@launch }
            upload(app, "$folder/RoninLink-diag.zip", zip.readBytes(), "diagnostics zip · ${kb(zip.length().toInt())}")
        }
    }

    private fun upload(c: Context, path: String, bytes: ByteArray, what: String): Boolean {
        val repo = Prefs.shareRepo(c).trim()
        val token = Prefs.shareToken(c).trim()
        if (repo.isBlank() || token.isBlank() || !repo.contains('/')) {
            status.value = status.value.copy(error = "Set the repo (owner/name) and token first"); return false
        }
        return runCatching {
            val conn = (URL("https://api.github.com/repos/$repo/contents/$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"; doOutput = true; connectTimeout = 15_000; readTimeout = 120_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "RoninLink/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Content-Type", "application/json")
            }
            val body = JSONObject()
                .put("message", "RoninLink $what")
                .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (code == 201 || code == 200) {
                val t = clock
                status.value = status.value.copy(lastUpload = t, lastAttempt = t, lastWhat = what, lastOk = true, error = null)
                true
            } else {
                val err = (conn.errorStream ?: conn.inputStream)?.bufferedReader()?.readText()?.take(200)
                val reason = when (code) {
                    401 -> "Token rejected (401): check or recreate the token"
                    403, 404 -> "No access ($code): token must allow Contents read and write on $repo"
                    else -> "Upload failed ($code): $err"
                }
                status.value = status.value.copy(error = reason, lastOk = false, lastAttempt = clock, lastWhat = what)
                false
            }
        }.getOrElse {
            status.value = status.value.copy(error = "No connection: ${it.message}", lastOk = false, lastAttempt = clock, lastWhat = what)
            false
        }
    }
}
