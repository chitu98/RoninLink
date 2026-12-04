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

    /**
     * [shareEtaWithoutNav]: SHARE ETA also without navigation (then it has no arrival time: "On my way").
     * Off by default (rider 4 Dec 2026: the ETA only exists while Maps navigates).
     */
    fun order(riderOrder: List<String>, ringing: Boolean, navigating: Boolean, music: Boolean, smart: Boolean = true, shareEtaWithoutNav: Boolean = false): List<String> {
        val navOnly = if (shareEtaWithoutNav) NAV_ONLY else NAV_ONLY + "SHARE_ETA"
        val base = if (navigating) riderOrder else riderOrder.filter { it !in navOnly }
        if (!smart) return (if (ringing) listOf("ANSWER", "REJECT") else emptyList()) + base
        val first = buildList {
            if (ringing) { add("ANSWER"); add("REJECT") }
            if (navigating) listOf("NAV_INFO", "SHARE_ETA", "FUEL", "STOP_NAV").filter { it in base }.forEach { add(it) }
            if (music) listOf("NEXT", "PLAY_PAUSE").filter { it in base }.forEach { add(it) }
        }
        return first + base.filter { it !in first }
    }
}
