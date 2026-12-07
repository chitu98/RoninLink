package dev.roninlink.protocol

/**
 * Four fixed menu slots, then MORE (0.22.6, rider 7 Dec 2026: "in the morning ENGINE first, then navigation to work,
 * then call, then music; the rest can move to more"). Counting presses works without looking: slot 2 is always the
 * place, slot 3 always CALL. Names are IAction names or "PLACE:<name>".
 *
 * Slot kinds: [AUTO] = ENGINE while warming up, else the first item of the learned order; [PLACE] = the place for this
 * time of day (Work/Office before [Ctx.switchHour], Home after; while navigating NAV INFO); [MUSIC] = NEXT while music
 * plays, else PLAY_PAUSE; anything else = that item.
 */
object MenuSlots {
    const val AUTO = "AUTO"
    const val PLACE = "PLACE"
    const val MUSIC = "MUSIC"
    val DEFAULT = listOf(AUTO, PLACE, "CALL", MUSIC)

    data class Ctx(
        val hour: Int,
        val switchHour: Int = 14,
        val warmingUp: Boolean = false,
        val navigating: Boolean = false,
        val music: Boolean = false,
        val ringing: Boolean = false,
    )

    private val work = Regex("work|office", RegexOption.IGNORE_CASE)
    private val home = Regex("home", RegexOption.IGNORE_CASE)

    /** (main items, items behind MORE). [ordered] = learned / smart order of everything available now. */
    fun plan(ordered: List<String>, slots: List<String>, c: Ctx): Pair<List<String>, List<String>> {
        val pool = if (c.music) ordered else ordered.filter { it != "NEXT" }
        val ring = if (c.ringing) pool.filter { it == "ANSWER" || it == "REJECT" } else emptyList()
        val used = ring.toMutableList()
        fun take(k: String?): String? = k?.takeIf { it in pool && it !in used }?.also { used += it }
        val places = pool.filter { it.startsWith("PLACE:") || it == "HOME" }
        // what the other slots will take, so AUTO does not use it up
        val reserved = slots.flatMap { s ->
            when (s) { AUTO -> emptyList(); PLACE -> places + "NAV_INFO" + "STOP_NAV"; MUSIC -> listOf("PLAY_PAUSE", "NEXT"); else -> listOf(s) }
        }.toSet()
        for (s in slots) {
            when (s) {
                AUTO -> take(if (c.warmingUp && "ENGINE" in pool && "ENGINE" !in used) "ENGINE" else pool.firstOrNull { it !in used && it !in reserved })
                PLACE -> take(
                    if (c.navigating) listOf("NAV_INFO", "STOP_NAV").firstOrNull { it in pool && it !in used }
                    else {
                        val want = if (c.hour < c.switchHour) work else home
                        places.firstOrNull { it.startsWith("PLACE:") && want.containsMatchIn(it.removePrefix("PLACE:")) && it !in used }
                            ?: places.firstOrNull { it !in used }
                    },
                )
                MUSIC -> take(if (c.music && "NEXT" in pool) "NEXT" else "PLAY_PAUSE")
                else -> take(s)
            }
        }
        return used.toList() to pool.filter { it !in used }
    }
}
