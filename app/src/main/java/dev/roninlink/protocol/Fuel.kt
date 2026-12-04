package dev.roninlink.protocol

/**
 * Fuel tank tracking (rider 2 Dec 2026): km/l per ride (bike's fuel counter), since the last refuel, tank to tank,
 * and per fuel type. Km come from the odometer, so rides without the app count too; their fuel is estimated
 * from the measured km/l.
 */
object Fuel {
    const val TANK_L = 14.0

    /** A fill-up. [litres] may be unknown for "filled to full". [type] is what the rider typed (Petrol, Power, E20…). */
    data class Refuel(val timeMs: Long, val odoKm: Double, val full: Boolean, val litres: Double?, val type: String, val pricePerL: Double?)

    /** Fuel measured on one ride (or the ride in progress). */
    data class RideFuel(val startMs: Long, val km: Double, val fuelMl: Double)

    data class Since(
        val refuel: Refuel,
        val km: Double,                 // odometer km since the fill-up
        val measuredKm: Double,
        val measuredL: Double,
        val kmPerL: Double?,            // measured on rides since the fill-up
        val estimatedL: Double,         // for km ridden without the app
        val usedL: Double,
        val leftL: Double?,             // known only after a "full" fill-up
        val rangeKm: Double?,
    )

    /**
     * Litres left from the gauge bars (0–9), from the owner's manual: 9 bars above 10.3 L, 4 bars at 6.1 L, 1 bar at
     * 3.2 L, no bar (low fuel blinking) 2.6–2.0 L. Bars in between are interpolated. Coarse, but always available.
     */
    fun litresFromBars(bars: Int): Double {
        val pts = listOf(0 to 2.3, 1 to 3.2, 4 to 6.1, 9 to 11.5)
        val b = bars.coerceIn(0, 9)
        val (a, z) = pts.zipWithNext().first { b <= it.second.first }
        return a.second + (z.second - a.second) * (b - a.first).toDouble() / (z.first - a.first)
    }

    /**
     * What the app learns from fill-ups, no update needed (rider 2 Dec 2026): [counterScale] = litres actually put
     * in / litres the bike's fuel counter said were used, averaged over full-to-full fills.
     */
    data class Calibration(val counterScale: Double = 1.0, val fills: Int = 0) {
        /** Fold in one full-to-full fill: [filledL] put in, [measuredUsedL] counted since the last full fill. */
        fun learn(filledL: Double, measuredUsedL: Double): Calibration {
            if (measuredUsedL < 1.0 || filledL < 1.0) return this
            val r = (filledL / measuredUsedL).coerceIn(0.5, 2.0)
            val n = minOf(fills, 4)                       // recent fills count most
            return Calibration((counterScale * n + r) / (n + 1), fills + 1)
        }
    }

    /**
     * Refuel reminder (rider 4 Dec 2026: keep fuel for 3 more rides + 2 L, good for the fuel pump and injector).
     * Returns (litres wanted, true when [leftL] is below that). A ride's fuel = the average of the last 10 measured
     * rides (at least 0.1 L each, so very short rides do not shrink the margin).
     */
    fun refuelNeeded(leftL: Double?, rides: List<RideFuel>, ridesAhead: Int = 3, reserveL: Double = 2.0): Pair<Double, Boolean> {
        val recent = rides.filter { it.fuelMl > 0 }.sortedByDescending { it.startMs }.take(10)
        val perRide = if (recent.isEmpty()) 0.25 else maxOf(0.1, recent.sumOf { it.fuelMl } / recent.size / 1000.0)
        val need = perRide * ridesAhead + reserveL
        return need to (leftL != null && leftL < need)
    }

    /** km/l of the most recent riding (up to [km] of measured rides), so range follows how you ride now. */
    fun recentKmPerL(rides: List<RideFuel>, km: Double = 300.0): Double? {
        var k = 0.0; var ml = 0.0
        for (r in rides.sortedByDescending { it.startMs }) {
            if (r.fuelMl <= 0) continue
            k += r.km; ml += r.fuelMl
            if (k >= km) break
        }
        return kmpl(k, ml / 1000)
    }

    data class Range(val km: Double, val leftL: Double, val kmPerL: Double, val fromTracking: Boolean)

