package dev.roninlink.protocol

/**
 * Menu answers as cluster text pages (0.22.1, rider 5 Dec 2026: ENGINE / TRIP / STATUS only spoke; 0.23.2: TRIP and SMOOTH are in DASH, and with the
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
            c >= WarmUp.HOT_C -> "ENGINE HOT"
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

    fun status(clock: String, rangeKm: Double?, fuelBars: Int?, kmPerL: Double?, eta: String?): List<String> = fit(listOfNotNull(
        clock,
        rangeKm?.let { "RANGE %.0fKM".format(it) },
        fuelBars?.let { "FUEL $it BARS" },
        kmPerL?.let { "%.0fKM/L".format(it) },
        eta?.let { "ETA $it" },
    ))

    private fun fit(pages: List<String>) = pages.map { it.take(WIDTH) }
}
