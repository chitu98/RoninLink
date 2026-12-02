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
