package dev.roninlink

import android.content.Context
import dev.roninlink.protocol.Fuel
import org.json.JSONObject
import java.io.File

/** Fill-ups, one JSON object per line in refuels.jsonl (rider 2 Dec 2026). */
object Refuels {
    private fun file(c: Context) = File(c.filesDir, "refuels.jsonl")

    fun add(c: Context, r: Fuel.Refuel) {
        // learn the fuel counter's error from a full-to-full fill with litres (no update needed)
        if (r.full && r.litres != null) {
            val before = load(c)
            val last = before.maxByOrNull { it.timeMs }
            if (last != null && last.full) {
                Fuel.since(before, FuelModel.rides(), r.odoKm)?.let { s ->
                    val cal = FuelModel.calibration(c).learn(r.litres, s.usedL)
                    FuelModel.setCalibration(c, cal)
                    RideHub.log("FUEL calibration: filled %.2f L, counted %.2f L -> scale %.3f (%d fills)".format(r.litres, s.usedL, cal.counterScale, cal.fills))
                }
            }
        }
        val j = JSONObject().put("t", r.timeMs).put("odo", r.odoKm).put("full", r.full).put("type", r.type)
            .put("l", r.litres ?: JSONObject.NULL).put("price", r.pricePerL ?: JSONObject.NULL)
        runCatching { file(c).appendText(j.toString() + "\n") }
        RideHub.log("REFUEL %s %s %s at %.1f km".format(if (r.full) "full" else "partial", r.litres?.let { "%.2f L".format(it) } ?: "", r.type, r.odoKm))
    }

    /** Remove the last fill-up (typo undo). */
    fun undoLast(c: Context) = runCatching {
        val lines = file(c).readLines().filter { it.isNotBlank() }
        file(c).writeText(lines.dropLast(1).joinToString("") { it + "\n" })
    }

    fun load(c: Context): List<Fuel.Refuel> = runCatching {
        file(c).readLines().filter { it.isNotBlank() }.mapNotNull { line ->
            runCatching {
                val j = JSONObject(line)
                Fuel.Refuel(
                    j.getLong("t"), j.getDouble("odo"), j.optBoolean("full", true),
                    if (j.isNull("l")) null else j.optDouble("l"), j.optString("type", "Petrol"),
                    if (j.isNull("price")) null else j.optDouble("price"),
                )
            }.getOrNull()
        }
    }.getOrElse { emptyList() }
}

/** Everything the fuel card and the cluster need, from saved data + the live ride. */
object FuelModel {
    fun rides(): List<Fuel.RideFuel> {
        val live = RideHub.fuelLive.value
        return RideHub.rides.value.map { Fuel.RideFuel(it.startMs, it.distanceKm, it.fuelMl) } +
            listOfNotNull(live?.takeIf { it.km > 0 }?.let { Fuel.RideFuel(System.currentTimeMillis(), it.km, it.usedMl) })
    }

    fun calibration(c: Context): Fuel.Calibration {
        val p = c.getSharedPreferences("ronin", Context.MODE_PRIVATE)
        return Fuel.Calibration(p.getFloat("fuelScale", 1f).toDouble(), p.getInt("fuelFills", 0))
    }

    fun setCalibration(c: Context, cal: Fuel.Calibration) {
        c.getSharedPreferences("ronin", Context.MODE_PRIVATE).edit()
            .putFloat("fuelScale", cal.counterScale.toFloat()).putInt("fuelFills", cal.fills).apply()
    }

    fun range(c: Context): Fuel.Range? {
        val t = RideHub.telemetry.value
        val rides = rides()
        val cal = calibration(c)
        val bars = t.fuelRaw?.takeIf { RideHub.link.value == Link.READY && it in 0..9 }
        // tank tracking (fuel counter + logged litres + fixed points) works with part fills too
        val kmpl = Fuel.recentKmPerL(rides)?.let { it / cal.counterScale }
        val left = tank(c).leftL(bars)
        if (kmpl != null && left != null) return Fuel.Range(left * kmpl, left, kmpl, tank(c).exact)
        val odo = t.odometerKm ?: Prefs.lastOdo(c)
        val since = Fuel.since(Refuels.load(c), rides, odo, Fuel.recentKmPerL(rides))
        return Fuel.range(since, bars, rides, cal)
    }

