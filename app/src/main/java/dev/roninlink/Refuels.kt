package dev.roninlink

import android.content.Context
import dev.roninlink.protocol.Fuel
import org.json.JSONObject
import java.io.File

/** Fill-ups, one JSON object per line in refuels.jsonl (rider 2 Dec 2026). */
object Refuels {
    private fun file(c: Context) = File(c.filesDir, "refuels.jsonl")

    fun add(c: Context, r: Fuel.Refuel) {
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
