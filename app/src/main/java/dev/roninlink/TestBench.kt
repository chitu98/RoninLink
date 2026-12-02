package dev.roninlink

import android.content.Context
import android.location.Geocoder
import dev.roninlink.protocol.LogReplay
import dev.roninlink.protocol.NavState
import dev.roninlink.protocol.SimRoute
import dev.roninlink.protocol.SimStep
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Cluster tab test bench (rider 2 Dec 2026): scenarios, log replays and routes to any place, stepped on the phone
 * while parked. Nav steps go into [RideHub.nav], so the ride's own loop sends them (arrow, text line, icons, write
 * rate) exactly as on a ride. The rider marks each step ✓/✗ with a note; marks go into the log as "TEST …" lines.
 * Scenarios can also come from the remote branch (scenarios.json) without a new build.
 */
object Bench {
    /**
     * type: maps (title/text/street), caller, message, song (value = text), menu-open, menu-pick, brightness
     * (value = level), mode (watch the MODE button), note (instruction only), clear (end navigation).
     */
    data class Step(
        val type: String, val label: String, val expect: String = "",
        val title: String? = null, val text: String? = null, val street: String? = null, val value: String? = null,
    )
    data class Scenario(val id: String, val title: String, val help: String, val steps: List<Step>, val remote: Boolean = false)

    val remote = MutableStateFlow<List<Scenario>>(emptyList())
    val sendToBike = MutableStateFlow(true)
    val tally = MutableStateFlow(0 to 0)
    @Volatile private var ownNav: NavState? = null

    fun all(): List<Scenario> = builtIn.filter { b -> remote.value.none { it.id == b.id } } + remote.value

    /** Null when frames may go to the bike now, else why not. */
    fun blocked(): String? = when {
        RideHub.link.value != Link.READY -> "Bike not connected: the steps show on the phone only"
        (RideHub.telemetry.value.speedKmh ?: 0) > 0 -> "Bike is moving: tests run only when stopped"
        RideHub.nav.value != null && RideHub.nav.value !== ownNav -> "Google Maps is navigating: stop it to test"
        RideService.instance == null -> "App service not running"
        else -> null
    }

    fun live() = sendToBike.value && blocked() == null

    /** Put a simulated Maps step on the bike (or nothing when phone-only). */
    fun showNav(n: NavState?) {
        if (!live()) return
        ownNav = n
        RideHub.nav.value = n
    }

    /** End the simulated navigation (only ours; never a real Maps one). */
    fun release() {
        val own = ownNav ?: return
        if (RideHub.nav.value === own) RideHub.nav.value = null
        ownNav = null
    }

    /** Non-navigation steps: run them on the bike when live. */
    fun run(step: Step) {
        if (!live()) return
        val svc = RideService.instance ?: return
        when (step.type) {
            "caller" -> svc.sendCaller(step.value ?: "TEST CALLER", 20)
            "message", "song" -> svc.flashText(step.value ?: "TEST", 10)
            "menu-open" -> svc.benchOpenMenu()
            "menu-pick" -> svc.onIButtonLong(simulated = true)
            "brightness" -> step.value?.toIntOrNull()?.let { svc.setBrightness(it) }
            "clear" -> release()
        }
    }

    fun mark(where: String, step: String, ok: Boolean, note: String, extra: String = "") {
        val (good, bad) = tally.value
        tally.value = if (ok) good + 1 to bad else good to bad + 1
        RideHub.log("TEST $where · $step: ${if (ok) "OK" else "DIFF"}${if (extra.isNotBlank()) " ($extra)" else ""}${if (note.isNotBlank()) " · note: $note" else ""}")
    }

    // ---------------------------------------------------------------- scenarios

    private fun maps(label: String, title: String, expect: String = "", street: String? = null, text: String? = null) =
        Step("maps", label, expect, title, text, street)

