package dev.roninlink.protocol

/**
 * Lab test for short distances. Below 100 m the cluster shows "0" + the last digit (10 -> "00m", 25 -> "05m",
 * rider's sweep 1 Dec 2026), from 100 m the full number. Each variant sends the same distance in a different way;
 * the rider films the cluster and reports which one reads right.
 *
 * Each variant uses its own ETA (variant number in minutes), so the cluster's arrival time steps by one minute per
 * variant and the video shows which one is on without the app in frame.
 */
object DistanceProbe {
    data class Variant(val id: String, val what: String, val frame: ByteArray)

    private fun bcd(n: Int): Int {
        var v = n.coerceIn(0, 9999); var out = 0; var shift = 0
        while (v > 0) { out = out or ((v % 10) shl shift); v /= 10; shift += 4 }
        return out
    }

    /** Plain 5A4E frames (checksum included). [code] is the arrow, 0x03 = turn right. */
    fun variants(distanceM: Int, code: Int = 0x03): List<Variant> {
        val d = distanceM.coerceIn(0, 9999)
        var n = 0
        fun base(dist: Int = d, stage: Int = 1, remaining: Int = 0, edit: (ByteArray) -> Unit = {}): ByteArray {
            n++
            val p = RoninTx.nav(dist, n, code, stage, remaining)
            edit(p)
            return Frame.plain(Frame.START_A, 0x4E, p.copyOfRange(2, 18), withChecksum = true)
        }
        return listOf(
            Variant("A", "$d m as today (stage 1)", base()),
            Variant("B", "$d m, stage 2", base(stage = 2)),
            Variant("C", "$d m, stage 3 (left close)", base(stage = 3)),
            Variant("D", "$d m, stage 4 (right close)", base(stage = 4)),
            Variant("E", "$d m, byte 10 = 0", base { it[10] = 0 }),
            Variant("F", "$d m, byte 10 = 2", base { it[10] = 2 }),
            Variant("G", "$d m, byte 11 = 0", base { it[11] = 0 }),
            Variant("H", "$d m, byte 11 = 2", base { it[11] = 2 }),
            Variant("I", "$d as BCD (0x%04X)".format(bcd(d)), base(dist = bcd(d))),
            Variant("J", "$d × 10 = ${d * 10}", base(dist = d * 10)),
            Variant("K", "$d m + remaining = $d", base(remaining = d)),
            Variant("L", "$d m, byte 12 = 1", base { it[12] = 1 }),
            Variant("M", "$d m, byte 13 = 1", base { it[13] = 1 }),
            Variant("N", "$d m, byte 15 = 1", base { it[15] = 1 }),
            Variant("O", "$d m, byte 16 = 1", base { it[16] = 1 }),
            Variant("P", "$d m, byte 17 = 1", base { it[17] = 1 }),
            Variant("Q", "check: ${d + 100} m", base(dist = d + 100)),
        )
    }
}
