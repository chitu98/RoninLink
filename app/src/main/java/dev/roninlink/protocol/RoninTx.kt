package dev.roninlink.protocol

import java.util.Calendar

/**
 * Phone-to-bike frames, returned PLAIN (unscrambled). Pass them through [TxOptions.encode] before writing.
 * Layouts follow the stock app's behaviour as publicly documented; none is confirmed on a Ronin yet,
 * which is what the Lab screen is for.
 */
object RoninTx {

    /**
     * Status / clock frame 5B 4A.
     * [2] signal (high nibble) | phone battery level 0..4 (low nibble)   [3] unknown, keep 0 (was thought overspeed)
     * [6] hour  [7] minute  [8] second  [9] 24 h: 0x10 AM / 0x11 PM, 12 h: 0 AM / 1 PM
     * [10] missed calls  [12] day  [13] month  [14] year % 100  [15] missed SMS
     */
    fun status(
        cal: Calendar = Calendar.getInstance(),
        use24h: Boolean = true,
        batteryPercent: Int = 100,
        signalBars: Int = 4,
        /** [3]: 120 here lit the missed-call and message icons on the Ronin (1 Dec 2026); Disha sends 0. */
        overspeedKmh: Int = 0,
        missedCalls: Int = 0,
        missedSms: Int = 0,
        /** Raw 0..15 for the battery icon nibble; overrides [batteryPercent] (Lab icon test). */
        batteryRaw: Int? = null,
        /** [16] voice assistant available. TVS Connect likely sets it; the i-button may only report when it is 1. */
        voiceAssist: Boolean = false,
        /**
         * Raw [16] (overrides [voiceAssist]). TVS Connect answers an i-button long press with 0x20 ("busy") and then
         * 0x50 ("done"); the bike clears the press (5A10[11] = 4) about 1 s after 0x50 (snoop 1 Dec 2026).
         */
        flags16: Int? = null,
        /** Extra values by frame index (for the number displays and the probe), applied last. */
        extra: Map<Int, Int> = emptyMap(),
    ): ByteArray {
        val h24 = cal.get(Calendar.HOUR_OF_DAY)
        val pm = h24 >= 12
        val hour = if (use24h) h24 else (h24 % 12).let { if (it == 0) 12 else it }
        val ampm = if (use24h) (if (pm) 0x11 else 0x10) else (if (pm) 1 else 0)
        val batt = batteryRaw?.coerceIn(0, 15) ?: when {
            batteryPercent <= 20 -> 0; batteryPercent <= 40 -> 1; batteryPercent <= 60 -> 2; batteryPercent <= 80 -> 3; else -> 4
        }
        val d = ByteArray(16)
        d[0] = (((signalBars.coerceIn(0, 15)) shl 4) or batt).toByte()          // frame [2]
        d[1] = overspeedKmh.coerceIn(0, 255).toByte()                           // [3]
        d[4] = hour.toByte()                                                    // [6]
        d[5] = cal.get(Calendar.MINUTE).toByte()                                // [7]
        d[6] = cal.get(Calendar.SECOND).toByte()                                // [8]
        d[7] = ampm.toByte()                                                    // [9]
        d[8] = missedCalls.coerceIn(0, 255).toByte()                            // [10]
        d[10] = cal.get(Calendar.DAY_OF_MONTH).toByte()                         // [12]
        d[11] = (cal.get(Calendar.MONTH) + 1).toByte()                          // [13]
        d[12] = (cal.get(Calendar.YEAR) % 100).toByte()                         // [14]
        d[13] = missedSms.coerceIn(0, 255).toByte()                             // [15]
        d[14] = (flags16 ?: if (voiceAssist) 1 else 0).toByte()                 // [16]
        for ((i, v) in extra) if (i in 2..17) d[i - 2] = v.coerceIn(0, 255).toByte()
        return Frame.plain(Frame.START_B, 0x4A, d, withChecksum = false)
    }

    /**
     * Navigation frame 5A 4E (always checksummed).
     * [2..3] distance to next turn, metres  [4..5] ETA minutes  [6..8] remaining distance (unused, 0)
     * [9] turn code  [10] 1  [11] 1  [14] stage
     */
    fun nav(distanceM: Int, etaMin: Int, code: Int, stage: Int, remaining: Int = 0): ByteArray {
        val d = ByteArray(16)
        val dist = distanceM.coerceIn(0, 0xFFFF)
        val eta = etaMin.coerceIn(0, 0xFFFF)
        val left = remaining.coerceIn(0, 0xFFFFFF)
        d[0] = (dist shr 8).toByte(); d[1] = dist.toByte()
        d[2] = (eta shr 8).toByte(); d[3] = eta.toByte()
        d[4] = (left shr 16).toByte(); d[5] = (left shr 8).toByte(); d[6] = left.toByte()   // [6..8]
        d[7] = code.toByte()        // [9]
        d[8] = 1                    // [10]
        d[9] = 1                    // [11]
        d[12] = stage.toByte()      // [14]
        return Frame.plain(Frame.START_A, 0x4E, d, withChecksum = true)
    }

