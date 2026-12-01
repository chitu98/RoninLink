package dev.roninlink.protocol

/**
 * Reports every change in the bike's switch and status bytes, to find which byte the i-button (and other
 * switches) move. Watches 5A 10 bytes 11-13 and every data byte of 5A 11 and 5A 12.
 */
class FieldWatcher {
    private val last = HashMap<Int, Int>()

    /** Returns lines like "5A11[14] 0 -> 1" for each byte that changed in this frame. */
    fun feed(raw: ByteArray): List<String> {
        // anything that is not a normal data frame (for example a 5B frame) is worth seeing whole
        if (raw.size == Frame.SIZE && (raw[0].toInt() and 0xFF) == Frame.START_B) return listOf("5B frame ${Frame.hex(raw)}")
        val f = Frame.decodeFromBike(raw) ?: return emptyList()
        val id = f[1].toInt() and 0xFF
        val indexes = when (id) {
            0x10 -> 11..13
            0x11, 0x12 -> 2..17
            else -> return emptyList()
        }
        val out = ArrayList<String>()
        for (i in indexes) {
            val v = f[i].toInt() and 0xFF
            val old = last.put(id * 100 + i, v)
            if (old != null && old != v) out += "5A%02X[%d] %d -> %d".format(id, i, old, v)
        }
        return out
    }

    fun reset() = last.clear()
}
