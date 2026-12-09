package dev.roninlink

import android.content.Context
import dev.roninlink.protocol.Fuel
import org.json.JSONObject
import java.io.File

/** Fill-ups, one JSON object per line in refuels.jsonl (rider 2 Dec 2026). */
object Refuels {
    private fun file(c: Context) = File(c.filesDir, "refuels.jsonl")

    private fun json(r: Fuel.Refuel) = JSONObject().put("t", r.timeMs).put("odo", r.odoKm).put("full", r.full).put("type", r.type)
        .put("l", r.litres ?: JSONObject.NULL).put("price", r.pricePerL ?: JSONObject.NULL)

    private fun write(c: Context, list: List<Fuel.Refuel>) {
        runCatching { file(c).writeText(list.sortedBy { it.timeMs }.joinToString("") { json(it).toString() + "\n" }) }
    }

    /** Save a fill-up. Use [FuelModel.logRefuel] (it also updates the tank and the learned counter correction). */
    fun add(c: Context, r: Fuel.Refuel) {
        runCatching { file(c).appendText(json(r).toString() + "\n") }
        RideHub.log("REFUEL %s %s %s at %.1f km".format(if (r.full) "full" else "partial", r.litres?.let { "%.2f L".format(it) } ?: "", r.type, r.odoKm))
    }

    /** 0.25.2: correct a fill-up in place (same time stamp = same entry). */
    fun replace(c: Context, timeMs: Long, r: Fuel.Refuel) = write(c, load(c).map { if (it.timeMs == timeMs) r else it })

    fun remove(c: Context, timeMs: Long) = write(c, load(c).filter { it.timeMs != timeMs })

    fun toJson(r: Fuel.Refuel): String = json(r).toString()
    fun fromJson(s: String?): Fuel.Refuel? = runCatching {
        val j = JSONObject(s ?: return null)
        Fuel.Refuel(j.getLong("t"), j.getDouble("odo"), j.optBoolean("full", true), if (j.isNull("l")) null else j.optDouble("l"),
            j.optString("type", "Petrol"), if (j.isNull("price")) null else j.optDouble("price"))
    }.getOrNull()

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

    // ---------- fill-up history you can correct (0.25.2, rider 9 Dec: "11 L, not a full tank"; edit, undo, redo) ----------

    private fun prefs(c: Context) = c.getSharedPreferences("ronin", Context.MODE_PRIVATE)

    /**
     * Log a fill-up: tank update, saved entry, counter correction learned again from the whole history. The tank level
     * just before and just after it is kept, so the last fill-up can be corrected later without losing what was used since.
     */
    fun logRefuel(c: Context, r: Fuel.Refuel) {
        val before = tank(c).encode()
        onRefuel(c, r.litres, r.full)
        prefs(c).edit().putString("refuelSnap", org.json.JSONObject().put("t", r.timeMs).put("before", before).put("after", tank(c).encode()).toString()).apply()
        Refuels.add(c, r)
        recalibrate(c)
    }

