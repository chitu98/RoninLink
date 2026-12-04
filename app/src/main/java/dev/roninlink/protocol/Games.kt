package dev.roninlink.protocol

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** One reading from the bike, about once per second. */
data class Sample(
    val atMs: Long, val speedKmh: Int, val rpm: Int, val throttle: Int, val gear: Int?, val odometerKm: Double?,
    /** Latest 5A18 fuel counter (microlitres, wrapping), if known. */
    val fuelCounter: Int? = null,
    /** Latest ride mode (5A11[17]) and air pressure (5A18[9..10]). */
    val rainMode: Boolean? = null,
    val baroHpa: Int? = null,
    /** The bike's distance-to-empty, km. */
    val dteKm: Int? = null,
    /** The bike's Trip B (0.1 km; wraps at 999.9 in the frame): ride distance in 0.1 km steps (odometer is whole km). */
    val tripBKm: Double? = null,
)

/**
 * Rev Match: the bike must be stopped. Each round shows a target RPM; hit it and hold it for two readings in a row
 * (about 1–2 s) within [TOLERANCE]. Score per round: up to 1000 for speed + up to 250 for accuracy.
 */
class RevMatch(
    private val rounds: Int = 5,
    private val targets: List<Int> = listOf(2500, 3000, 3500, 4000, 4500, 5000, 5500),
    private val random: java.util.Random = java.util.Random(),
) {
    companion object {
        const val TOLERANCE = 250
        const val ROUND_MS = 12_000L
        /** Revving allowed from this engine °C once the fast idle has dropped (rider: 50 °C felt too high, 2 Dec). */
        const val MIN_ENGINE_C = 40
        /** From here the fast idle no longer matters. */
        const val WARM_C = 50
        /** Idle at or below this = the ECU has ended its cold fast idle (~1700+ cold, ~1500 warm). */
        const val SETTLED_IDLE_RPM = 1600
        /** Targets above [GENTLE_MAX_RPM] only once the engine is above this. */
        const val HIGH_REV_C = 60
        const val GENTLE_MAX_RPM = 4000
    }

    enum class Phase { READY, PLAYING, ROUND_WON, ROUND_MISSED, BLOCKED, FINISHED }

    data class State(
        val phase: Phase = Phase.READY,
        val round: Int = 0,
        val target: Int = 0,
        val rpm: Int = 0,
        val total: Int = 0,
        val lastPoints: Int = 0,
        val message: String = "",       // what the cluster should show (11 characters max)
        val hint: String = "",          // longer text for the phone
    )

    var state = State(); private set
    private var roundStart = 0L
    private var inRange = 0
    private val errors = ArrayList<Int>()
    private var lastEngineC: Int? = null
    private var idleSettled = false

    fun start(now: Long): State {
        state = State(phase = Phase.PLAYING, round = 0)
        nextRound(now)
        return state
    }

    private fun nextRound(now: Long) {
        val warm = lastEngineC?.let { it > HIGH_REV_C } ?: true
        val pool = if (warm) targets else targets.filter { it <= GENTLE_MAX_RPM }.ifEmpty { targets }
        val t = pool[random.nextInt(pool.size)]
        state = state.copy(phase = Phase.PLAYING, round = state.round + 1, target = t, message = "REV $t", hint = "Rev to $t rpm and hold")
        roundStart = now; inRange = 0; errors.clear()
    }

    /** Feed one reading. [engineC] null = unknown. */
    fun feed(s: Sample, engineC: Int?): State {
        if (state.phase == Phase.FINISHED || state.phase == Phase.READY) return state
        if (s.speedKmh > 0) {
            state = state.copy(phase = Phase.FINISHED, message = "STOP BIKE", hint = "Game stopped: the bike is moving. Rev Match is for parked play only.")
            return state
        }
        if (engineC != null) lastEngineC = engineC
        if (s.rpm in 1..SETTLED_IDLE_RPM) idleSettled = true
        val block = when {
            s.rpm <= 0 -> "START ENGINE" to "Start the engine first: Rev Match needs it running."
            engineC != null && engineC < MIN_ENGINE_C -> "WARM UP" to "Engine is $engineC °C. Let it idle to $MIN_ENGINE_C °C before revving."
            engineC != null && engineC < WARM_C && !idleSettled -> "WARM UP" to "Engine is $engineC °C and the fast idle is still high. Wait until it drops to about 1500 rpm."
            else -> null
        }
        if (block != null) {
            state = state.copy(phase = Phase.BLOCKED, rpm = s.rpm, message = block.first, hint = block.second)
            roundStart = s.atMs
            return state
        }
        if (state.phase == Phase.BLOCKED && !warmFor(state.target)) {
            // first round was picked before the temperature was known: pick a gentle one
            state = state.copy(round = state.round - 1); nextRound(s.atMs)
        }
        if (state.phase == Phase.BLOCKED) {
            // engine is warm now: restart the same round's clock
            state = state.copy(phase = Phase.PLAYING); roundStart = s.atMs; inRange = 0; errors.clear()
        }

        val err = abs(s.rpm - state.target)
        if (err <= TOLERANCE) { inRange++; errors += err } else { inRange = 0; errors.clear() }

        val elapsed = s.atMs - roundStart
        if (inRange >= 2) {
            val speedPts = max(0, (1000 * (1 - elapsed.toDouble() / ROUND_MS)).roundToInt())
            val accPts = max(0, TOLERANCE - errors.average().roundToInt())
            val pts = speedPts + accPts
            state = state.copy(phase = Phase.ROUND_WON, rpm = s.rpm, total = state.total + pts, lastPoints = pts,
                message = "NICE +$pts", hint = "Round ${state.round}: $pts points")
            return state
        }
        if (elapsed >= ROUND_MS) {
            state = state.copy(phase = Phase.ROUND_MISSED, rpm = s.rpm, lastPoints = 0, message = "MISS", hint = "Round ${state.round}: missed")
            return state
        }
        val dir = if (s.rpm < state.target - TOLERANCE) "UP" else if (s.rpm > state.target + TOLERANCE) "DN" else "HOLD"
        state = state.copy(phase = Phase.PLAYING, rpm = s.rpm, message = "$dir ${state.target}", hint = "Target ${state.target}, now ${s.rpm}")
        return state
    }

    private fun warmFor(target: Int) = target <= GENTLE_MAX_RPM || (lastEngineC?.let { it > HIGH_REV_C } ?: true)

    /** After a won or missed round: next round, or finish. */
    fun advance(now: Long): State {
        if (state.phase != Phase.ROUND_WON && state.phase != Phase.ROUND_MISSED) return state
        if (state.round >= rounds) {
            state = state.copy(phase = Phase.FINISHED, message = "SCORE ${state.total}", hint = "Final score ${state.total}")
        } else nextRound(now)
        return state
    }
}

