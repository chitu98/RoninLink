package dev.roninlink.protocol

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** One reading from the bike, about once per second. */
data class Sample(val atMs: Long, val speedKmh: Int, val rpm: Int, val throttle: Int, val gear: Int?, val odometerKm: Double?)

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
        const val MIN_ENGINE_C = 50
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

    fun start(now: Long): State {
        state = State(phase = Phase.PLAYING, round = 0)
        nextRound(now)
        return state
    }

    private fun nextRound(now: Long) {
        val t = targets[random.nextInt(targets.size)]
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
        if (engineC != null && engineC < MIN_ENGINE_C) {
            state = state.copy(phase = Phase.BLOCKED, rpm = s.rpm, message = "WARM UP", hint = "Engine is ${engineC} °C. Let it warm to $MIN_ENGINE_C °C before revving.")
            roundStart = s.atMs
            return state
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
) {
    val minutes get() = ((endMs - startMs) / 60_000).toInt()
}

/**
 * Smooth Rider: scores a ride 0–100 from readings about one second apart.
 * Penalty points: harsh brake (speed drop >= 10 km/h in a reading) 4, harsh acceleration (>= 8 km/h) 3,
 * throttle jerk (change >= 35) 1, over-rev (>= 6500 rpm) 0.5 per second, lugging (gear 3+, < 2200 rpm,
 * throttle > 30) 0.3 per second. Score = 100 - 10 x points per km (at least 2 km counted).
 */
class SmoothScore {
    companion object {
        const val HARSH_BRAKE = 10
        const val HARSH_ACCEL = 8
        const val JERK = 35
        const val OVER_REV = 6500
        const val LUG_RPM = 2200
        const val RIDE_END_STOP_MS = 180_000L
    }

    private var prev: Sample? = null
    private var startMs = 0L
    private var lastMovingMs = 0L
    private var startOdo: Double? = null
    private var lastOdo: Double? = null
    private var top = 0; private var maxRpm = 0
    private var brakes = 0; private var accels = 0; private var jerks = 0
    private var overRevMs = 0L; private var lugMs = 0L
    private var movingMs = 0L; private var movingDistKmFromSpeed = 0.0
    var active = false; private set

    /** Feed a reading. Returns a finished ride when the bike has been stopped for 3 minutes. */
    fun feed(s: Sample): RideSummary? {
        val p = prev
        prev = s
        if (!active) {
            if (s.speedKmh >= 5) {
                active = true; startMs = s.atMs; lastMovingMs = s.atMs; startOdo = s.odometerKm
            }
            return null
        }
        lastOdo = s.odometerKm ?: lastOdo
        top = max(top, s.speedKmh); maxRpm = max(maxRpm, s.rpm)
        if (s.speedKmh > 0) lastMovingMs = s.atMs
        if (p != null) {
            val dt = (s.atMs - p.atMs).coerceIn(0, 5_000)
            if (dt in 300..3_000) {
                val dv = s.speedKmh - p.speedKmh
                if (dv <= -HARSH_BRAKE) brakes++
                if (dv >= HARSH_ACCEL) accels++
                if (abs(s.throttle - p.throttle) >= JERK) jerks++
            }
            if (s.rpm >= OVER_REV) overRevMs += dt
            if ((s.gear ?: 0) >= 3 && s.rpm in 1..LUG_RPM && s.throttle > 30) lugMs += dt
            if (s.speedKmh > 0) { movingMs += dt; movingDistKmFromSpeed += s.speedKmh * dt / 3_600_000.0 }
        }
        return if (s.atMs - lastMovingMs >= RIDE_END_STOP_MS) finish(lastMovingMs) else null
    }

    /** End the ride now (link lost / ignition off). Null if no ride was going. */
    fun finish(endMs: Long = prev?.atMs ?: 0L): RideSummary? {
        if (!active) return null
        val odoKm = if (startOdo != null && lastOdo != null) lastOdo!! - startOdo!! else 0.0
        val km = if (odoKm > 0.05) odoKm else movingDistKmFromSpeed
        val points = brakes * 4.0 + accels * 3.0 + jerks * 1.0 + overRevMs / 1000.0 * 0.5 + lugMs / 1000.0 * 0.3
        val score = (100 - 10 * points / max(km, 2.0)).roundToInt().coerceIn(0, 100)
        val avg = if (movingMs > 0) (movingDistKmFromSpeed / (movingMs / 3_600_000.0)).roundToInt() else 0
        val r = RideSummary(startMs, endMs, (km * 10).roundToInt() / 10.0, top, avg, maxRpm, brakes, accels, jerks,
            (overRevMs / 1000).toInt(), (lugMs / 1000).toInt(), score)
        reset()
        return r
    }

    /** Live score so far (for the phone screen). */
    fun liveScore(): Int? {
        if (!active) return null
        val km = if (startOdo != null && lastOdo != null && lastOdo!! - startOdo!! > 0.05) lastOdo!! - startOdo!! else movingDistKmFromSpeed
        val points = brakes * 4.0 + accels * 3.0 + jerks * 1.0 + overRevMs / 1000.0 * 0.5 + lugMs / 1000.0 * 0.3
        return (100 - 10 * points / max(km, 2.0)).roundToInt().coerceIn(0, 100)
    }

    private fun reset() {
        active = false; prev = null; startOdo = null; lastOdo = null
        top = 0; maxRpm = 0; brakes = 0; accels = 0; jerks = 0; overRevMs = 0; lugMs = 0; movingMs = 0; movingDistKmFromSpeed = 0.0
    }
}
