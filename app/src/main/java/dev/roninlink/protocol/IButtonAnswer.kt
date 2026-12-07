package dev.roninlink.protocol

/**
 * How the app answers an i-button long press in status byte [16] (0.22.6 test, switched in remote config "iAnswer"
 * between rides). The bike holds its listening screen 5-6 s on 7 Dec (25 presses) although the app answered "done"
 * after 1 s; the 1 Dec TVS Connect log showed the press clearing ~1 s after "done". Steps = (ms after the press, flag;
 * null = back to normal).
 *  * A: busy at once, done after 1 s, normal after 6 s (0.11 to 0.22.5)
 *  * B: done at once, normal after 5 s
 *  * C: busy, done after 0.2 s, normal after 1.2 s
 */
object IButtonAnswer {
    fun steps(variant: String): List<Pair<Long, Int?>> = when (variant.uppercase()) {
        "B" -> listOf(0L to 0x50, 5_000L to null)
        "C" -> listOf(0L to 0x20, 200L to 0x50, 1_200L to null)
        else -> listOf(0L to 0x20, 1_000L to 0x50, 6_000L to null)
    }
}
