package dev.roninlink.protocol

/**
 * App-side trip meters (rider 3 Dec 2026): the bike's Trip A/B cannot be written from the phone (no known command),
 * so the app keeps its own "long ride" and "since refuel" distances from the bike's trip counters.
 *
 * The bike sends Trip A/B in 5A19 as 0.1 km, 0..999.9 (the value wraps at 1000.0 km in the frame). Distance between
 * two readings is the increase of Trip B (or A), with the wrap handled; a drop that is not a wrap means the trip was
 * reset (by the rider or another app) and is reported. The odometer (1 km steps) is the fallback.
 */
class TripMeter {
    data class Step(
        /** km to add to the app's trips. */
        val km: Double,
        /** Trip A or B went down without wrapping: name ("A"/"B"), value before, value after. */
        val reset: Triple<String, Double, Double>? = null,
    )

    private var a: Double? = null
    private var b: Double? = null
    private var odo: Double? = null

    /** Feed the latest bike values (null = unknown). */
    fun feed(tripA: Double?, tripB: Double?, odoKm: Double?): Step {
        var reset: Triple<String, Double, Double>? = null
        fun d(prev: Double?, now: Double?, name: String): Double? {
            if (prev == null || now == null) return null
            var x = now - prev
            if (x < -0.05) {
                if (prev >= 990.0 && now < 10.0) x += 1000.0          // the frame's 999.9 -> 0.0 wrap
                else { if (reset == null) reset = Triple(name, prev, now); return null }
            }
            return if (x in 0.0..5.0) x else null
        }
        val db = d(b, tripB, "B")
        val da = d(a, tripA, "A")
        val dOdo = if (odo != null && odoKm != null && odoKm >= odo!!) odoKm - odo!! else null
        val km = when {
            db != null -> db
            da != null -> da
            dOdo != null && dOdo <= 5.0 -> dOdo
            else -> 0.0
        }
        if (tripA != null) a = tripA
        if (tripB != null) b = tripB
        if (odoKm != null) odo = odoKm
        return Step(Math.round(km * 10) / 10.0, reset)
    }

    companion object {
        /**
         * Distance ridden while the phone was not connected: Trip B's increase (999.9 wrap handled) when it agrees with
         * the odometer within 1.5 km, else the odometer's (1 km steps). 0 when the numbers make no sense.
         */
        fun catchUp(savedB: Double?, savedOdo: Double?, tripB: Double?, odoKm: Double?): Double {
            if (savedOdo == null || odoKm == null) return 0.0
            val dOdo = odoKm - savedOdo
            if (dOdo < 0 || dOdo > 3000) return 0.0
            if (savedB != null && tripB != null) {
                val dB = ((tripB - savedB) % 1000.0 + 1000.0) % 1000.0
                if (kotlin.math.abs(dB - dOdo) <= 1.5) return Math.round(dB * 10) / 10.0
            }
            return dOdo
        }
    }
}

/**
 * Refuel seen on the fuel gauge: bars (5A10[6]) up by [minJump] or more compared with the lowest level since the
 * last refuel, while stopped, and holding for [holdMs] (one odd reading is not enough).
 */
class RefuelDetect(private val minJump: Int = 2, private val holdMs: Long = 20_000) {
    private var low: Int? = null
    private var since = 0L

    fun feed(now: Long, bars: Int?, speedKmh: Int): Boolean {
        if (bars == null) return false
        val l = low
        if (l == null || bars < l) { low = bars; since = 0; return false }
        if (speedKmh == 0 && bars >= l + minJump) {
            if (since == 0L) since = now
            if (now - since >= holdMs) { low = bars; since = 0; return true }
        } else since = 0
        return false
    }
}
