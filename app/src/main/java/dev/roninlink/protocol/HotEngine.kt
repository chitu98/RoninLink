package dev.roninlink.protocol

/**
 * Hot-engine alert (0.24.0): true once when the running engine reaches [WarmUp.HOT_C]; again only after it cooled below
 * [WarmUp.HOT_REARM_C] and at least [GAP_MS] later. New connection = fresh state ([reset]).
 */
class HotEngine {
    private var armed = true
    private var lastAt = 0L

    fun feed(now: Long, engineC: Int?, rpm: Int): Boolean {
        val c = engineC ?: return false
        if (c < WarmUp.HOT_REARM_C) { armed = true; return false }
        if (rpm <= 0 || !armed || c < WarmUp.HOT_C) return false
        if (lastAt != 0L && now - lastAt < GAP_MS) return false
        armed = false; lastAt = now
        return true
    }

    fun reset() { armed = true; lastAt = 0L }

    companion object { const val GAP_MS = 10 * 60_000L }
}