/** Result of one ride for Smooth Rider. */
data class RideSummary(
    val startMs: Long,
    val endMs: Long,
    val distanceKm: Double,
    val topSpeedKmh: Int,
    val avgMovingKmh: Int,
    val maxRpm: Int,
    val harshBrakes: Int,
    val harshAccels: Int,
    val throttleJerks: Int,
    val overRevSec: Int,
    val luggingSec: Int,
    val score: Int,
    /** Fuel used on the ride and the part burnt while stopped (ml). */
    val fuelMl: Double = 0.0,
    val idleMl: Double = 0.0,
    /** Gear and RPM use, ride modes and altitude; null for rides saved before 0.10. */
    val breakdown: Breakdown? = null,
    /** 15 s slices of the ride for the red/green strip (empty for rides saved before 0.14). */
    val timeline: List<Slice> = emptyList(),
    /** The bike's DTE at the start and end of the ride (for its accuracy), null if not read. */
    val dteStart: Int? = null,
    val dteEnd: Int? = null,
) {
    val minutes get() = ((endMs - startMs) / 60_000).toInt()
    /** Ride mileage, km per litre; null when too little fuel was measured. */
    val kmPerL: Double? get() = if (fuelMl >= 20 && distanceKm > 0.5) distanceKm / (fuelMl / 1000.0) else null
}

