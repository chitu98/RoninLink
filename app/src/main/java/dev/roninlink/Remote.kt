package dev.roninlink

import android.content.Context
import dev.roninlink.protocol.Coach
import dev.roninlink.protocol.Frame
import dev.roninlink.protocol.Maneuver
import dev.roninlink.protocol.RemoteConfig
import dev.roninlink.protocol.TurnCodes
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Tests and settings that arrive without a new APK. Two files on the public repo's "remote" branch (CI builds
 * only on main, so changing them makes no build):
 *  - config.json: numbers the app uses (see [RemoteConfig]) plus arrow-code and Maps-icon overrides.
 *  - recipes.json: Lab tests as data (frames to send, how often, for how long). They run only when stopped.
 * Both are cached, so the last good copy works offline. No personal data goes in either file.
 */
object Remote {
    private const val BASE = "https://raw.githubusercontent.com/chitu98/RoninLink/remote/"

    /** Each frame may carry its own checksum choice (null = the step's): nav frames need one, status frames must not. */
    data class Step(val label: String, val frames: List<Pair<ByteArray, Boolean?>>, val checksum: Boolean, val everyMs: Long, val holdMs: Long)
    data class Recipe(val id: String, val title: String, val help: String, val steps: List<Step>, val verbose: Boolean)

    @Volatile var lastResult: String = "not checked yet"
        private set

    /** Load the cached copies (app start), then [refresh] from the network when possible. */
    fun loadCached(c: Context) {
        val p = c.getSharedPreferences("remote", Context.MODE_PRIVATE)
        p.getString("config", null)?.let { runCatching { apply(parseConfig(it)) } }
        p.getString("recipes", null)?.let { runCatching { RideHub.recipes.value = parseRecipes(it) } }
    }

    /** Download both files (call off the main thread). Returns a one-line result for the UI and log. */
    fun refresh(c: Context): String {
        val p = c.getSharedPreferences("remote", Context.MODE_PRIVATE)
        val out = mutableListOf<String>()
        fetch("config.json")?.let { txt ->
            runCatching { apply(parseConfig(txt)); p.edit().putString("config", txt).apply(); out += "settings ok" }
                .onFailure { out += "settings unreadable (${it.message})" }
        } ?: out.add("settings not reachable")
        fetch("recipes.json")?.let { txt ->
            runCatching {
                val r = parseRecipes(txt); RideHub.recipes.value = r; p.edit().putString("recipes", txt).apply()
                out += "${r.size} test(s)"
            }.onFailure { out += "tests unreadable (${it.message})" }
        } ?: out.add("tests not reachable")
        lastResult = out.joinToString(", ")
        RideHub.log("REMOTE $lastResult")
        return lastResult
    }

    private fun fetch(name: String): String? = runCatching {
        val c = (URL(BASE + name + "?t=" + System.currentTimeMillis() / 60_000).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000; useCaches = false
        }
        try { if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null } finally { c.disconnect() }
    }.getOrNull()

    private fun apply(cfg: RemoteConfig) {
        RideHub.config.value = cfg
        TurnCodes.overrides = cfg.codeOverrides.mapNotNull { (k, v) -> runCatching { Maneuver.valueOf(k) to v }.getOrNull() }.toMap()
    }

    fun parseConfig(txt: String): RemoteConfig {
        val j = JSONObject(txt)
        val d = RemoteConfig()
        fun map(key: String): Map<String, Any> = j.optJSONObject(key)?.let { o -> o.keys().asSequence().associateWith { o.get(it) } } ?: emptyMap()
        val coach = j.optJSONObject("coach")
        val dc = Coach.Config()
        return RemoteConfig(
            switchDistanceM = j.optInt("switchDistanceM", d.switchDistanceM),
            switchSeconds = j.optInt("switchSeconds", d.switchSeconds),
            holdBelowM = j.optInt("holdBelowM", d.holdBelowM),
            scrollStepMs = j.optLong("scrollStepMs", d.scrollStepMs).coerceAtLeast(400),
            scrollPauseMs = j.optLong("scrollPauseMs", d.scrollPauseMs),
            textRefreshMs = j.optLong("textRefreshMs", d.textRefreshMs).coerceIn(1000, 8000),
            menuItemMs = j.optLong("menuItemMs", d.menuItemMs).coerceIn(1500, 10_000),
            menuPickGraceMs = j.optLong("menuPickGraceMs", d.menuPickGraceMs).coerceIn(0, 5_000),
            menuReleaseWaitMs = j.optLong("menuReleaseWaitMs", d.menuReleaseWaitMs).coerceIn(0, 15_000),
            shortDistanceMode = j.optString("shortDistanceMode", d.shortDistanceMode),
            hintWindowM = j.optInt("hintWindowM", d.hintWindowM),
            textArrowBelowM = j.optInt("textArrowBelowM", d.textArrowBelowM),
            arrowFlashMs = j.optLong("arrowFlashMs", d.arrowFlashMs).coerceIn(0, 5_000),
            stopStatsAfterMs = j.optLong("stopStatsAfterMs", d.stopStatsAfterMs).coerceIn(0, 60_000),
            iconManeuvers = map("iconManeuvers").mapValues { it.value.toString() },
            codeOverrides = map("codeOverrides").mapValues { (it.value as Number).toInt() },
            coach = if (coach == null) dc else Coach.Config(
                sweetLow = coach.optInt("sweetLow", dc.sweetLow), sweetHigh = coach.optInt("sweetHigh", dc.sweetHigh),
                upRpm = coach.optInt("upRpm", dc.upRpm), upMaxThrottle = coach.optInt("upMaxThrottle", dc.upMaxThrottle),
                downRpm = coach.optInt("downRpm", dc.downRpm), downMinThrottle = coach.optInt("downMinThrottle", dc.downMinThrottle),
                easeJump = coach.optInt("easeJump", dc.easeJump), holdMs = coach.optLong("holdMs", dc.holdMs),
            ),
        )
    }

    fun parseRecipes(txt: String): List<Recipe> {
        val arr = JSONObject(txt).optJSONArray("recipes") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val r = arr.getJSONObject(i)
            val steps = r.getJSONArray("steps")
            Recipe(
                id = r.getString("id"), title = r.optString("title", r.getString("id")), help = r.optString("help", ""),
                verbose = r.optBoolean("verbose", false),
                steps = (0 until steps.length()).map { k ->
                    val s = steps.getJSONObject(k)
                    val frames = s.getJSONArray("frames")
                    Step(
                        label = s.optString("label", "${k + 1}"),
                        frames = (0 until frames.length()).map { f ->
                            val o = frames.optJSONObject(f)
                            val hex = o?.getString("hex") ?: frames.getString(f)
                            val cs = if (o != null && o.has("checksum")) o.getBoolean("checksum") else null
                            (Frame.parseHex(hex)?.takeIf { it.size == Frame.SIZE } ?: error("bad frame in ${r.getString("id")}")) to cs
                        },
                        checksum = s.optBoolean("checksum", false),
                        everyMs = s.optLong("everyMs", 1000).coerceAtLeast(300),
                        holdMs = (s.optDouble("holdS", 4.0) * 1000).toLong().coerceIn(500, 60_000),
                    )
                },
            )
        }
    }
}
