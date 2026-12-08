package dev.roninlink.protocol

/**
 * What the i-menu shows right now (0.21, agreed with the rider 4 Dec 2026). Runs after [MenuOrder] (ringing / nav /
 * music first) and [MenuLearn] (habits by time of day):
 *  * hide what cannot work: NEXT SONG without music playing;
 *  * bring forward what the moment needs: the last pick (for 2 min), ENGINE while warming up, FUEL when fuel is low,
 *    DASH just after a ride stops (0.23.2: TRIP and SMOOTH merged into DASH);
 *  * while moving at most [MOVING_MAX] items: the rest sit behind a last item MORE (less waiting while riding).
 * Names are IAction names or "PLACE:<name>".
 */
object MenuPlan {
    const val MOVING_MAX = 5
    const val MORE = "MORE"

    data class Now(
        val moving: Boolean = false,
        val warmingUp: Boolean = false,
        val fuelLow: Boolean = false,
        val justStopped: Boolean = false,
        val music: Boolean = false,
        /** Picked in the last 2 minutes (redo), or null. */
        val lastPick: String? = null,
    )

    /** (items to show, items behind MORE; empty when everything fits). */
    fun plan(ordered: List<String>, now: Now): Pair<List<String>, List<String>> {
        var l = if (now.music) ordered else ordered.filter { it != "NEXT" }
        val ring = l.filter { it == "ANSWER" || it == "REJECT" }
        val boost = buildList {
            now.lastPick?.let { add(it) }
            if (now.warmingUp) add("ENGINE")
            if (now.fuelLow) add("FUEL")
            if (now.justStopped) add("DASH")
        }.filter { it in l && it !in ring }.distinct()
        l = ring + boost + l.filter { it !in ring && it !in boost }
        if (!now.moving || l.size <= MOVING_MAX) return l to emptyList()
        return l.take(MOVING_MAX - 1) to l.drop(MOVING_MAX - 1)
    }
}
