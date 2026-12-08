package dev.roninlink.protocol

/**
 * Warm-up guide per engine start (agreed 2 Dec 2026). Targets are engine °C (5A18[8]-40), the same in every season;
 * only the time changes. Air = intake °C at key-on.
 *
 *  * Ride off when engine >= [READY_C] or after [idleSecondsFor] of steady idle.
 *  * Below 70 °C: gentle, < 4000 rpm. 70–80 °C: normal, no redline. >= 80 °C: fully warm.
 *
 * [feed] returns a [Change] when the stage moves on (cluster text + phone text), and [summary] gives the log line
 * (air, start °C, time to 40/70/80 °C, fast-idle rpm) used to tune the table with real winter data.
 */
class WarmUp {
    enum class Stage(val cluster: String, val phone: String) {
        WARMING("WARMING UP", "Warming up: let it idle, no revving."),
        EASY("EASY <4000", "Ready to ride. Gentle until 70 °C: under 4000 rpm, no hard throttle."),
        NORMAL("NO REDLINE", "Engine 70 °C: ride normally, no redline yet."),
        WARM("ENGINE WARM", "Engine fully warm."),
    }

    data class Change(val stage: Stage, val cluster: String, val phone: String)

    companion object {
        const val READY_C = 38
        const val EASY_END_C = 70
        const val WARM_C = 80
        /** 0.24.0: hot-engine alert and ENGINE HOT (one value for both; was 105 for the page only). */
        const val HOT_C = 110
        /** The alert comes back only after the engine cooled below this. */
        const val HOT_REARM_C = 100

        /** 0.24.0 (rider 8 Dec): spoken once per stage, from EASY on; the start (WARMING) is not spoken. */
        fun spoken(stage: Stage, warmAfterS: Long?): String? = when (stage) {
            Stage.WARMING -> null
            Stage.EASY -> "Ready to ride gently, under 4000 rpm."
            Stage.NORMAL -> "Engine 70 degrees. Ride normally, no redline yet."
            Stage.WARM -> "Engine warm" + (warmAfterS?.let { " after ${it / 60} minutes ${it % 60}" } ?: "") + "."
        }

        /** Steady idle that is enough to ride off gently, by air temperature at key-on. */
        fun idleSecondsFor(airC: Int?): Int = when {
            airC == null -> 60
            airC > 25 -> 40
            airC < 15 -> 105
            else -> 60
        }
    }

    var stage: Stage? = null; private set
    private var startAt = 0L
    private var airC: Int? = null
    private var startC: Int? = null
    private var idleSince = 0L
    private var fastIdleRpm = 0
    private val reachedAt = mutableMapOf<Int, Long>()
    private var running = false
    private var hot = false
    private var lastNow = 0L

    /** Seconds since this engine start while it runs; null on a hot start or with the engine off. */
    fun sinceStartS(): Long? = if (!running || hot || startAt == 0L) null else (lastNow - startAt) / 1000

    /** Time (same clock as [feed]) this start reached [WARM_C]; null if not yet or a hot start. */
    fun warmAtMs(): Long? = if (hot || startAt == 0L) null else reachedAt[WARM_C]

    /** Seconds this start took to reach [c] °C (40, 70, 80); null if not reached or a hot start. */
    fun secondsTo(c: Int): Long? = if (hot || startAt == 0L) null else reachedAt[c]?.let { (it - startAt) / 1000 }

    /** True between an engine start (rpm > 0) and the guide ending at [Stage.WARM] or the engine stopping. */
    val active get() = running && stage != null && stage != Stage.WARM

    /**
     * One reading. [intakeC] at key-on is taken as the air temperature. Returns a change of stage, if any.
     * A start at or above [WARM_C] is ignored (no guide when already warm).
     */
    fun feed(now: Long, rpm: Int, engineC: Int?, intakeC: Int?, speedKmh: Int): Change? {
        lastNow = now
        if (!running && rpm <= 0 && intakeC != null) airC = intakeC        // ignition on, engine off: air temp
        if (!running && rpm > 0) {
            running = true; startAt = now; startC = engineC; idleSince = now; fastIdleRpm = 0; reachedAt.clear()
            if (airC == null) airC = intakeC
            stage = null
            hot = engineC != null && engineC >= WARM_C
            if (hot) { stage = Stage.WARM; return null }
        }
        if (!running) return null
        if (rpm <= 0) { running = false; return null }
        if (engineC == null) return null
        for (c in listOf(40, EASY_END_C, WARM_C)) if (engineC >= c && c !in reachedAt) reachedAt[c] = now
        if (speedKmh == 0 && now - startAt <= 120_000) fastIdleRpm = maxOf(fastIdleRpm, rpm.coerceAtMost(2500))
        if (speedKmh > 0 || rpm > 2500) idleSince = now          // moving or revving: not a steady idle
        val idleOk = now - idleSince >= idleSecondsFor(airC) * 1000L
        val next = when {
            engineC >= WARM_C -> Stage.WARM
            engineC >= EASY_END_C -> Stage.NORMAL
            engineC >= READY_C || idleOk || (stage != null && stage != Stage.WARMING) -> Stage.EASY
            else -> Stage.WARMING
        }
        if (stage != null && next.ordinal <= stage!!.ordinal) return null
        stage = next
        return Change(next, next.cluster, next.phone)
    }

    /** "WARMUP air 24C start 31C to40 1m50s to70 6m10s to80 - fastIdle 1660" for the log; null before a start. */
    fun summary(now: Long): String? {
        if (startAt == 0L || hot) return null          // hot restart: nothing to learn (3 Dec log said "start 102C")
        fun at(c: Int) = reachedAt[c]?.let { t -> val s = (t - startAt) / 1000; "${s / 60}m${"%02d".format(s % 60)}s" } ?: "-"
        return "WARMUP air ${airC?.let { "${it}C" } ?: "?"} start ${startC?.let { "${it}C" } ?: "?"} " +
            "to40 ${at(40)} to70 ${at(EASY_END_C)} to80 ${at(WARM_C)} fastIdle ${if (fastIdleRpm > 0) fastIdleRpm else "?"} " +
            "after ${(now - startAt) / 1000}s"
    }
}