/**
 * One 15 s slice of a ride: average speed and rpm, the most used gear, the Smooth points lost in it (harsh brake 4,
 * hard acceleration 3, throttle jerk 0.5, over-rev 0.5/s, lugging 0.3/s) and the share of moving time in the
 * 2,500–4,500 rpm sweet spot.
 */
data class Slice(val speed: Int, val rpm: Int, val gear: Int, val points: Double, val sweetPct: Int) {
    enum class Grade { STOPPED, GOOD, OK, BAD }
    /** Red: points lost (harsh event, lugging, over-rev). Amber: mostly off the sweet spot. Green: smooth. */
    val grade: Grade get() = when {
        points >= 1.5 -> Grade.BAD
        speed < 3 -> Grade.STOPPED
        sweetPct < 50 -> Grade.OK
        else -> Grade.GOOD
    }
}

/** Builds [Slice]s while riding. */
class TimelineTracker(private val sliceMs: Long = 15_000) {
    private val out = mutableListOf<Slice>()
    private var startMs = -1L; private var startPoints = 0.0
    private var n = 0; private var speedSum = 0L; private var rpmSum = 0L
    private var moving = 0; private var sweet = 0
    private val gears = IntArray(8)

    fun feed(s: Sample, points: Double) {
        if (startMs < 0) { startMs = s.atMs; startPoints = points }
        if (s.atMs - startMs >= sliceMs) cut(points, s.atMs)
        n++; speedSum += s.speedKmh; rpmSum += s.rpm
        if (s.speedKmh > 0) { moving++; if (s.rpm in 2500..4500) sweet++ }
        s.gear?.takeIf { it in 0..7 }?.let { gears[it]++ }
    }

    private fun cut(points: Double, nowMs: Long) {
        if (n > 0) out += Slice(
            (speedSum / n).toInt(), (rpmSum / n).toInt(), gears.indices.maxByOrNull { gears[it] } ?: 0,
            (points - startPoints).coerceAtLeast(0.0), if (moving > 0) sweet * 100 / moving else 0,
        )
        startMs = nowMs; startPoints = points; n = 0; speedSum = 0; rpmSum = 0; moving = 0; sweet = 0; gears.fill(0)
    }

    fun result(points: Double): List<Slice> { cut(points, startMs); return out.toList() }
}

/** Where a ride's time went: gears, RPM bands, ride modes, altitude. */
data class Breakdown(
    /** Seconds in neutral (0) and gears 1..6, moving or not. */
    val gearSec: List<Int>,
    /** Seconds with the engine running in each RPM band of [RideBreakdown.RPM_BANDS]. */
    val rpmBandSec: List<Int>,
    val rainSec: Int,
    val urbanSec: Int,
    val rainKm: Double,
    /** Climb (sum of rises) and the altitude range, metres, from air pressure (1 hPa ≈ 8 m, so approximate). */
    val climbM: Int,
    val minAltM: Int?,
    val maxAltM: Int?,
)

/** Builds a [Breakdown] from readings about one second apart. */
class RideBreakdown {
    companion object {
        /** Upper limits of the RPM bands: <2000, 2000–3000, …, 6000+. */
        val RPM_BANDS = listOf(2000, 3000, 4000, 5000, 6000, Int.MAX_VALUE)
        val RPM_LABELS = listOf("<2k", "2–3k", "3–4k", "4–5k", "5–6k", "6k+")

        /** Standard atmosphere: altitude in metres for a pressure in hPa. */
        fun altitudeM(hpa: Double): Double = 44_330.0 * (1 - Math.pow(hpa / 1013.25, 0.1903))
    }

