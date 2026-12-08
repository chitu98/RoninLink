package dev.roninlink.protocol

/**
 * Dash: ride numbers on the text line whenever nothing else uses it (0.22.6, rider 7 Dec 2026: "I like the dash, show
 * it if nothing is shown"). AVG dropped (the cluster shows its own average). While the engine warms up every round
 * starts with the engine temperature. 0.23.2: TRIP and SMOOTH merged in (rider 8 Dec): the Smooth score is the last page.
 * Each page fits 11 characters.
 */
object DashPages {
    /** 0.24.0: USED and COST from 10 ml (8 Dec: "USED 2ML" right after the start). */
    const val USED_MIN_ML = 10.0

    fun pages(rideKm: Double?, rideKmPerL: Double?, liveKmPerL: Double?, usedMl: Double?, pricePerL: Double?, engineC: Int?, warming: Boolean, smooth: Int? = null): List<String> =
        listOfNotNull(
            engineC?.takeIf { warming }?.let { "ENG ${it}C" },
            rideKm?.takeIf { it >= 0.1 }?.let { "RIDE %.1fKM".format(it) },
            rideKmPerL?.let { "RIDE %.0fKM/L".format(it) },
            liveKmPerL?.takeIf { it > 0 }?.let { "LIVE %.0fKM/L".format(it) },
            usedMl?.takeIf { it >= USED_MIN_ML }?.let { if (it >= 1000) "USED %.1fL".format(it / 1000) else "USED %.0fML".format(it) },
            usedMl?.takeIf { it >= USED_MIN_ML && (pricePerL ?: 0.0) > 0 }?.let { "COST RS %.0f".format(it / 1000 * pricePerL!!) },
            smooth?.let { "SMOOTH $it" },
        ).map { it.take(11) }
}
