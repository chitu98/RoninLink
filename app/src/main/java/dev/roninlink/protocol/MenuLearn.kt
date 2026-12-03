package dev.roninlink.protocol

import kotlin.math.abs
import kotlin.math.min

/**
 * The i-menu learns what the rider picks at what time of day (rider 3 Dec 2026: "after 6 pm I navigate home first,
 * in the morning work should come first"). Picks are counted per hour of the day; older picks fade (each new pick
 * multiplies the rest by [decay]), so habits can change. Items with a clear habit at this hour move to the front,
 * the rest keep the rider's order.
 */
class MenuLearn(private val decay: Double = 0.97) {
    private val counts = mutableMapOf<String, DoubleArray>()

    fun record(key: String, hour: Int) {
        for (v in counts.values) for (i in v.indices) v[i] *= decay
        counts.getOrPut(key) { DoubleArray(24) }[hour.mod(24)] += 1.0
    }

    /** Picks near [hour]: same hour counts fully, ±1 h 0.6, ±2 h 0.3. */
    fun score(key: String, hour: Int): Double {
        val v = counts[key] ?: return 0.0
        var s = 0.0
        for (h in 0 until 24) {
            val d = abs(h - hour.mod(24)).let { min(it, 24 - it) }
            s += v[h] * when (d) { 0 -> 1.0; 1 -> 0.6; 2 -> 0.3; else -> 0.0 }
        }
        return s
    }

    /** Items picked at least [minScore] times around this hour first (most picked first), then the rest as given. */
    fun order(keys: List<String>, hour: Int, minScore: Double = 1.5): List<String> {
        val scored = keys.map { it to score(it, hour) }
        val front = scored.filter { it.second >= minScore }.sortedByDescending { it.second }.map { it.first }
        return front + keys.filter { it !in front }
    }

    fun encode(): String = counts.entries.joinToString(";") { (k, v) -> k.replace(';', ' ').replace('=', ' ') + "=" + v.joinToString(",") { "%.3f".format(java.util.Locale.US, it) } }

    companion object {
        fun decode(s: String?): MenuLearn = MenuLearn().also { m ->
            s?.split(';')?.forEach { e ->
                val k = e.substringBefore('=', ""); val vs = e.substringAfter('=', "").split(',').mapNotNull { it.toDoubleOrNull() }
                if (k.isNotBlank() && vs.size == 24) m.counts[k] = vs.toDoubleArray()
            }
        }
    }
}