    /**
     * The app's range: litres left (from fill-up tracking after a full fill, kept within 1.5 L of what the gauge
     * bars say; else from the bars) × recent km/l, both corrected by [cal]. Null without km/l or fuel level.
     */
    fun range(since: Since?, bars: Int?, rides: List<RideFuel>, cal: Calibration = Calibration()): Range? {
        val kmpl = recentKmPerL(rides)?.let { it / cal.counterScale } ?: return null
        val byBars = bars?.let { litresFromBars(it) }
        val tracked = since?.leftL?.let { 14.0 - (14.0 - it) * cal.counterScale }
        val left = when {
            tracked != null && byBars != null -> tracked.coerceIn(byBars - 1.5, byBars + 1.5)
            tracked != null -> tracked
            byBars != null -> byBars
            else -> return null
        }.coerceAtLeast(0.0)
        return Range(left * kmpl, left, kmpl, tracked != null)
    }

    /**
     * How honest the bike's DTE is: km it dropped per km actually ridden, over rides with both readings
     * (1.00 = exact, 1.20 = drops 20 % too fast / pessimistic, 0.80 = optimistic). Null with under 10 km.
     */
    fun dteRatio(rides: List<Triple<Double, Int, Int>>): Double? {   // (km, DTE at start, DTE at end)
        val use = rides.filter { (km, a, b) -> km > 0.5 && a > 0 && b > 0 && a >= b }
        val km = use.sumOf { it.first }
        if (km < 10) return null
        return use.sumOf { (it.second - it.third).toDouble() } / km
    }

    /** Tank-to-tank mileage: km between two fill-ups / litres put in at the second (needs litres). */
    data class Period(val from: Refuel, val to: Refuel, val km: Double, val kmPerL: Double)

    private fun kmpl(km: Double, l: Double) = if (l >= 0.02 && km > 0.5) km / l else null

    fun since(refuels: List<Refuel>, rides: List<RideFuel>, odoKm: Double?, fallbackKmPerL: Double? = null, tankL: Double = TANK_L): Since? {
        val last = refuels.maxByOrNull { it.timeMs } ?: return null
        val after = rides.filter { it.startMs >= last.timeMs }
        val mKm = after.sumOf { it.km }
        val mL = after.sumOf { it.fuelMl } / 1000.0
        val km = maxOf(mKm, (odoKm ?: last.odoKm) - last.odoKm)
        val rate = kmpl(mKm, mL) ?: fallbackKmPerL
        val estL = if (rate != null && km > mKm) (km - mKm) / rate else 0.0
        val used = mL + estL
        // after a "full" fill the tank is full; otherwise only if the last full fill and the litres since are known
        val leftL = if (last.full) (tankL - used).coerceAtLeast(0.0) else null
        return Since(last, km, mKm, mL, kmpl(mKm, mL), estL, used, leftL, if (leftL != null && rate != null) leftL * rate else null)
    }

    /** Periods between consecutive fill-ups where the second was "full" with litres (and the first full too). */
    fun periods(refuels: List<Refuel>): List<Period> = refuels.sortedBy { it.timeMs }.zipWithNext().mapNotNull { (a, b) ->
        val l = b.litres ?: return@mapNotNull null
        if (!a.full || !b.full) return@mapNotNull null
        val km = b.odoKm - a.odoKm
        kmpl(km, l)?.let { Period(a, b, km, it) }
    }

    /**
     * km/l per fuel type: tank-to-tank periods where available (the fuel burnt is the earlier fill's type),
     * else the bike's measured fuel on rides between the fill-ups. Type names compare case-insensitively.
     */
    fun byType(refuels: List<Refuel>, rides: List<RideFuel>): Map<String, Double> {
        val sorted = refuels.sortedBy { it.timeMs }
        val km = mutableMapOf<String, Double>(); val l = mutableMapOf<String, Double>()
        val tankDone = mutableSetOf<Long>()
        for (p in periods(sorted)) {
            val t = p.from.type.trim().uppercase()
            km[t] = (km[t] ?: 0.0) + p.km; l[t] = (l[t] ?: 0.0) + p.to.litres!!
            tankDone += p.from.timeMs
        }
        for ((i, r) in sorted.withIndex()) {
            if (r.timeMs in tankDone) continue
            val end = sorted.getOrNull(i + 1)?.timeMs ?: Long.MAX_VALUE
            val rs = rides.filter { it.startMs >= r.timeMs && it.startMs < end }
            val t = r.type.trim().uppercase()
            km[t] = (km[t] ?: 0.0) + rs.sumOf { it.km }; l[t] = (l[t] ?: 0.0) + rs.sumOf { it.fuelMl } / 1000.0
        }
        return km.keys.mapNotNull { t -> kmpl(km[t]!!, l[t] ?: 0.0)?.let { t to it } }.toMap()
    }
}
