package dev.roninlink.protocol

/**
 * Smart i-menu ordering (rider's pick, 3 Dec 2026): what is happening comes first, then the rider's own order.
 *  * ringing    -> ANSWER, REJECT first
 *  * navigating -> NAV_INFO, SHARE_ETA, FUEL, STOP_NAV
 *  * music      -> NEXT, PLAY_PAUSE
 * Items that make no sense now are dropped (STOP_NAV / NAV_INFO / SHARE_ETA without navigation). Names are IAction names.
 */
object MenuOrder {
    val NAV_ONLY = setOf("NAV_INFO", "STOP_NAV")

    fun order(riderOrder: List<String>, ringing: Boolean, navigating: Boolean, music: Boolean, smart: Boolean = true): List<String> {
        val base = if (navigating) riderOrder else riderOrder.filter { it !in NAV_ONLY }
        if (!smart) return (if (ringing) listOf("ANSWER", "REJECT") else emptyList()) + base
        val first = buildList {
            if (ringing) { add("ANSWER"); add("REJECT") }
            if (navigating) listOf("NAV_INFO", "SHARE_ETA", "FUEL", "STOP_NAV").filter { it in base }.forEach { add(it) }
            if (music) listOf("NEXT", "PLAY_PAUSE").filter { it in base }.forEach { add(it) }
        }
        return first + base.filter { it !in first }
    }
}
