package dev.roninlink.protocol

/**
 * Lab "Bike finder" (0.19, rider 3 Dec 2026: "leave no stone unturned"). Two tools on the bike's 5A frames:
 *
 *  * Switch finder: a quiet [baseline] (nobody touches anything) then an [action] window (e.g. "hold the front brake").
 *    Bytes that changed in the action but not in the baseline are the switch.
 *  * Value finder: the rider types a number the cluster shows (avg speed 32, engine time 125 …); every byte and
 *    byte pair of the latest frames is checked with the usual scalings (×1, /10, −40).
 */
class BikeFinder {
    enum class Phase { IDLE, BASELINE, ACTION }

    var phase = Phase.IDLE; private set
    private val latest = HashMap<Int, IntArray>()                     // frame id -> last decoded bytes
    private val baseChanges = HashMap<Int, Int>()                     // id*100+i -> changes in baseline
    private val actionChanges = HashMap<Int, MutableList<Pair<Int, Int>>>()   // id*100+i -> (old,new) in action
    private val prev = HashMap<Int, Int>()

    fun startBaseline() { phase = Phase.BASELINE; baseChanges.clear(); actionChanges.clear(); prev.clear() }
    fun startAction() { phase = Phase.ACTION; actionChanges.clear() }
    fun stop() { phase = Phase.IDLE }

    /** A decoded 5A frame (bytes after XOR). Always keeps the latest copy for the value finder. */
    fun feed(f: ByteArray) {
        if (f.size < 19 || (f[0].toInt() and 0xFF) != 0x5A) return
        val id = f[1].toInt() and 0xFF
        val bytes = IntArray(19) { f[it].toInt() and 0xFF }
        latest[id] = bytes
        if (phase == Phase.IDLE) return
        for (i in 2..17) {                                    // 18 is the checksum
            val k = id * 100 + i
            val v = bytes[i]
            val old = prev.put(k, v) ?: continue
            if (old == v) continue
            when (phase) {
                Phase.BASELINE -> baseChanges[k] = (baseChanges[k] ?: 0) + 1
                Phase.ACTION -> actionChanges.getOrPut(k) { mutableListOf() } += old to v
                Phase.IDLE -> Unit
            }
        }
    }

    /** "5A11[3] 0→1 (2×)" for each byte that moved in the action and not (or much less) in the baseline. */
    fun switchResult(): List<String> = actionChanges.entries
        .filter { (k, ch) -> (baseChanges[k] ?: 0) * 3 < ch.size || (baseChanges[k] ?: 0) == 0 }
        .sortedBy { it.key }
        .map { (k, ch) ->
            val first = ch.first()
            "5A%02X[%d] %d→%d (%d×)%s".format(k / 100, k % 100, first.first, first.second, ch.size,
                if ((baseChanges[k] ?: 0) > 0) ", also ${baseChanges[k]}× when idle" else "")
        }

    /** Bytes or byte pairs in the latest frames that equal [target] under a usual scaling. */
    fun findValue(target: Double): List<String> {
        val out = ArrayList<String>()
        fun near(x: Double) = kotlin.math.abs(x - target) < 0.05 || (target >= 10 && kotlin.math.abs(x - target) <= 0.5)
        for ((id, b) in latest.toSortedMap()) {
            for (i in 2..17) {
                val v = b[i].toDouble()
                if (near(v)) out += "5A%02X[%d] = %d".format(id, i, b[i])
                if (near(v / 10)) out += "5A%02X[%d] /10 = %.1f".format(id, i, v / 10)
                if (near(v - 40)) out += "5A%02X[%d] −40 = %d".format(id, i, b[i] - 40)
                if (i < 17) {
                    val be = (b[i] shl 8 or b[i + 1]).toDouble(); val le = (b[i + 1] shl 8 or b[i]).toDouble()
                    if (near(be)) out += "5A%02X[%d..%d] = %d".format(id, i, i + 1, be.toInt())
                    if (near(be / 10)) out += "5A%02X[%d..%d] /10 = %.1f".format(id, i, i + 1, be / 10)
                    if (near(be / 60)) out += "5A%02X[%d..%d] minutes→h = %.1f".format(id, i, i + 1, be / 60)
                    if (near(le)) out += "5A%02X[%d..%d] (little-endian) = %d".format(id, i, i + 1, le.toInt())
                }
            }
        }
        return out.distinct()
    }
}
