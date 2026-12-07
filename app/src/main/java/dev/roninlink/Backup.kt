package dev.roninlink

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Backup of everything the rider would miss after a reset or a new phone (rider 2 Dec 2026): settings, saved bike,
 * places, chain history, fuel calibration, rides.jsonl and refuels.jsonl. One JSON file, saved where the rider picks
 * or pushed to the private log repo (backups/backup-<time>.json). The GitHub token is never put in a backup.
 * Restore merges: rides and fill-ups already on the phone are kept, duplicates dropped.
 */
object Backup {
    private const val PREFS = "ronin"
    private val NEVER = setOf("shareToken", "shareRepo")
    private val DATA_FILES = listOf("rides.jsonl", "refuels.jsonl", "trips.jsonl", "reports.jsonl")
    const val DIR = "backups"

    data class Status(val busy: Boolean = false, val message: String? = null, val ok: Boolean = true)
    val status = MutableStateFlow(Status())

    private fun stamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    fun fileName() = "roninlink-backup-${stamp()}.json"

    fun snapshot(c: Context): String {
        val prefs = JSONObject()
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.forEach { (k, v) ->
            if (k in NEVER || v == null) return@forEach
            val (type, value) = when (v) {
                is String -> "s" to v
                is Int -> "i" to v
                is Long -> "l" to v
                is Float -> "f" to v.toDouble()
                is Boolean -> "b" to v
                is Set<*> -> "set" to JSONArray(v.map { it.toString() })
                else -> return@forEach
            }
            prefs.put(k, JSONObject().put("t", type).put("v", value))
        }
        val files = JSONObject()
        DATA_FILES.forEach { n -> File(c.filesDir, n).takeIf { it.exists() }?.let { files.put(n, it.readText()) } }
        return JSONObject()
            .put("app", "RoninLink").put("format", 1).put("version", BuildConfig.VERSION_NAME)
            .put("created", System.currentTimeMillis())
            .put("rides", Rides.load(c).size).put("refuels", Refuels.load(c).size)
            .put("prefs", prefs).put("files", files)
            .toString()
    }

