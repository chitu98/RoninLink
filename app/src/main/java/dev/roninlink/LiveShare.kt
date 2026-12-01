package dev.roninlink

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
 * "Share live": every [INTERVAL_MS] the new lines of today's session log are uploaded as a new file to a private
 * GitHub repo the rider owns (live/<session>/0001.txt, 0002.txt …), so a helper can follow a test as it happens.
 * Uses a fine-grained token limited to that one repo. One file per chunk, so no read-modify-write is needed.
 */
object LiveShare {
    private const val INTERVAL_MS = 20_000L
    private const val MAX_CHUNK_BYTES = 200_000

    data class Status(
        val on: Boolean = false,
        val session: String? = null,
        val chunks: Int = 0,
        val lastUpload: String? = null,
        val error: String? = null,
    )

    val status = MutableStateFlow(Status())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val stamp get() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    private val clock get() = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
    private val day get() = SimpleDateFormat("dd-MM-yyyy", Locale.US).format(Date())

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
            // the state report first, so the session starts with context
            upload(app, "live/$session/0000-report.txt", Diagnostics.report(app), "report")
            while (isActive) {
                delay(INTERVAL_MS)
                val today = "$day.txt"
                if (today != fileName) { fileName = today; offset = 0 }       // midnight: new log file
                val f = RideHub.logDir?.let { File(it, fileName) } ?: continue
                if (!f.exists() || f.length() <= offset) continue
                val bytes = RandomAccessFile(f, "r").use { r ->
                    r.seek(offset)
                    val n = minOf(r.length() - offset, MAX_CHUNK_BYTES.toLong()).toInt()
                    ByteArray(n).also { r.readFully(it) }
                }
                seq++
                val ok = upload(app, "live/$session/%04d.txt".format(seq), String(bytes), "chunk $seq")
                if (ok) offset += bytes.size else seq--
            }
        }
    }

    fun stop(c: Context) {
        val app = c.applicationContext
        val s = status.value
        job?.cancel(); job = null
        RideHub.log("SHARE live off")
        status.value = s.copy(on = false)
        // closing report so the helper sees the final state
        s.session?.let { session -> scope.launch { upload(app, "live/$session/9999-report-end.txt", Diagnostics.report(app), "end report") } }
    }

    /** One-off upload to check the repo name and token. Blocking: call off the main thread. */
    fun test(c: Context): String {
        val ok = upload(c.applicationContext, "live/test-$stamp.txt", "RoninLink ${BuildConfig.VERSION_NAME} test upload at $clock\n", "test")
        return if (ok) "Test upload worked" else status.value.error ?: "Test upload failed"
    }

    /** PUT one new file through the GitHub contents API. Never logs the token. */
    private fun upload(c: Context, path: String, text: String, what: String): Boolean {
        val repo = Prefs.shareRepo(c).trim()
        val token = Prefs.shareToken(c).trim()
        if (repo.isBlank() || token.isBlank() || !repo.contains('/')) {
            status.value = status.value.copy(error = "Set the repo (owner/name) and token first"); return false
        }
        return runCatching {
            val conn = (URL("https://api.github.com/repos/$repo/contents/$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"; doOutput = true; connectTimeout = 15_000; readTimeout = 30_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "RoninLink/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Content-Type", "application/json")
            }
            val body = JSONObject()
                .put("message", "RoninLink $what")
                .put("content", Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP))
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (code == 201 || code == 200) {
                status.value = status.value.copy(
                    chunks = status.value.chunks + if (what.startsWith("chunk")) 1 else 0,
                    lastUpload = clock, error = null,
                )
                true
            } else {
                val err = (conn.errorStream ?: conn.inputStream)?.bufferedReader()?.readText()?.take(200)
                val reason = when (code) {
                    401 -> "Token rejected (401): check or recreate the token"
                    403, 404 -> "No access ($code): token must allow Contents read and write on $repo"
                    else -> "Upload failed ($code): $err"
                }
                status.value = status.value.copy(error = reason)
                false
            }
        }.getOrElse {
            status.value = status.value.copy(error = "No connection: ${it.message}")
            false
        }
    }
}