    private val gearMs = LongArray(7)
    private val rpmMs = LongArray(RPM_BANDS.size)
    private var rainMs = 0L; private var urbanMs = 0L; private var rainKm = 0.0
    private var altEma: Double? = null
    private var altRef: Double? = null
    private var climb = 0.0
    private var minAlt: Double? = null; private var maxAlt: Double? = null
    private var prev: Sample? = null

    fun feed(s: Sample) {
        val p = prev
        prev = s
        s.baroHpa?.takeIf { it in 500..1100 }?.let { hpa ->
            val alt = altitudeM(hpa.toDouble())
            val ema = altEma?.let { it + 0.1 * (alt - it) } ?: alt
            altEma = ema
            minAlt = minOf(minAlt ?: ema, ema); maxAlt = maxOf(maxAlt ?: ema, ema)
            val ref = altRef ?: ema
            // count rises of at least 8 m (one hPa step) as climb; reset the reference on descents
            if (ema - ref >= 8) { climb += ema - ref; altRef = ema } else if (ema < ref) altRef = ema else if (altRef == null) altRef = ema
        }
        if (p == null) return
        val dt = (s.atMs - p.atMs).coerceIn(0, 3_000)
        s.gear?.takeIf { it in 0..6 }?.let { gearMs[it] += dt }
        if (s.rpm > 0) rpmMs[RPM_BANDS.indexOfFirst { s.rpm < it }.coerceAtLeast(0)] += dt
        when (s.rainMode) {
            true -> { rainMs += dt; rainKm += s.speedKmh * dt / 3_600_000.0 }
            false -> urbanMs += dt
            null -> {}
        }
    }

    fun result() = Breakdown(
        gearMs.map { (it / 1000).toInt() }, rpmMs.map { (it / 1000).toInt() },
        (rainMs / 1000).toInt(), (urbanMs / 1000).toInt(), (rainKm * 10).roundToInt() / 10.0,
        climb.roundToInt(), minAlt?.roundToInt(), maxAlt?.roundToInt(),
    )
}

/**
 * Smooth Rider: scores a ride 0–100.
 *
 * The bike sends about one reading a second, but they reach the phone in bursts, so changes are measured over a
 * window of at least [WINDOW_MS] against the reading closest to that far back, not between neighbours.
 * Events (each counted at most once per [COOLDOWN_MS]):
 *   harsh brake  speed falls 7 km/h per second or faster (about 0.2 g)      4 points
 *   harsh accel  speed rises 6 km/h per second or faster                    3 points
 *   throttle jerk throttle moves 45 or more within 1.5 s                    0.5 points
 * Over-rev (6500+ rpm) 0.5 points per second, lugging (gear 3+, under 2200 rpm, throttle over 30) 0.3 per second.
 * Score = 100 - 5 x points per km (at least 2 km counted).
 * Calibrated on the 1 Dec 2026 Bangalore ride: 2 harsh moments in 8 km.
 */
class SmoothScore {
    companion object {
        /** No ride km/l before this many km. */
        const val MIN_KMPL_KM = 3.0
        const val BRAKE_KMH_PER_S = 7.0
        const val ACCEL_KMH_PER_S = 6.0
        const val JERK = 45
        const val OVER_REV = 6500
        const val LUG_RPM = 2200
        const val WINDOW_MS = 2_000L
        const val COOLDOWN_MS = 5_000L
        const val RIDE_END_STOP_MS = 180_000L

        fun score(points: Double, km: Double) = (100 - 5 * points / max(km, 2.0)).roundToInt().coerceIn(0, 100)
    }

