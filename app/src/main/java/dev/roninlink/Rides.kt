package dev.roninlink

import android.content.Context
import dev.roninlink.protocol.Breakdown
import dev.roninlink.protocol.RideSummary
import org.json.JSONObject
import java.io.File

/** Ride history for Smooth Rider, one JSON object per line in rides.jsonl. */
object Rides {
    private fun file(c: Context) = File(c.filesDir, "rides.jsonl")

    fun save(c: Context, r: RideSummary) {
        val j = JSONObject()
            .put("start", r.startMs).put("end", r.endMs).put("km", r.distanceKm)
            .put("top", r.topSpeedKmh).put("avg", r.avgMovingKmh).put("maxRpm", r.maxRpm)
            .put("brakes", r.harshBrakes).put("accels", r.harshAccels).put("jerks", r.throttleJerks)
            .put("overRev", r.overRevSec).put("lugging", r.luggingSec).put("score", r.score)
            .put("fuelMl", r.fuelMl).put("idleMl", r.idleMl)
            .put("dteA", r.dteStart ?: JSONObject.NULL).put("dteB", r.dteEnd ?: JSONObject.NULL)
            .put("tl", org.json.JSONArray(r.timeline.map { s ->
                org.json.JSONArray(listOf(s.speed, s.rpm, s.gear, Math.round(s.points * 10).toInt(), s.sweetPct))
            }))
            .apply {
                r.breakdown?.let { b ->
                    put("breakdown", JSONObject()
                        .put("gear", org.json.JSONArray(b.gearSec)).put("rpm", org.json.JSONArray(b.rpmBandSec))
                        .put("rainSec", b.rainSec).put("urbanSec", b.urbanSec).put("rainKm", b.rainKm)
                        .put("climb", b.climbM).put("minAlt", b.minAltM ?: JSONObject.NULL).put("maxAlt", b.maxAltM ?: JSONObject.NULL))
                }
            }
        runCatching { file(c).appendText(j.toString() + "\n") }
        Backup.afterRide(c)
    }

    fun load(c: Context): List<RideSummary> = runCatching {
        file(c).readLines().filter { it.isNotBlank() }.mapNotNull { line ->
            runCatching {
                val j = JSONObject(line)
                RideSummary(
                    j.getLong("start"), j.getLong("end"), j.getDouble("km"), j.getInt("top"), j.getInt("avg"),
                    j.getInt("maxRpm"), j.getInt("brakes"), j.getInt("accels"), j.getInt("jerks"),
                    j.getInt("overRev"), j.getInt("lugging"), j.getInt("score"),
                    j.optDouble("fuelMl", 0.0), j.optDouble("idleMl", 0.0),
                    j.optJSONObject("breakdown")?.let { b ->
                        fun ints(name: String) = b.optJSONArray(name)?.let { a -> List(a.length()) { a.optInt(it) } } ?: emptyList()
                        Breakdown(
                            ints("gear"), ints("rpm"), b.optInt("rainSec"), b.optInt("urbanSec"), b.optDouble("rainKm", 0.0),
                            b.optInt("climb"), if (b.isNull("minAlt")) null else b.optInt("minAlt"),
                            if (b.isNull("maxAlt")) null else b.optInt("maxAlt"),
                        )
                    },
                    j.optJSONArray("tl")?.let { a ->
                        List(a.length()) { i ->
                            val s = a.getJSONArray(i)
                            dev.roninlink.protocol.Slice(s.optInt(0), s.optInt(1), s.optInt(2), s.optInt(3) / 10.0, s.optInt(4))
                        }
                    } ?: emptyList(),
                    if (j.isNull("dteA") || !j.has("dteA")) null else j.optInt("dteA"),
                    if (j.isNull("dteB") || !j.has("dteB")) null else j.optInt("dteB"),
                )
            }.getOrNull()
        }
    }.getOrElse { emptyList() }
}
