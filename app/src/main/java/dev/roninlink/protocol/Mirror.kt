package dev.roninlink.protocol

/**
 * What the cluster is showing because of what we sent: decoded from every plain frame the app writes, for the
 * Cluster tab's replica (rider 2 Dec 2026). Plain frame = [start, id, data 2..17, checksum].
 */
data class Mirror(
    val navCode: Int? = null, val navDist: Int = 0, val navEta: Int = 0, val navStage: Int = 0, val navAt: Long = 0,
    val text: String = "", val textAt: Long = 0,
    val caller: String = "", val callerAt: Long = 0,
    val signal: Int = 0, val battery: Int = 0, val missed: Int = 0, val sms: Int = 0,
    val hour: Int = 0, val minute: Int = 0, val pm: Boolean? = null, val statusAt: Long = 0,
    val writes: List<Long> = emptyList(),
) {
    fun navShown(now: Long) = navCode != null && navCode != TurnCodes.BLANK && now - navAt < 6_000
    fun textShown(now: Long) = text.isNotBlank() && now - textAt < 6_000
    fun callerShown(now: Long) = caller.isNotBlank() && now - callerAt < 8_000
    fun writesPerSecond(now: Long) = writes.count { now - it < 10_000 } / 10.0

    fun onSent(f: ByteArray, now: Long): Mirror {
        if (f.size < 18) return this
        fun u(i: Int) = f[i].toInt() and 0xFF
        val w = (writes.filter { now - it < 10_000 } + now)
        val start = u(0); val id = u(1)
        return when {
            start == 0x5A && id == 0x4E -> copy(navCode = u(9), navDist = u(2) * 256 + u(3), navEta = u(4) * 256 + u(5), navStage = u(14), navAt = now, writes = w)
            start == 0x5B && id == 0x4C -> copy(text = ascii(f), textAt = now, writes = w)
            start == 0x5B && id == 0x43 -> copy(caller = ascii(f), callerAt = now, writes = w)
            start == 0x5B && id == 0x4A -> copy(
                signal = u(2) shr 4, battery = u(2) and 0x0F, missed = u(10), sms = u(15),
                hour = u(6), minute = u(7), pm = when (u(9)) { 0 -> false; 1 -> true; else -> null }, statusAt = now, writes = w,
            )
            else -> copy(writes = w)
        }
    }

    private fun ascii(f: ByteArray) = (2..17).map { (f[it].toInt() and 0xFF) }.takeWhile { it != 0 }
        .joinToString("") { if (it in 32..126) it.toChar().toString() else " " }.trimEnd()

    companion object {
        /** Distance as the cluster draws it: below 100 m only "0" + the last digit ("tens" mode sends 9 for 90 m). */
        fun distanceText(wire: Int): String = when {
            wire <= 0 -> "00m"
            wire < 100 -> "0${wire % 10}m"
            wire < 1000 -> "${wire}m"
            else -> "%.1fkm".format(wire / 1000.0)
        }

        /** Arrival time the cluster computes: its clock + ETA minutes, 12-hour with AM/PM. */
        fun eta(hour12: Int, minute: Int, pm: Boolean, etaMin: Int): Pair<String, Boolean> {
            val h24 = (hour12 % 12) + if (pm) 12 else 0
            val t = (h24 * 60 + minute + etaMin) % (24 * 60)
            val h = t / 60; val m = t % 60
            return "%d:%02d".format(if (h % 12 == 0) 12 else h % 12, m) to (h >= 12)
        }
    }
}