    private fun approach(instr: String, dists: List<Int>, expectNear: String, street: String? = null) = buildList {
        dists.forEach { d -> add(maps("$d m", "${SimRoute.distanceText(d)} · $instr", if (d < 100) expectNear else "", street)) }
        add(maps("now", instr, expectNear, street))
    }

    private val turnDists = listOf(400, 200, 100, 90, 60, 30)

    val builtIn: List<Scenario> = listOf(
        Scenario("right-turn", "Right turn", "A right turn from 400 m to now.",
            approach("Turn right onto Sample Rd", turnDists, "Right arrow; below 100 m the distance counts in tens (09 = 90 m)") + Step("clear", "end")),
        Scenario("left-turn", "Left turn", "A left turn from 400 m to now.",
            approach("Turn left onto Sample Rd", turnDists, "Left arrow; below 100 m the distance counts in tens") + Step("clear", "end")),
        Scenario("roundabout-straight", "Roundabout: straight on", "Maps: \"At the roundabout, continue straight\".",
            approach("At the roundabout, continue straight to stay on Sample Rd", listOf(600, 300, 100, 50), "Roundabout picture with the straight-on exit") + Step("clear", "end")),
        Scenario("roundabout-3rd", "Roundabout: 3rd exit", "Maps: \"take the 3rd exit\".",
            approach("At the roundabout, take the 3rd exit onto Lake Rd", listOf(500, 200, 80), "Roundabout picture with the exit marked") + Step("clear", "end")),
        Scenario("flyover", "Flyover (keep left)", "The 2 Dec ride: the flyover word must stay on the text line near the fork.",
            approach("Keep left to take the flyover", listOf(1200, 400, 200, 90), "< FLYOVER held on the text line, no arrows in between",
                street = "towards Sample Nagar / 100 Feet Rd") + Step("clear", "end")),
        Scenario("u-turn", "U-turn", "U-turn arrow (India style).",
            approach("Make a U-turn", listOf(300, 100, 50), "U-turn arrow") + Step("clear", "end")),
        Scenario("back-to-back", "Turns back to back", "A right turn, then a left 80 m later.",
            listOf(maps("right 100 m", "100 m · Turn right onto Sample Rd"), maps("right now", "Turn right onto Sample Rd"),
                maps("left 80 m", "80 m · Turn left onto Next Rd", "Left arrow at once, text switches to the next road"),
                maps("left now", "Turn left onto Next Rd"), Step("clear", "end"))),
        Scenario("arrival", "Arrival", "Destination on the right, then arrived.",
            listOf(maps("200 m", "200 m · Destination will be on the right"), maps("50 m", "50 m · Destination will be on the right"),
                maps("arrived", "Arriving", "Destination flag; text line shows the place name", text = "at Sample Place"), Step("clear", "end"))),
        Scenario("caller", "Incoming call", "Caller screen with a long name.",
            listOf(Step("caller", "long name", "Caller screen; a name over 10 characters scrolls", value = "SAMPLE LONGNAME CALLER"),
                Step("caller", "short name", "Caller screen with the name", value = "SAMPLE"))),
        Scenario("text-line", "Text line / song", "Message line and song title.",
            listOf(Step("song", "song title", "Song title on the text line for 10 s", value = "TEST SONG TITLE"),
                Step("message", "short text", "TEST shown for 10 s", value = "TEST"))),
        Scenario("menu", "i-button menu", "Opens the menu with your Timing setting. Tap \"Pick now\" (or long-press the i-button) when the item you want shows.",
            listOf(Step("menu-open", "open menu", "Menu items one by one, each for your menu time"),
                Step("menu-pick", "pick now", "The item that was showing runs (or its submenu opens)"),
                Step("note", "real button", "Now open the menu with two long presses of the real i-button and pick an item"))),
        Scenario("brightness", "Brightness", "Each level for as long as you like.",
            listOf("2", "3", "4", "5", "6").map { Step("brightness", "level $it", if (it == "6") "Full brightness" else "Dimmer than the step before", value = it)} ),
        Scenario("mode-button", "MODE button", "Does a MODE press always switch Urban/Rain? Watch the cluster's mode after each.",
            listOf(Step("mode", "short press", "Press MODE once quickly"),
                Step("mode", "hold 2 s", "Hold MODE for 2 seconds"),
                Step("mode", "hold 5 s", "Hold MODE for 5 seconds"),
                Step("mode", "double press", "Press MODE twice quickly"))),
    )

