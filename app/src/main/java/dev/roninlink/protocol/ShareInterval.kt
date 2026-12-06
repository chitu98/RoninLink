package dev.roninlink.protocol

/**
 * How often Share live uploads new log lines (0.22.4, rider 6 Dec 2026: "manual or automatic instead of fixed 20 s").
 * AUTO: 10 s while riding or navigating (moved in the last 2 min), 1 min parked with the bike connected, 5 min when the
 * bike is not connected. A number = that many seconds.
 */
object ShareInterval {
    const val AUTO = "AUTO"
    val choices = listOf(AUTO to "Automatic", "10" to "Every 10 s", "20" to "Every 20 s", "60" to "Every 1 min", "300" to "Every 5 min")

    fun ms(choice: String, bikeConnected: Boolean, navigating: Boolean, movedAgoMs: Long): Long {
        choice.toLongOrNull()?.let { return it.coerceIn(5, 3_600) * 1000 }
        return when {
            navigating || (bikeConnected && movedAgoMs in 0..120_000) -> 10_000
            bikeConnected -> 60_000
            else -> 300_000
        }
    }
}