    /** Correct any fill-up; the last one also corrects the tank level (and its range check). */
    fun editRefuel(c: Context, old: Fuel.Refuel, new: Fuel.Refuel) {
        val last = Refuels.load(c).maxByOrNull { it.timeMs }?.timeMs == old.timeMs
        Refuels.replace(c, old.timeMs, new)
        val oldCheck = takeCheckNear(c, old.timeMs)
        if (new.full && new.litres != null && oldCheck != null)
            addCheck(c, oldCheck.copy(trueLeftL = (tank(c).tankL - new.litres).coerceAtLeast(0.0)), old.timeMs)
        if (last) reapplyLast(c, old, new)
        recalibrate(c)
        RideHub.log("REFUEL edited %s: %s %s L -> %s %s L at %.1f km".format(
            java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.US).format(java.util.Date(old.timeMs)),
            if (old.full) "full" else "partial", old.litres?.let { "%.2f".format(it) } ?: "?",
            if (new.full) "full" else "partial", new.litres?.let { "%.2f".format(it) } ?: "?", new.odoKm))
    }

    /** Delete a fill-up (Undo for the last one); Redo brings it back. */
    fun deleteRefuel(c: Context, r: Fuel.Refuel) {
        val last = Refuels.load(c).maxByOrNull { it.timeMs }?.timeMs == r.timeMs
        Refuels.remove(c, r.timeMs)
        takeCheckNear(c, r.timeMs)
        if (last) reapplyLast(c, r, null)
        prefs(c).edit().putString("refuelRedo", Refuels.toJson(r)).apply()
        recalibrate(c)
        RideHub.log("REFUEL deleted %s %s L at %.1f km (Redo can bring it back)".format(if (r.full) "full" else "partial", r.litres?.let { "%.2f".format(it) } ?: "?", r.odoKm))
    }

    fun redoAvailable(c: Context): Fuel.Refuel? = Refuels.fromJson(prefs(c).getString("refuelRedo", null))

    fun redoRefuel(c: Context) {
        val r = redoAvailable(c) ?: return
        prefs(c).edit().remove("refuelRedo").apply()
        logRefuel(c, r)
        RideHub.log("REFUEL redo")
    }

    /**
     * The tank level after correcting or deleting the last fill-up ([new] = null). With the saved before/after levels:
     * level before it, the corrected fill-up, then what was used since. Without them (logged before 0.25.2): a wrong
     * "full" makes the level unknown (gauge bars until the next full fill or low-fuel blink).
     */
    private fun reapplyLast(c: Context, old: Fuel.Refuel, new: Fuel.Refuel?) {
        val cur = tank(c)
        val snap = runCatching { org.json.JSONObject(prefs(c).getString("refuelSnap", null) ?: "") }.getOrNull()
        if (snap != null && snap.optLong("t") == old.timeMs) {
            val after = dev.roninlink.protocol.FuelTank.decode(snap.optString("after"))
            if (cur.fix != after.fix || cur.countedL + 0.01 < after.countedL) { RideHub.log("REFUEL tank fixed again since that fill-up: level kept"); return }
            val used = cur.countedL - after.countedL
            val t = dev.roninlink.protocol.FuelTank.decode(snap.optString("before"))
            if (new != null) t.refuel(new.litres, new.full, null, null, null)
            val afterNew = t.encode()
            t.consume(used)
            cur.copyLevelFrom(t)
            prefs(c).edit().putString("refuelSnap", if (new == null) "" else snap.put("after", afterNew).put("t", new.timeMs).toString()).apply()
        } else when {
            old.full && new?.full != true -> cur.forgetLevel()
            !old.full && new?.full == true -> cur.refuel(new.litres, true, null, null, null)
            !old.full && new != null -> cur.addL((new.litres ?: 0.0) - (old.litres ?: 0.0))
            !old.full -> cur.addL(-(old.litres ?: 0.0))
        }
        saveTank(c)
        RideHub.log("REFUEL tank now %s".format(cur.levelL?.let { "%.1f L".format(it) } ?: "from the gauge bars"))
    }

    /** The counter correction learned again from every full-to-full pair (only rides between the two count). */
    fun recalibrate(c: Context) {
        val rs = Refuels.load(c).sortedBy { it.timeMs }
        val rides = rides()
        var cal = Fuel.Calibration()
        for (i in 1 until rs.size) {
            val a = rs[i - 1]; val b = rs[i]
            if (!a.full || !b.full || b.litres == null) continue
            Fuel.since(rs.subList(0, i), rides.filter { it.startMs < b.timeMs }, b.odoKm)?.let { s -> cal = cal.learn(b.litres, s.usedL) }
        }
        val old = calibration(c)
        setCalibration(c, cal)
        if (kotlin.math.abs(old.counterScale - cal.counterScale) > 0.0005 || old.fills != cal.fills)
            RideHub.log("FUEL calibration %.3f (%d fills) from the fill-up history".format(cal.counterScale, cal.fills))
    }

    /** Removes and returns the range check saved at a fill-up (within 10 min of it). */
    private fun takeCheckNear(c: Context, timeMs: Long): dev.roninlink.protocol.FuelTank.Check? {
        val arr = runCatching { org.json.JSONArray(prefs(c).getString("rangeChecks", "[]")) }.getOrDefault(org.json.JSONArray())
        val keep = org.json.JSONArray(); var found: dev.roninlink.protocol.FuelTank.Check? = null
        for (i in 0 until arr.length()) {
            val j = arr.getJSONObject(i)
            val near = kotlin.math.abs(j.getLong("t") - timeMs) < 10 * 60_000 && j.optString("kind") == "full fill-up"
            if (near && found == null) {
                fun d(k: String) = if (j.isNull(k)) null else j.optDouble(k)
                found = dev.roninlink.protocol.FuelTank.Check(j.getString("kind"), j.getDouble("left"), d("dte")?.toInt(), d("app"), d("kmpl"))
            } else keep.put(j)
        }
        prefs(c).edit().putString("rangeChecks", keep.toString()).apply()
        return found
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

    private fun addCheck(c: Context, k: dev.roninlink.protocol.FuelTank.Check, atMs: Long = System.currentTimeMillis()) {
        val p = c.getSharedPreferences("ronin", Context.MODE_PRIVATE)
        val arr = runCatching { org.json.JSONArray(p.getString("rangeChecks", "[]")) }.getOrDefault(org.json.JSONArray())
        arr.put(org.json.JSONObject().put("t", atMs).put("kind", k.kind).put("left", k.trueLeftL)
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