    /** Navigation text 5B 4F, up to 16 ASCII characters (always checksummed). */
    fun navText(text: String): ByteArray = Frame.plain(Frame.START_B, 0x4F, ascii(text, 16), withChecksum = true)

    /** Turn text using bytes 2..18 (17 characters, no room for a checksum). Encode with keepByte18 = true. */
    fun navText17(text: String): ByteArray {
        val f = ByteArray(Frame.SIZE)
        f[0] = Frame.START_B.toByte(); f[1] = 0x4F
        ascii(text, 17).copyInto(f, 2)
        f[Frame.SIZE - 1] = Frame.END.toByte()
        return f
    }

    /** Rider name greeting 5B 52. */
    fun riderName(name: String): ByteArray = Frame.plain(Frame.START_B, 0x52, ascii(name, 16), withChecksum = false)

    /** Incoming caller 5B 43 (name or number, +91 stripped). */
    fun caller(nameOrNumber: String): ByteArray =
        Frame.plain(Frame.START_B, 0x43, ascii(nameOrNumber.removePrefix("+91").trim(), 16), withChecksum = false)

    /** Characters the caller line shows (30 Nov test: "HELLO RONIN" showed as "HELLO RONI"). */
    const val CALLER_WIDTH = 10

    /**
     * Scroll steps for a text longer than [width]: the start, then one character at a time, ending on the last
     * [width] characters. A text that fits gives one step.
     */
    fun marquee(text: String, width: Int): List<String> {
        val t = String(ascii(text.removePrefix("+91").trim(), 64), Charsets.US_ASCII)
        if (t.length <= width) return listOf(t)
        return (0..t.length - width).map { t.substring(it, it + width) }
    }

    /** Free text line 5B 4C. */
    fun message(text: String): ByteArray = Frame.plain(Frame.START_B, 0x4C, ascii(text, 16), withChecksum = false)

    /** Message line with raw byte values (Lab character test: which non-ASCII codes have glyphs). */
    fun messageBytes(bytes: List<Int>): ByteArray =
        Frame.plain(Frame.START_B, 0x4C, ByteArray(16) { i -> (bytes.getOrNull(i) ?: 0x20).toByte() }, withChecksum = false)

    /**
     * Cluster brightness 5A F1, as TVS Connect sends it (snoop 1 Dec 2026): [2] level (4/5/6 = 40/50/60 %),
     * [13] = 1, no checksum. Levels 1–10 assumed (10–100 %).
     */
    fun brightness(level: Int): ByteArray {
        val d = ByteArray(16)
        d[0] = level.coerceIn(1, 10).toByte()        // [2]
        d[11] = 1                                    // [13]
        return Frame.plain(Frame.START_A, 0xF1, d, withChecksum = false)
    }

    /**
     * The English (Latin) part of a name, for the cluster: "まぁ Maa" -> "Maa", "田中 Tanaka" -> "Tanaka".
     * Empty when the name has no Latin letters at all (the caller then transliterates or falls back).
     */
    fun englishOnly(s: String): String {
        val kept = String(ascii(s, 64), Charsets.US_ASCII).trim()
        return if (kept.any { it.isLetter() }) kept else ""
    }

    /** Printable ASCII the cluster font cannot draw (shown as junk): replaced before sending. */
    private val NO_GLYPH = setOf('_', '~', '{', '}', '[', ']', '@', '#', '$', '^', '`', '\\', '*', '"')

    /** Clean a string to what the cluster font can show. */
    fun ascii(s: String, max: Int): ByteArray {
        // the cluster shows basic Latin only: keep that, turn no-break spaces into spaces, drop the rest
        // symbols the font draws as junk ("| F.I.R. | Ep 406" showed gibberish, 3 Dec 2026): '|' -> '-', the rest -> space
        val clean = s.mapNotNull { c ->
            when {
                c == '|' -> '-'
                c in NO_GLYPH -> ' '
                c.code in 0x20..0x7E -> c
                c.code == 0xA0 -> ' '
                else -> null
            }
        }.joinToString("").replace(Regex(" +"), " ").replace(Regex("^[- ]+|[- ]+$"), "").trim()
        return clean.take(max).toByteArray(Charsets.US_ASCII)
    }
}