    /** Returns a short summary; throws on a file that is not a RoninLink backup. */
    fun restore(c: Context, text: String): String {
        val j = JSONObject(text)
        require(j.optString("app") == "RoninLink") { "Not a RoninLink backup" }
        val ed = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        val prefs = j.optJSONObject("prefs") ?: JSONObject()
        prefs.keys().forEach { k ->
            if (k in NEVER) return@forEach
            val e = prefs.getJSONObject(k)
            when (e.optString("t")) {
                "s" -> ed.putString(k, e.getString("v"))
                "i" -> ed.putInt(k, e.getInt("v"))
                "l" -> ed.putLong(k, e.getLong("v"))
                "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                "b" -> ed.putBoolean(k, e.getBoolean("v"))
                "set" -> e.getJSONArray("v").let { a -> ed.putStringSet(k, List(a.length()) { a.getString(it) }.toSet()) }
            }
        }
        ed.apply()
        val files = j.optJSONObject("files") ?: JSONObject()
        var added = 0
        DATA_FILES.forEach { n ->
            if (!files.has(n)) return@forEach
            val f = File(c.filesDir, n)
            val mine = if (f.exists()) f.readLines().filter { it.isNotBlank() } else emptyList()
            val theirs = files.getString(n).lines().filter { it.isNotBlank() }
            val key = if (n == "rides.jsonl") "start" else "t"
            val seen = mine.mapNotNull { runCatching { JSONObject(it).get(key).toString() }.getOrNull() }.toMutableSet()
            val extra = theirs.filter { l -> runCatching { JSONObject(l).get(key).toString() }.getOrNull()?.let { seen.add(it) } == true }
            val all = (mine + extra).sortedBy { runCatching { JSONObject(it).getLong(key) }.getOrDefault(0L) }
            f.writeText(all.joinToString("\n", postfix = "\n"))
            added += extra.size
        }
        val made = j.optLong("created").takeIf { it > 0 }?.let { SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault()).format(Date(it)) } ?: "?"
        RideHub.log("BACKUP restored from $made: settings + $added rides/fill-ups added")
        return "Restored backup of $made: settings and $added rides/fill-ups added. Close and reopen the app."
    }

    /** Rides as CSV for a spreadsheet. */
    fun ridesCsv(c: Context): File {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val price = Prefs.petrolPrice(c)
        val sb = StringBuilder("start,end,minutes,km,avg_kmh,top_kmh,max_rpm,score,fuel_l,idle_l,km_per_l,cost_rs,harsh_brakes,harsh_accels,throttle_jerks,over_rev_s,lugging_s,climb_m,rain_s,urban_s,dte_start,dte_end\n")
        Rides.load(c).forEach { r ->
            val fuelL = r.fuelMl / 1000.0
            val kmpl = if (fuelL > 0.05) r.distanceKm / fuelL else null
            sb.append(listOf(
                fmt.format(Date(r.startMs)), fmt.format(Date(r.endMs)), (r.endMs - r.startMs) / 60_000,
                "%.2f".format(Locale.US, r.distanceKm), r.avgMovingKmh, r.topSpeedKmh, r.maxRpm, r.score,
                "%.3f".format(Locale.US, fuelL), "%.3f".format(Locale.US, r.idleMl / 1000.0),
                kmpl?.let { "%.1f".format(Locale.US, it) } ?: "", "%.0f".format(Locale.US, fuelL * price),
                r.harshBrakes, r.harshAccels, r.throttleJerks, r.overRevSec, r.luggingSec,
                r.breakdown?.climbM ?: "", r.breakdown?.rainSec ?: "", r.breakdown?.urbanSec ?: "",
                r.dteStart ?: "", r.dteEnd ?: "",
            ).joinToString(",")).append('\n')
        }
        val out = File(c.cacheDir, "export").apply { mkdirs() }
        return File(out, "roninlink-rides-${stamp()}.csv").apply { writeText(sb.toString()) }
    }

    // ---- private log repo (same repo + token as live share) ----

    private fun gh(c: Context, path: String, method: String = "GET", raw: Boolean = false): HttpURLConnection {
        val repo = Prefs.shareRepo(c).trim(); val token = Prefs.shareToken(c).trim()
        require(repo.contains('/') && token.isNotBlank()) { "Set the repo and token under Share live first" }
        return (URL("https://api.github.com/repos/$repo/contents/$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 15_000; readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", if (raw) "application/vnd.github.raw" else "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "RoninLink/${BuildConfig.VERSION_NAME}")
        }
    }

    private fun fail(code: Int) = when (code) {
        401 -> "Token rejected (401)"
        403, 404 -> "No access ($code): the token needs Contents read and write"
        else -> "GitHub error $code"
    }

    /** Blocking: call off the main thread. */
    fun push(c: Context, reason: String): Boolean {
        status.value = Status(busy = true, message = "Backing up…")
        val r = runCatching {
            val conn = gh(c, "$DIR/backup-${stamp()}.json", "PUT").apply { doOutput = true; setRequestProperty("Content-Type", "application/json") }
            val body = JSONObject().put("message", "RoninLink backup ($reason)")
                .put("content", Base64.encodeToString(snapshot(c).toByteArray(), Base64.NO_WRAP))
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (code != 200 && code != 201) error(fail(code))
        }
        val t = SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date())
        status.value = r.fold({ Status(message = "Backed up to GitHub at $t") }, { Status(message = "Backup failed: ${it.message}", ok = false) })
        if (r.isSuccess) Prefs.setLastBackupAt(c, System.currentTimeMillis())
        RideHub.log("BACKUP push ($reason): ${status.value.message}")
        return r.isSuccess
    }

    /** Blocking: downloads the newest backups/backup-*.json and restores it. */
    fun pullLatest(c: Context) {
        status.value = Status(busy = true, message = "Looking for backups…")
        status.value = runCatching {
            val list = gh(c, DIR).let { conn ->
                if (conn.responseCode == 404) error("No backups on GitHub yet")
                if (conn.responseCode != 200) error(fail(conn.responseCode))
                JSONArray(conn.inputStream.bufferedReader().readText())
            }
            val newest = List(list.length()) { list.getJSONObject(it).getString("name") }
                .filter { it.startsWith("backup-") && it.endsWith(".json") }.maxOrNull() ?: error("No backups on GitHub yet")
            val text = gh(c, "$DIR/$newest", raw = true).let { conn ->
                if (conn.responseCode != 200) error(fail(conn.responseCode))
                conn.inputStream.bufferedReader().readText()
            }
            Status(message = restore(c, text).also { pullPhoto(c) })
        }.getOrElse { Status(message = "Restore failed: ${it.message}", ok = false) }
    }

    private const val PHOTO = "bike-photo.png"

    /** The bike photo goes to the private repo once when chosen (0.23.0), so a restore brings it back. Blocking. */
    fun pushPhoto(c: Context): Boolean = runCatching {
        if (Prefs.shareToken(c).isBlank() || !BikePhoto.exists(c)) return false
        // an existing file needs its sha to be replaced
        val sha = gh(c, "$DIR/$PHOTO").let { conn -> if (conn.responseCode == 200) JSONObject(conn.inputStream.bufferedReader().readText()).optString("sha") else null }
        val conn = gh(c, "$DIR/$PHOTO", "PUT").apply { doOutput = true; setRequestProperty("Content-Type", "application/json") }
        val body = JSONObject().put("message", "RoninLink bike photo")
            .put("content", android.util.Base64.encodeToString(BikePhoto.file(c).readBytes(), android.util.Base64.NO_WRAP))
        sha?.takeIf { it.isNotBlank() }?.let { body.put("sha", it) }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val ok = conn.responseCode in 200..201
        RideHub.log("PHOTO ${if (ok) "saved to the backup repo" else "backup failed (${conn.responseCode})"}"); ok
    }.getOrElse { RideHub.log("PHOTO backup failed: ${it.javaClass.simpleName}"); false }

    /** After a restore: fetch the bike photo if this phone has none. */
    private fun pullPhoto(c: Context) = runCatching {
        if (BikePhoto.exists(c)) return@runCatching
        val conn = gh(c, "$DIR/$PHOTO", raw = true)
        if (conn.responseCode == 200) {
            BikePhoto.file(c).outputStream().use { out -> conn.inputStream.use { it.copyTo(out) } }
            BikePhoto.version.value++; RideHub.log("PHOTO restored from the backup repo")
        }
    }

    /** After each ride (opt-in), off the ride thread. */
    fun afterRide(c: Context) {
        if (!Prefs.autoBackup(c)) return
        val app = c.applicationContext
        Thread { push(app, "after ride") }.start()
    }
}
