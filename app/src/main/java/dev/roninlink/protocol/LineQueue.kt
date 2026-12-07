package dev.roninlink.protocol

/**
 * Messages that could not show because the line was busy (menu open, caller, a turn near) wait here and show when the
 * line is free (0.22.6: on 5 and 6 Dec warm-up stages were dropped: `LINE skipped GUIDE "EASY <4000" (showing MENU)`).
 * One waiting message per priority (the newest wins); each expires after [keepMs].
 */
class LineQueue(private val keepMs: Long = 90_000) {
    data class Item(val text: String, val seconds: Int, val priority: LineArbiter.Priority, val at: Long)

    private val waiting = HashMap<LineArbiter.Priority, Item>()

    fun add(text: String, seconds: Int, priority: LineArbiter.Priority, now: Long) { waiting[priority] = Item(text, seconds, priority, now) }

    /** The most important message still worth showing, removed from the queue; null when none. */
    fun take(now: Long): Item? {
        waiting.values.removeAll { now - it.at > keepMs }
        val best = waiting.values.maxByOrNull { it.priority.level } ?: return null
        waiting.remove(best.priority)
        return best
    }

    fun clear() = waiting.clear()
}
