package dev.roninlink.protocol

import kotlin.math.roundToInt

/**
 * The Ronin's phone panel has two 2-digit number displays (next to the missed-call and message icons) and two bar
 * icons (signal, battery). They are driven by the status frame 5B 4A. This decides what goes in them.
 * Which status byte feeds which number display is found with [PROBE]: one frame puts a different number in each
 * candidate byte, and the rider reads which number appears where.
 */
object ClusterSlots {
    /** What a number display shows. */
    enum class Source(val label: String) {
        OFF("Off (0)"),
        PHONE("Phone count"),
        SMOOTH("Smooth score"),
        ENGINE_C("Engine °C"),
        FUEL("Fuel bars"),
        BIKE_VOLTS("Bike battery V"),
    }

    enum class SignalSource(val label: String) { PHONE("Phone signal"), COUNTDOWN("Turn countdown"), EMPTY("Empty (0)") }
    enum class BatterySource(val label: String) { PHONE("Phone battery"), BIKE("Bike battery"), EMPTY("Empty (0)"), HIDE("Hide both icons") }

    /** Battery nibble that blanks both the signal and battery icons (values above 5 did, rider's test 1 Dec 2026). */
    const val HIDE_ICONS_VALUE = 6

    /** Candidate status bytes (frame index) and the number each gets during the probe. */
    val PROBE: Map<Int, Int> = linkedMapOf(3 to 11, 10 to 22, 15 to 33, 5 to 44)

    /** Frame byte for a number read on the cluster during the probe, or null. */
    fun byteForProbeNumber(n: Int): Int? = PROBE.entries.firstOrNull { it.value == n }?.key

    fun value(src: Source, phoneCount: Int, smooth: Int?, t: Telemetry): Int = when (src) {
        Source.OFF -> 0
        Source.PHONE -> phoneCount
        Source.SMOOTH -> smooth ?: 0
        Source.ENGINE_C -> t.engineC ?: 0
        Source.FUEL -> t.fuelRaw ?: 0
        Source.BIKE_VOLTS -> t.batteryV?.roundToInt() ?: 0   // 2 digits: 12.3 V shows 12 (×10 was capped at 99)
    }.coerceIn(0, 99)

    /** Signal bars as a turn countdown: 4 far away, 0 at the turn; null = not navigating. */
    fun countdownBars(distanceM: Int?): Int? = when {
        distanceM == null -> null
        distanceM > 400 -> 4
        distanceM > 200 -> 3
        distanceM > 100 -> 2
        distanceM > 50 -> 1
        else -> 0
    }

    /**
     * Engine warm-up on the battery icon (rider 4 Dec 2026: "cue of engine ready"): 0 bars cold, 1 = ready to ride
     * gently (38 °C), 2 = 55 °C, 3 = 70 °C (no redline yet), 4 = 80 °C fully warm. The icon shows 0..4 only.
     */
    /**
     * Battery-icon warm-up cue at [now] (0.22.3, rider 5 Dec 2026: the steady bars looked like the phone battery):
     * while warming it blinks between the stage and one bar more every 2 s; for 60 s after 80 °C ([warmAtMs]) a
     * steady 4 bars; null = show the normal icon.
     */
    fun warmCue(now: Long, warming: Boolean, engineC: Int?, warmAtMs: Long?): Int? = when {
        warming -> warmBars(engineC).let { b -> if ((now / 2_000) % 2 == 0L) b else minOf(b + 1, 4) }
        warmAtMs != null && now - warmAtMs in 0 until 60_000 -> 4
        else -> null
    }

    fun warmBars(engineC: Int?): Int = when {
        engineC == null -> 0
        engineC >= 80 -> 4
        engineC >= 70 -> 3
        engineC >= 55 -> 2
        engineC >= 38 -> 1
        else -> 0
    }

    /** Bike battery as 0..4 bars: 14.0+ charging, 12.6+ full, 12.3+, 12.0+, below. */
    fun bikeBatteryLevel(v: Double?): Int = when {
        v == null -> 0
        v >= 14.0 -> 4
        v >= 12.6 -> 3
        v >= 12.3 -> 2
        v >= 12.0 -> 1
        else -> 0
    }
}
