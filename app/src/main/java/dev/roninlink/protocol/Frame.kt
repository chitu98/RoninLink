package dev.roninlink.protocol

/**
 * Framing used by the TVS Ronin cluster (SmartXonnect BLE, service "TVSMVGSASBENTORQ").
 *
 * Every frame is 20 bytes:  [0] start (0x5A or 0x5B)  [1] id  [2..17] data  [18] checksum  [19] 0xFF
 *
 * Scrambling: bytes 2..18 are XORed with [KEY] (0xEB). Bytes 0, 1 and 19 stay plain.
 * Checksum (before scrambling) = 255 - (sum of bytes 0..17) % 256.
 *
 * Verified on 1,372 data frames the bike sent (4 May and 29 Nov 2026 captures): 100 % pass.
 * The phone-to-bike direction is assumed to use the same rules (unverified on hardware).
 */
object Frame {
    const val SIZE = 20
    const val KEY = 0xEB
    const val END = 0xFF
    const val START_A = 0x5A
    const val START_B = 0x5B

    fun checksum(frame: ByteArray): Int {
        var sum = 0
        for (i in 0 until SIZE - 2) sum += frame[i].toInt() and 0xFF
        return 255 - (sum % 256)
    }

    /** XOR bytes 2..18 with [key]. XOR is its own inverse, so this both scrambles and unscrambles. */
    fun xor(frame: ByteArray, key: Int = KEY): ByteArray {
        val out = frame.copyOf()
        for (i in 2..SIZE - 2) out[i] = ((out[i].toInt() and 0xFF) xor key).toByte()
        return out
    }

    /** A plain (unscrambled) frame with [data] copied into bytes 2..17 and zero padding. */
    fun plain(start: Int, id: Int, data: ByteArray = ByteArray(0), withChecksum: Boolean = true): ByteArray {
        val f = ByteArray(SIZE)
        f[0] = start.toByte()
        f[1] = id.toByte()
        data.copyInto(f, 2, 0, minOf(data.size, 16))
        f[SIZE - 1] = END.toByte()
        if (withChecksum) f[SIZE - 2] = checksum(f).toByte()
        return f
    }

    /** Unscramble a frame the bike sent. Returns null for wrong size, wrong markers, all-zero idle frames or a bad checksum. */
    fun decodeFromBike(raw: ByteArray): ByteArray? {
        if (raw.size != SIZE) return null
        val start = raw[0].toInt() and 0xFF
        if (start != START_A) return null              // 5B frames from the bike are not scrambled the same way
        if ((raw[SIZE - 1].toInt() and 0xFF) != END) return null
        val plain = xor(raw)
        return if ((plain[SIZE - 2].toInt() and 0xFF) == checksum(plain)) plain else null
    }

    fun hex(b: ByteArray): String = b.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    fun parseHex(s: String): ByteArray? {
        val clean = s.replace(Regex("[^0-9A-Fa-f]"), "")
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}

/** How frames are prepared before they are written. Adjustable from the Lab screen for experiments. */
data class TxOptions(
    /** Scramble phone-to-bike frames with 0xEB (believed required on the Ronin). */
    val scramble: Boolean = true,
    /** Put a checksum in byte 18 of every frame, not only navigation frames. */
    val checksumAll: Boolean = false,
    /** Checksum on the turn-text frame 5B 4F. Off by default: the 30 Nov test showed no text with it on. */
    val navTextChecksum: Boolean = false,
) {
    /**
     * Finalise a plain frame for the wire. [needsChecksum] is true for frames that always carry one (navigation).
     * [keepByte18] leaves byte 18 as built (a 17-character text uses it).
     */
    fun encode(plainFrame: ByteArray, needsChecksum: Boolean, keepByte18: Boolean = false): ByteArray {
        val f = plainFrame.copyOf()
        if (!keepByte18) {
            f[Frame.SIZE - 2] = if (needsChecksum || checksumAll) Frame.checksum(f).toByte() else 0
        }
        f[Frame.SIZE - 1] = Frame.END.toByte()
        return if (scramble) Frame.xor(f) else f
    }
}