    // ---------- tank tracking and range checks (rider 3 Dec 2026: "is the bike's DTE right?") ----------

    private var tankCache: dev.roninlink.protocol.FuelTank? = null
    private var tankSavedAt = 0L

    fun tank(c: Context): dev.roninlink.protocol.FuelTank =
        tankCache ?: dev.roninlink.protocol.FuelTank.decode(c.getSharedPreferences("ronin", Context.MODE_PRIVATE).getString("fuelTank", null)).also { tankCache = it }

    private fun saveTank(c: Context) {
        c.getSharedPreferences("ronin", Context.MODE_PRIVATE).edit().putString("fuelTank", tank(c).encode()).apply()
        tankSavedAt = System.currentTimeMillis()
    }

    /** Every bike reading (RideService). */
    fun feedTank(c: Context, t: dev.roninlink.protocol.Telemetry) {
        val bars = t.fuelRaw?.takeIf { it in 0..9 }
        val r = if (bars == 0) range(c) else null
        tank(c).feed(t.fuelCounter, bars, calibration(c).counterScale, t.dteKm, r?.km, r?.kmPerL)?.let { addCheck(c, it) }
        if (System.currentTimeMillis() - tankSavedAt > 30_000) saveTank(c)
    }

    /** Before a fill-up is saved: the numbers just before it, then the tank update. */
    fun onRefuel(c: Context, litres: Double?, full: Boolean) {
        val r = range(c)
        tank(c).refuel(litres, full, RideHub.telemetry.value.dteKm, r?.km, r?.kmPerL)?.let { addCheck(c, it) }
        saveTank(c)
    }

    data class SavedCheck(val timeMs: Long, val check: dev.roninlink.protocol.FuelTank.Check)

    private fun addCheck(c: Context, k: dev.roninlink.protocol.FuelTank.Check) {
        val p = c.getSharedPreferences("ronin", Context.MODE_PRIVATE)
        val arr = runCatching { org.json.JSONArray(p.getString("rangeChecks", "[]")) }.getOrDefault(org.json.JSONArray())
        arr.put(org.json.JSONObject().put("t", System.currentTimeMillis()).put("kind", k.kind).put("left", k.trueLeftL)
            .put("dte", k.bikeDteKm ?: org.json.JSONObject.NULL).put("app", k.appRangeKm ?: org.json.JSONObject.NULL)
            .put("kmpl", k.kmPerL ?: org.json.JSONObject.NULL))
        val keep = org.json.JSONArray(); for (i in maxOf(0, arr.length() - 30) until arr.length()) keep.put(arr.get(i))
        p.edit().putString("rangeChecks", keep.toString()).apply()
        RideHub.log("RANGE CHECK ${k.kind}: true %.0f km, bike %s (%s), app %s (%s)".format(
            k.trueRangeKm ?: 0.0, k.bikeDteKm ?: "-", k.bikeErrorPct?.let { "%+.0f%%".format(it) } ?: "-",
            k.appRangeKm?.let { "%.0f".format(it) } ?: "-", k.appErrorPct?.let { "%+.0f%%".format(it) } ?: "-"))
    }

    fun checks(c: Context): List<SavedCheck> = runCatching {
        val arr = org.json.JSONArray(c.getSharedPreferences("ronin", Context.MODE_PRIVATE).getString("rangeChecks", "[]"))
        (0 until arr.length()).map { i ->
            val j = arr.getJSONObject(i)
            fun d(k: String) = if (j.isNull(k)) null else j.optDouble(k)
            SavedCheck(j.getLong("t"), dev.roninlink.protocol.FuelTank.Check(j.getString("kind"), j.getDouble("left"), d("dte")?.toInt(), d("app"), d("kmpl")))
        }
    }.getOrDefault(emptyList())

    /** km the bike's DTE drops per km ridden, over the last 20 rides that recorded it. */
    fun dteRatio(): Double? = Fuel.dteRatio(
        RideHub.rides.value.takeLast(20).mapNotNull { r -> if (r.dteStart != null && r.dteEnd != null) Triple(r.distanceKm, r.dteStart, r.dteEnd) else null },
    )
}
