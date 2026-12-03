package dev.roninlink

import android.content.Context
import dev.roninlink.protocol.RefuelDetect
import dev.roninlink.protocol.Telemetry
import dev.roninlink.protocol.TripMeter
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File

/**
 * Trip A/B snapshots and the app's own trip meters (rider 3 Dec 2026, after another app changed the bike's trips).
 * The bike's Trip A/B cannot be set from the phone, so the app keeps:
 *  * snapshots of ODO + Trip A + Trip B (by hand, once a day, and automatically when a bike trip drops = was reset),
 *  * "Long ride": reset when you start one,
 *  * "Since refuel": reset when a fill-up is logged or the fuel gauge jumps up while stopped.
 * Distance comes from the bike's trip counters (0.1 km), see [TripMeter].
 */
object Trips {
    data class Meter(val startMs: Long, val startOdo: Double?, val km: Double, val why: String = "")
    data class Snap(val t: Long, val odo: Double?, val a: Double?, val b: Double?, val note: String)

    val ride = MutableStateFlow<Meter?>(null)
    val fuel = MutableStateFlow<Meter?>(null)
    val snapsVersion = MutableStateFlow(0)

    private var meter = TripMeter()
    private val refuel = RefuelDetect()
    private var loaded = false
    private var caught = false
    private var savedKm = 0.0
    private var lastSave = 0L

    private fun p(c: Context) = c.getSharedPreferences("ronin", Context.MODE_PRIVATE)
    private fun file(c: Context) = File(c.filesDir, "trips.jsonl")

    private fun Meter.json() = JSONObject().put("t", startMs).put("odo", startOdo ?: JSONObject.NULL).put("km", km).put("why", why).toString()
    private fun meterOf(s: String?): Meter? = s?.let {
        runCatching { val j = JSONObject(it); Meter(j.getLong("t"), if (j.isNull("odo")) null else j.getDouble("odo"), j.getDouble("km"), j.optString("why")) }.getOrNull()
    }

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        ride.value = meterOf(p(c).getString("trip_ride", null))
        fuel.value = meterOf(p(c).getString("trip_fuel", null))
    }

    private fun save(c: Context) {
        p(c).edit().apply {
            ride.value?.let { putString("trip_ride", it.json()) } ?: remove("trip_ride")
            fuel.value?.let { putString("trip_fuel", it.json()) } ?: remove("trip_fuel")
        }.apply()
    }

    private fun saveLast(c: Context, t: Telemetry) {
        p(c).edit().putString("trip_last", JSONObject().put("b", t.tripBKm ?: JSONObject.NULL).put("odo", t.odometerKm ?: JSONObject.NULL).toString()).apply()
    }

    private fun add(c: Context, km: Double) {
        if (km <= 0) return
        ride.value = ride.value?.let { it.copy(km = it.km + km) }
        fuel.value = fuel.value?.let { it.copy(km = it.km + km) }
        savedKm += km
    }

    /** Every bike reading. */
    fun feed(c: Context, t: Telemetry, speedKmh: Int, now: Long = System.currentTimeMillis()) {
        load(c)
        if (t.odometerKm == null && t.tripBKm == null) return
        if (!caught && t.odometerKm != null && t.tripBKm != null) {
            caught = true
            // distance ridden without the phone (or with another app) since the last reading
            val last = runCatching { JSONObject(p(c).getString("trip_last", "")!!) }.getOrNull()
            val km = TripMeter.catchUp(
                last?.takeIf { !it.isNull("b") }?.getDouble("b"), last?.takeIf { !it.isNull("odo") }?.getDouble("odo"), t.tripBKm, t.odometerKm,
            )
            if (km > 0) { RideHub.log("TRIP %.1f km ridden while not connected".format(km)); add(c, km) }
            if (fuel.value == null) fuel.value = Meter(now, t.odometerKm, 0.0, "first use")
            val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date(now))
            if (p(c).getString("trip_snapDay", "") != today) {
                p(c).edit().putString("trip_snapDay", today).apply()
                snapshot(c, t, "daily")
            }
            save(c)
        }
        val step = meter.feed(t.tripAKm, t.tripBKm, t.odometerKm)
        step.reset?.let { (name, before, after) ->
            RideHub.log("TRIP bike Trip $name went from %.1f to %.1f at ODO %s: reset (snapshot saved)".format(before, after, t.odometerKm?.toInt() ?: "?"))
            val a = if (name == "A") before else t.tripAKm
            val b = if (name == "B") before else t.tripBKm
            addSnap(c, Snap(now, t.odometerKm, a, b, "before Trip $name reset (now %.1f)".format(after)))
        }
        add(c, step.km)
        if (refuel.feed(now, t.fuelRaw, speedKmh)) resetFuel(c, t.odometerKm, "fuel gauge went up")
        if (savedKm >= 0.5 || now - lastSave > 60_000) { savedKm = 0.0; lastSave = now; save(c); saveLast(c, t) }
    }

    /** Link lost: the next reading catches up from the saved values (riding without the phone). */
    fun disconnected() { caught = false; meter = TripMeter() }

    fun startRide(c: Context, odo: Double?) {
        load(c)
        ride.value?.let { addSnap(c, Snap(System.currentTimeMillis(), odo, null, null, "long ride ended: %.1f km".format(it.km))) }
        ride.value = Meter(System.currentTimeMillis(), odo, 0.0, "started")
        RideHub.log("TRIP long ride started at ODO ${odo?.toInt() ?: "?"}")
        save(c)
    }

    fun endRide(c: Context, odo: Double?) {
        load(c)
        val r = ride.value ?: return
        addSnap(c, Snap(System.currentTimeMillis(), odo, null, null, "long ride ended: %.1f km".format(r.km)))
        ride.value = null
        RideHub.log("TRIP long ride ended: %.1f km".format(r.km))
        save(c)
    }

    fun resetFuel(c: Context, odo: Double?, why: String) {
        load(c)
        fuel.value?.let { if (it.km > 0.5) addSnap(c, Snap(System.currentTimeMillis(), odo, null, null, "since refuel: %.1f km ($why)".format(it.km))) }
        fuel.value = Meter(System.currentTimeMillis(), odo, 0.0, why)
        RideHub.log("TRIP since-refuel reset ($why)")
        save(c)
    }

    fun snapshot(c: Context, t: Telemetry, note: String) =
        addSnap(c, Snap(System.currentTimeMillis(), t.odometerKm, t.tripAKm, t.tripBKm, note.ifBlank { "saved" }))

    private fun addSnap(c: Context, s: Snap) {
        runCatching {
            val j = JSONObject().put("t", s.t).put("odo", s.odo ?: JSONObject.NULL).put("a", s.a ?: JSONObject.NULL)
                .put("b", s.b ?: JSONObject.NULL).put("note", s.note)
            val lines = (if (file(c).exists()) file(c).readLines().filter { it.isNotBlank() } else emptyList()) + j.toString()
            file(c).writeText(lines.takeLast(400).joinToString("\n", postfix = "\n"))
        }
        snapsVersion.value++
    }

    fun snaps(c: Context): List<Snap> = runCatching {
        file(c).readLines().filter { it.isNotBlank() }.map { l ->
            val j = JSONObject(l)
            fun d(k: String) = if (j.isNull(k)) null else j.optDouble(k)
            Snap(j.getLong("t"), d("odo"), d("a"), d("b"), j.optString("note"))
        }
    }.getOrDefault(emptyList())
}