    private val recent = ArrayDeque<Sample>()          // last ~10 s
    private var prev: Sample? = null
    private var startMs = 0L
    private var lastMovingMs = 0L
    private var startOdo: Double? = null
    private var lastOdo: Double? = null
    private var top = 0; private var maxRpm = 0
    private var brakes = 0; private var accels = 0; private var jerks = 0
    private var lastBrakeAt = Long.MIN_VALUE / 2; private var lastAccelAt = Long.MIN_VALUE / 2; private var lastJerkAt = Long.MIN_VALUE / 2
    private var overRevMs = 0L; private var lugMs = 0L
    private var movingMs = 0L; private var movingDistKmFromSpeed = 0.0
    private var lastCounter: Int? = null
    private var fuelUl = 0.0; private var idleUl = 0.0
    private val fuelWindow = ArrayDeque<Triple<Long, Double, Double>>()   // (time, km from speed, fuel µl) for instant km/l
    var active = false; private set
    private var breakdown = RideBreakdown()
    private var timeline = TimelineTracker()
    private var dteStart: Int? = null; private var dteEnd: Int? = null

    /** Feed a reading. Returns a finished ride when the bike has been stopped for 3 minutes. */
    fun feed(s: Sample): RideSummary? {
        val p = prev
        prev = s
        if (!active) {
            if (s.speedKmh >= 5) {
                active = true; startMs = s.atMs; lastMovingMs = s.atMs; startOdo = s.odometerKm
                recent.clear(); recent.addLast(s)
            }
            return null
        }
        lastOdo = s.odometerKm ?: lastOdo
        s.tripBKm?.let { b ->
            lastTripB?.let { a ->
                var d = b - a
                if (d < -0.05 && a >= 990.0 && b < 10.0) d += 1000.0     // frame wrap
                if (d in 0.0..5.0) tripKm += d                             // a drop = trip reset: skip it
            }
            lastTripB = b
        }
        s.dteKm?.takeIf { it > 0 }?.let { if (dteStart == null) dteStart = it; dteEnd = it }
        breakdown.feed(s)
        top = max(top, s.speedKmh); maxRpm = max(maxRpm, s.rpm)
        if (s.speedKmh > 0) lastMovingMs = s.atMs

        // speed and throttle changes over a real time window
        while (recent.isNotEmpty() && s.atMs - recent.first().atMs > 10_000) recent.removeFirst()
        val base = recent.lastOrNull { s.atMs - it.atMs >= WINDOW_MS }
        if (base != null) {
            val secs = (s.atMs - base.atMs) / 1000.0
            val rate = (s.speedKmh - base.speedKmh) / secs
            if (rate <= -BRAKE_KMH_PER_S && s.atMs - lastBrakeAt >= COOLDOWN_MS) { brakes++; lastBrakeAt = s.atMs }
            if (rate >= ACCEL_KMH_PER_S && s.atMs - lastAccelAt >= COOLDOWN_MS) { accels++; lastAccelAt = s.atMs }
        }
        val near = recent.lastOrNull { s.atMs - it.atMs in 500..1_500 }
        if (near != null && abs(s.throttle - near.throttle) >= JERK && s.atMs - lastJerkAt >= COOLDOWN_MS) {
            jerks++; lastJerkAt = s.atMs
        }
        recent.addLast(s)

        // fuel: add what the counter moved since the last reading (16-bit, wraps)
        s.fuelCounter?.let { c ->
            lastCounter?.let { prevC ->
                val d = (c - prevC) and 0xFFFF
                if (d in 1 until 5_000) { fuelUl += d; if (s.speedKmh == 0) idleUl += d }
            }
            lastCounter = c
        }

        if (p != null) {
            val dt = (s.atMs - p.atMs).coerceIn(0, 3_000)
            if (s.rpm >= OVER_REV) overRevMs += dt
            if ((s.gear ?: 0) >= 3 && s.rpm in 1..LUG_RPM && s.throttle > 30) lugMs += dt
            if (s.speedKmh > 0) { movingMs += dt; movingDistKmFromSpeed += s.speedKmh * dt / 3_600_000.0 }
        }
        timeline.feed(s, points())
        fuelWindow.addLast(Triple(s.atMs, movingDistKmFromSpeed, fuelUl))
        while (fuelWindow.size > 2 && s.atMs - fuelWindow.first().first > 30_000) fuelWindow.removeFirst()
        return if (s.atMs - lastMovingMs >= RIDE_END_STOP_MS) finish(lastMovingMs) else null
    }

