package dev.roninlink.protocol

/** Odometer-based maintenance reminders (chain cleaning every 250 km by default). */
object Maintenance {
    const val SOON_KM = 20.0

    data class Status(val sinceKm: Double, val remainingKm: Double, val due: Boolean, val soon: Boolean) {
        /** Short text for the cluster's message line (11 characters max), or null when nothing to say. */
        fun clusterText(): String? = when {
            due -> "CLEAN CHAIN"
            soon -> "CHAIN %dKM".format(remainingKm.toInt().coerceAtLeast(1))
            else -> null
        }
    }

    fun chain(odometerKm: Double, doneAtKm: Double, intervalKm: Int): Status {
        val since = (odometerKm - doneAtKm).coerceAtLeast(0.0)
        val remaining = intervalKm - since
        return Status(since, remaining, remaining <= 0, remaining in 0.0..SOON_KM && remaining > 0)
    }
}
