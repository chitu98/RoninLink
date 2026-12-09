package dev.roninlink.protocol

/**
 * Litres in the tank without full fill-ups (rider 3 Dec 2026: "I don't fill to full usually").
 *
 *  * Fuel used = the bike's own fuel counter (5A18[16..17], microlitres, 16-bit wrap), times [scale] learned from
 *    fill-ups ([Fuel.Calibration]).
 *  * Fuel added = litres logged at each fill-up.
 *  * Fixed points: a full fill-up = [tankL]; the low-fuel blink (gauge 0 bars) ≈ [RESERVE_L] (owner's manual).
 *  * Until a fixed point is known (or after [DRIFT_L] used since one) the level comes from the gauge bars, whose
 *    litres per bar are learned while the level is exact.
 *
 * The same moments are the truth checks for the bike's range: before a full fill the tank held tankL - litres put in;
 * at the blink it holds about RESERVE_L. Range then = litres × the rider's real km/l, compared with what the bike
 * said ([Check]).
 */
class FuelTank(val tankL: Double = Fuel.TANK_L) {
    companion object {
        const val RESERVE_L = 2.3
        /** Counted litres after which a fixed point no longer counts as exact (counter and logging errors add up). */
        const val DRIFT_L = 20.0

        fun decode(s: String?): FuelTank = FuelTank().also { t ->
            s?.split(';')?.forEach { kv ->
                val k = kv.substringBefore('='); val v = kv.substringAfter('=', "")
                when (k) {
                    "left" -> t.trackedL = v.toDoubleOrNull()
                    "since" -> t.sinceFixL = v.toDoubleOrNull() ?: 0.0
                    "fix" -> t.fixKind = v.ifBlank { null }
                    "bars" -> v.split(',').forEach { e ->
                        val p = e.split(':'); if (p.size == 3) t.barSum[p[0].toInt()] = p[1].toDouble() to p[2].toInt()
                    }
                }
            }
        }
    }

    /** A truth check of the range numbers at a fixed point. */
    data class Check(val kind: String, val trueLeftL: Double, val bikeDteKm: Int?, val appRangeKm: Double?, val kmPerL: Double?) {
        val trueRangeKm: Double? get() = kmPerL?.let { trueLeftL * it }
        /** % the bike's range was off (negative = too low / pessimistic). */
        val bikeErrorPct: Double? get() = trueRangeKm?.takeIf { it > 1 }?.let { t -> bikeDteKm?.let { (it - t) / t * 100 } }
        val appErrorPct: Double? get() = trueRangeKm?.takeIf { it > 1 }?.let { t -> appRangeKm?.let { (it - t) / t * 100 } }
    }

    private var trackedL: Double? = null          // litres since the last fixed point (null = none yet)
    private var sinceFixL = 0.0                   // litres counted since that fixed point
    private var fixKind: String? = null           // "full" / "reserve"
    private var lastCounter: Int? = null
    private var lastBars: Int? = null
    private val barSum = mutableMapOf<Int, Pair<Double, Int>>()   // bars -> (average exact litres, readings)

    val exact: Boolean get() = trackedL != null && sinceFixL < DRIFT_L
    val fixedBy: String? get() = fixKind

    /** Litres per gauge bars: learned (3+ readings while exact) else the owner's manual table. */
    fun litresForBars(bars: Int): Double = barSum[bars]?.takeIf { it.second >= 3 }?.first ?: Fuel.litresFromBars(bars)

    /** Best level now: tracked when exact (kept within 2 L of the gauge), else from the gauge bars. */
    fun leftL(bars: Int?): Double? {
        val byBars = bars?.let { litresForBars(it) }
        val t = trackedL?.takeIf { exact }
        return when {
            // a full gauge (9 bars) only says "above 10.3 L": no upper limit there
            t != null && byBars != null -> if ((bars ?: 0) >= 9) t.coerceAtLeast(byBars - 2.0) else t.coerceIn(byBars - 2.0, byBars + 2.0)
            t != null -> t
            else -> byBars
        }?.coerceIn(0.0, tankL)
    }

    /** Each bike reading: fuel counter and gauge bars. Returns a [Check] when the low-fuel blink starts. */
    fun feed(counter: Int?, bars: Int?, scale: Double, bikeDte: Int?, appRange: Double?, kmPerL: Double?): Check? {
        counter?.let { c ->
            lastCounter?.let { p ->
                val d = (c - p) and 0xFFFF
                if (d in 1 until 5_000) {
                    val l = d / 1e6 * scale
                    trackedL = trackedL?.let { (it - l).coerceAtLeast(0.0) }
                    sinceFixL += l
                }
            }
            lastCounter = c
        }
        var check: Check? = null
        if (bars != null) {
            // running average of the exact level per bar count (recent readings weigh most)
            if (exact) trackedL?.let { l -> val (a, k) = barSum[bars] ?: (l to 0); barSum[bars] = (a + (l - a) / minOf(k + 1, 200)) to (k + 1) }
            if (bars == 0 && (lastBars ?: 1) > 0) {
                check = Check("low-fuel blink", RESERVE_L, bikeDte, appRange, kmPerL)
                trackedL = RESERVE_L; sinceFixL = 0.0; fixKind = "reserve"
            }
            lastBars = bars
        }
        return check
    }

    /**
     * A fill-up. [bikeDte] / [appRange] / [kmPerL] are the numbers just before it. A full fill gives a [Check]:
     * the tank held tankL - litres.
     */
    fun refuel(litres: Double?, full: Boolean, bikeDte: Int?, appRange: Double?, kmPerL: Double?): Check? {
        if (full) {
            val check = litres?.let { Check("full fill-up", (tankL - it).coerceAtLeast(0.0), bikeDte, appRange, kmPerL) }
            trackedL = tankL; sinceFixL = 0.0; fixKind = "full"
            return check
        }
        if (litres != null) trackedL = trackedL?.let { (it + litres).coerceAtMost(tankL) }
        return null
    }

    // 0.25.2: editing / deleting the last fill-up re-applies it on the level from before it
    val levelL: Double? get() = trackedL
    val countedL: Double get() = sinceFixL
    val fix: String? get() = fixKind
    /** Litres used since (counted by the bike), applied after re-doing a fill-up. */
    fun consume(l: Double) { if (l <= 0) return; trackedL = trackedL?.let { (it - l).coerceAtLeast(0.0) }; sinceFixL += l }
    /** Litres added or taken back (a partial fill-up corrected by [delta] litres). */
    fun addL(delta: Double) { trackedL = trackedL?.let { (it + delta).coerceIn(0.0, tankL) } }
    fun copyLevelFrom(o: FuelTank) { trackedL = o.trackedL; sinceFixL = o.sinceFixL; fixKind = o.fixKind }
    /** The level is not known any more (gauge bars only) until the next full fill-up or low-fuel blink. */
    fun forgetLevel() { trackedL = null; sinceFixL = 0.0; fixKind = null }

    fun encode(): String = "left=${trackedL ?: ""};since=$sinceFixL;fix=${fixKind ?: ""};bars=" +
        barSum.entries.joinToString(",") { (b, v) -> "$b:${"%.3f".format(java.util.Locale.US, v.first)}:${v.second}" }
}