    private fun points() = brakes * 4.0 + accels * 3.0 + jerks * 0.5 + overRevMs / 1000.0 * 0.5 + lugMs / 1000.0 * 0.3

    private var tripKm = 0.0
    private var lastTripB: Double? = null

    /** Ride km: Trip B steps (0.1 km), else the odometer (whole km), else from speed. */
    private fun km(): Double {
        if (tripKm > 0.05) return tripKm
        val odoKm = if (startOdo != null && lastOdo != null) lastOdo!! - startOdo!! else 0.0
        return if (odoKm > 0.05) odoKm else movingDistKmFromSpeed
    }

    /** End the ride now (link lost / ignition off). Null if no ride was going. */
    fun finish(endMs: Long = prev?.atMs ?: 0L): RideSummary? {
        if (!active) return null
        val km = km()
        val avg = if (movingMs > 0) (movingDistKmFromSpeed / (movingMs / 3_600_000.0)).roundToInt() else 0
        val r = RideSummary(startMs, endMs, (km * 10).roundToInt() / 10.0, top, avg, maxRpm, brakes, accels, jerks,
            (overRevMs / 1000).toInt(), (lugMs / 1000).toInt(), score(points(), km), fuelUl / 1000.0, idleUl / 1000.0, breakdown.result(),
            timeline.result(points()), dteStart, dteEnd)
        reset()
        return r
    }

    /** Fuel so far this ride: (ml used, ml while stopped, km/l for the ride or null, km/l over the last ~30 s or null). */
    fun liveFuel(): LiveFuel? {
        if (!active) return null
        val km = km()
        // the first km swing a lot (35 -> 45 km/l on 3 Dec): no ride km/l before MIN_KMPL_KM
        val rideKmL = if (fuelUl >= 20_000 && km >= MIN_KMPL_KM) km / (fuelUl / 1e6) else null
        val a = fuelWindow.firstOrNull(); val b = fuelWindow.lastOrNull()
        val instant = if (a != null && b != null && b.third - a.third > 300 && b.second - a.second > 0.05)
            (b.second - a.second) / ((b.third - a.third) / 1e6) else null
        return LiveFuel(fuelUl / 1000.0, idleUl / 1000.0, rideKmL, instant?.coerceAtMost(99.9), km())
    }

    data class LiveFuel(val usedMl: Double, val idleMl: Double, val rideKmPerL: Double?, val instantKmPerL: Double?, val km: Double = 0.0)

    /** Live score so far (for the phone screen). */
    fun liveScore(): Int? = if (!active) null else score(points(), km())
    /** (harsh brakes, harsh accelerations, throttle jerks) so far this ride; null when no ride runs. */
    fun liveCounts(): Triple<Int, Int, Int>? = if (!active) null else Triple(brakes, accels, jerks)

    private fun reset() {
        active = false; prev = null; startOdo = null; lastOdo = null; recent.clear()
        top = 0; maxRpm = 0; brakes = 0; accels = 0; jerks = 0; overRevMs = 0; lugMs = 0; movingMs = 0; movingDistKmFromSpeed = 0.0
        lastBrakeAt = Long.MIN_VALUE / 2; lastAccelAt = Long.MIN_VALUE / 2; lastJerkAt = Long.MIN_VALUE / 2
        lastCounter = null; fuelUl = 0.0; idleUl = 0.0; fuelWindow.clear()
        tripKm = 0.0; lastTripB = null
        breakdown = RideBreakdown()
        timeline = TimelineTracker(); dteStart = null; dteEnd = null
    }
}
