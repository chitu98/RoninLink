package dev.roninlink

import android.content.Context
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
        runCatching { file(c).appendText(j.toString() + "\n") }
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
                )
            }.getOrNull()
        }
    }.getOrElse { emptyList() }
}