    fun parseScenarios(txt: String): List<Scenario> {
        val arr = JSONObject(txt).optJSONArray("scenarios") ?: JSONArray()
        fun JSONObject.s(k: String) = if (isNull(k) || !has(k)) null else optString(k)
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val st = o.optJSONArray("steps") ?: JSONArray()
            Scenario(o.getString("id"), o.optString("title", o.getString("id")), o.optString("help"),
                List(st.length()) { k ->
                    val s = st.getJSONObject(k)
                    Step(s.optString("type", "maps"), s.optString("label", "step ${k + 1}"), s.optString("expect"),
                        s.s("title"), s.s("text"), s.s("street"), s.s("value"))
                }, remote = true)
        }
    }

    // ---------------------------------------------------------------- replay and routes

    /** Navigation trips in the last [days] days of logs, newest first. Blocking. */
    fun trips(days: Int = 7): List<Pair<String, LogReplay.Trip>> {
        val dir = RideHub.logDir ?: return emptyList()
        val fmt = SimpleDateFormat("dd-MM-yyyy", Locale.US)
        val files = dir.listFiles { f -> f.name.endsWith(".txt") }.orEmpty()
            .mapNotNull { f -> runCatching { fmt.parse(f.name.removeSuffix(".txt"))!!.time to f }.getOrNull() }
            .sortedByDescending { it.first }.take(days)
        return files.flatMap { (_, f: File) ->
            val day = f.name.removeSuffix(".txt").substring(0, 5)
            f.useLines { LogReplay.trips(it) }.reversed().map { day to it }
        }
    }

    @Suppress("DEPRECATION")
    private fun geocode(c: Context, q: String): Pair<Double, Double> {
        Regex("""^\s*(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)\s*$""").find(q)?.let { return it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }
        val a = Geocoder(c, Locale.getDefault()).getFromLocationName(q, 1)?.firstOrNull() ?: error("Place not found: $q")
        return a.latitude to a.longitude
    }

    /**
     * Route between two places (names, addresses or "lat,lng") from OpenStreetMap's public routing server, as Maps-style
     * steps. Blocking. Sends only the two coordinates.
     */
    fun route(c: Context, from: String, to: String): List<SimStep> {
        val (la1, lo1) = geocode(c, from)
        val (la2, lo2) = geocode(c, to)
        val conn = (URL("https://router.project-osrm.org/route/v1/driving/$lo1,$la1;$lo2,$la2?steps=true&overview=false").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("User-Agent", "RoninLink/${BuildConfig.VERSION_NAME}")
        }
        val body = try {
            if (conn.responseCode != 200) error("Route server error ${conn.responseCode}")
            conn.inputStream.bufferedReader().readText()
        } finally { conn.disconnect() }
        val j = JSONObject(body)
        if (j.optString("code") != "Ok") error("No route: ${j.optString("message", j.optString("code"))}")
        val steps = j.getJSONArray("routes").getJSONObject(0).getJSONArray("legs").getJSONObject(0).getJSONArray("steps")
        val legs = List(steps.length()) { i ->
            val s = steps.getJSONObject(i); val m = s.getJSONObject("maneuver")
            SimRoute.Leg(m.optString("type"), if (m.has("modifier")) m.optString("modifier") else null, s.optString("name"),
                s.optDouble("distance", 0.0), if (m.has("exit")) m.optInt("exit") else null)
        }
        RideHub.log("TEST route ready: ${legs.size} OSM steps, %.1f km".format(legs.sumOf { it.distanceM } / 1000))
        return SimRoute.steps(legs, to.substringBefore(',').trim())
    }
}
