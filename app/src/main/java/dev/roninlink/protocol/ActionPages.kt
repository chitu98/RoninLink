package dev.roninlink.protocol

/**
 * Menu answers as cluster text pages (0.22.1, rider 5 Dec 2026: ENGINE / TRIP / STATUS only spoke, and with the
 * helmet not connected nothing was heard). Each page fits the 11-character text line and shows for a few seconds.
 */
object ActionPages {
    const val WIDTH = 11

    /** 417 s -> "6M57S". */
    fun mmss(seconds: Long): String = "${seconds / 60}M%02dS".format(seconds % 60)

    /**
     * ENGINE: temperature, advice, then the warm-up time: [warmAfterS] once 80 °C was reached this start,
     * otherwise time since the start ([sinceStartS]) while still warming. Both null on a hot start.
     */
    fun engine(engineC: Int?, rpm: Int, sinceStartS: Long?, warmAfterS: Long?): List<String> {
        val c = engineC ?: return listOf("ENGINE ?")
        val advice = when {
            rpm <= 0 -> "ENGINE OFF"
            c >= 105 -> "ENGINE HOT"
            c < WarmUp.READY_C -> "WARMING UP"
            c < WarmUp.EASY_END_C -> "EASY <4000"
            c < WarmUp.WARM_C -> "NO REDLINE"
            else -> "FULLY WARM"
        }
        return fit(listOfNotNull(
            "ENGINE ${c}C", advice,
            warmAfterS?.let { "WARM ${mmss(it)}" } ?: sinceStartS?.takeIf { rpm > 0 }?.let { "UP ${mmss(it)}" },
        ))
    }

    fun trip(km: Double?, kmPerL: Double?, usedMl: Double?, smooth: Int?, longKm: Double?, fillKm: Double?): List<String> {
        val p = listOfNotNull(
            km?.takeIf { it > 0.05 }?.let { "RIDE %.1fKM".format(it) },
            kmPerL?.let { "%.0fKM/L".format(it) },
            usedMl?.takeIf { it > 0 }?.let { "USED %.0fML".format(it) },
            smooth?.let { "SMOOTH $it" },
            longKm?.let { "LONG %.0fKM".format(it) },
            fillKm?.let { "FILL %.0fKM".format(it) },
        )
        return fit(p.ifEmpty { listOf("NO RIDE YET") })
    }

    fun status(clock: String, rangeKm: Double?, fuelBars: Int?, kmPerL: Double?, eta: String?): List<String> = fit(listOfNotNull(
        clock,
        rangeKm?.let { "RANGE %.0fKM".format(it) },
        fuelBars?.let { "FUEL $it BARS" },
        kmPerL?.let { "%.0fKM/L".format(it) },
        eta?.let { "ETA $it" },
    ))

    fun smooth(score: Int?, brakes: Int, accels: Int, jerks: Int): List<String> {
        if (score == null) return listOf("NO RIDE YET")
        return fit(listOfNotNull(
            "SMOOTH $score",
            brakes.takeIf { it > 0 }?.let { "BRAKES $it" },
            accels.takeIf { it > 0 }?.let { "ACCEL $it" },
            jerks.takeIf { it > 0 }?.let { "JERKS $it" },
        ).let { if (it.size == 1) it + "ALL SMOOTH" else it })
    }

    private fun fit(pages: List<String>) = pages.map { it.take(WIDTH) }
}
