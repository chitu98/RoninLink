package dev.roninlink.protocol

/**
 * Settings that can change without a new APK: the app downloads them (config.json on the repo's "remote" branch)
 * and falls back to these defaults. Kept here, free of Android, so the logic using them is unit-tested.
 */
data class RemoteConfig(
    /** Switch the text line from the road you are on to the road you turn onto at this distance or time. */
    val switchDistanceM: Int = 400,
    val switchSeconds: Int = 30,
    /** Under this distance the next road is held still (no scrolling). */
    val holdBelowM: Int = 100,
    val scrollStepMs: Long = 700,
    val scrollPauseMs: Long = 2000,
    /** How long each i-button menu item stays on the text line (2 s was too fast to react, rider 1 Dec). */
    val menuItemMs: Long = 4000,
    /** A long press that arrives this soon after the item changed picks the item before it (the bike reports the
     *  press ~1-2 s after the rider starts holding; rider got DAD while holding on MAA, 2 Dec 2026). */
    val menuPickGraceMs: Long = 2000,
    /** Wait up to this long for the bike to release the press (its "listening" screen) before the menu starts. */
    val menuReleaseWaitMs: Long = 8000,
    /** The menu resends the item this often (fewer writes may mean fewer 3–6 s gaps in the bike's frames). */
    val menuResendMs: Long = 1000,
    /** i-button answer variant A/B/C ([IButtonAnswer]), switched between rides to find a shorter bike hold (0.22.6). */
    val iAnswer: String = "A",
    /** MODE gestures: a gesture ends after the button is quiet this long (double press window). */
    val modeIdleMs: Long = 1200,
    /** MODE held (5A10[11] = 3) this long = long hold (back). Only works if the bike keeps reporting the hold. */
    val modeLongMs: Long = 2600,
    /** i-menu item key (IAction name, "PLACE", "FAV") -> arrow-area picture shown while it is on the text line and no
     *  navigation runs. The Ronin has no home/phone/music pictures: 08 flag, 07 ahead, 28 no entry, 51 fuel. */
    val menuIcons: Map<String, Int> = mapOf("PLACE" to 0x08, "HOME" to 0x08, "NAV_INFO" to 0x07, "STOP_NAV" to 0x28,
        "FUEL" to 0x51, "SHARE_ETA" to 0x08, "MARK" to 0x08),
    /** Resend a still text this often (the cluster clears it otherwise; also serves as the keep-alive). */
    val textRefreshMs: Long = 3000,
    /** "clamp100": 1–99 m is sent as 100 m (the Ronin shows only the last digit below 100). "exact": as is. */
    val shortDistanceMode: String = "clamp100",
    /** Text-line turn arrows ("<<<< 80M" / ">>>> 80M") replace the road name from this distance; 0 = off. */
    val textArrowBelowM: Int = 100,
    /** Under [textArrowBelowM] the line alternates arrows and the street name, each for this long. */
    val arrowFlashMs: Long = 1500,
    /** Stopped this long (engine running) before the text line shows ride km/l, km and range; 0 = off. */
    val stopStatsAfterMs: Long = 5000,
    /** Side-icon hints start this far before a turn. */
    val hintWindowM: Int = 400,
    /** Maps icon fingerprint -> Maneuver name; wins over the text when it matches. */
    val iconManeuvers: Map<String, String> = emptyMap(),
    /** Maneuver name -> arrow code, on top of [TurnCodes.base]. */
    val codeOverrides: Map<String, Int> = emptyMap(),
    val coach: Coach.Config = Coach.Config(),
)

/** What the text line shows during navigation. */
object Guidance {
    enum class Mode(val label: String) { CURRENT_THEN_NEXT("Road you're on, then the next road"), NEXT_ONLY("Next road only") }

    data class Line(val text: String, val scroll: Boolean)

    /** Name for the step: its road, or a word for steps without one (U-TURN, FLYOVER, ROUNDABOUT, …). */
    fun nextName(n: NavState): String = when {
        n.street.isNotBlank() -> StreetText.full(n.street)
        n.maneuver == Maneuver.ARRIVE -> "ARRIVING"
        else -> n.maneuver.noStreet ?: ""
    }

    /**
     * [current] = road you are on (from [RoadTracker]). Far from the turn: the current road; within
     * [RemoteConfig.switchDistanceM] or [RemoteConfig.switchSeconds] at [speedKmh]: the next one, held still under
     * [RemoteConfig.holdBelowM]. Long names scroll. Null = nothing to show.
     */
    fun line(mode: Mode, current: String?, n: NavState, speedKmh: Int?, cfg: RemoteConfig = RemoteConfig(), nowMs: Long = 0, stepAgeMs: Long = 0): Line? {
        val next = nextName(n)
        // flyover / underpass / service road: the word stays on the line near the fork, no arrows, no flashing
        structureLine(n, maxOf(cfg.switchDistanceM, cfg.textArrowBelowM))?.let { return Line(it, false) }
        // 0.22.4: a step without a distance shows "< NOW" only briefly (6 Dec: "> NOW" flashed for 50 s at the start)
        turnArrows(n, cfg.textArrowBelowM)?.takeIf { n.distanceM != null || stepAgeMs <= NOW_MAX_MS }?.let { a ->
            // near the turn: arrows, flashing with the street name so you know which street it is (rider 2 Dec 2026)
            val streetTurn = n.street.isNotBlank() && cfg.arrowFlashMs > 0 && (nowMs / cfg.arrowFlashMs) % 2 == 1L
            return Line(if (streetTurn) StreetText.short(next) else a, false)
        }
        val d = n.distanceM
        val secondsAway = if (d != null && speedKmh != null && speedKmh > 5) d / (speedKmh / 3.6) else Double.MAX_VALUE
        val near = d == null || d <= cfg.switchDistanceM || secondsAway <= cfg.switchSeconds
        val cur = current?.let { StreetText.full(it) }.orEmpty()
        val showNext = mode == Mode.NEXT_ONLY || near || cur.isBlank() || n.maneuver == Maneuver.ARRIVE
        val text = (if (showNext) next else cur).ifBlank { if (showNext) cur else next }
        if (text.isBlank()) return null
        val hold = showNext && (d == null || d <= cfg.holdBelowM)
        return if (hold || text.length <= StreetText.WIDTH) Line(StreetText.short(text), false) else Line(text, true)
    }
}

/** "< FLYOVER" / "FLYOVER >" / "FLYOVER" from [withinM] metres (or when Maps shows no distance) until the step ends. */
fun structureLine(n: NavState, withinM: Int): String? {
    val word = n.structure ?: return null
    val d = n.distanceM
    if (d != null && d > withinM) return null
    return when (n.maneuver.side) { Side.LEFT -> "< $word"; Side.RIGHT -> "$word >"; else -> word }
}

/**
 * Turn arrows for the text line, shown with the side icons (rider 2 Dec 2026: try both, keep the better one).
 * Fewer arrows as the turn gets closer: 5 at the window's start, one less per fifth of it, 1 at the turn. Left "<<<<< 90M", right
 * ">>> 50M", "< NOW" once Maps drops the number. Null when off, far away or no side.
 */
/** A step Maps shows without a distance counts as "turn now" for this long, then it is just the next road. */
const val NOW_MAX_MS = 8_000L

fun turnArrows(n: NavState, belowM: Int): String? {
    if (belowM <= 0 || n.maneuver == Maneuver.ARRIVE) return null
    val side = n.maneuver.side
    if (side == Side.NONE) return null
    val d = n.distanceM
    if (d != null && d > belowM) return null
    val step = (belowM / 5).coerceAtLeast(1)   // 5 arrows over the window: 20 m each at 100 m, 40 m at 200 m
    val count = if (d == null) 1 else ((d + step - 1) / step).coerceIn(1, 5)
    val c = (if (side == Side.LEFT) "<" else ">").repeat(count)
    return if (d == null) "$c NOW" else "$c ${d}M"
}

/**
 * Remembers the road you are on. Maps' notification only describes the next step, so when a step changes, the
 * previous step's road ("Turn left onto Victoria Rd") becomes the current one. "Head east on X" names it directly.
 */
class RoadTracker {
    var current: String? = null
        private set
    private var lastKey: String? = null
    private var lastStreet: String = ""
    private var stepAt = 0L

    /** How long the current step has been shown (0 when unknown). */
    fun stepAgeMs(nowMs: Long): Long = if (stepAt == 0L) 0 else nowMs - stepAt

    fun update(n: NavState?, nowMs: Long = 0) {
        if (n == null) { current = null; lastKey = null; lastStreet = ""; stepAt = 0L; return }
        if (Regex("""^head\s+\w+\s+on\s""", RegexOption.IGNORE_CASE).containsMatchIn(n.raw)) current = n.street.ifBlank { current }
        val key = "${n.maneuver}|${n.street}"
        if (lastKey != null && key != lastKey && lastStreet.isNotBlank()) current = lastStreet
        if (key != lastKey) stepAt = nowMs
        lastKey = key
        lastStreet = n.street
    }
}

/**
 * Turn hints on the cluster's signal (left) and battery (right) icons. Empty unless a turn is coming:
 * the turn's side counts down 4 bars at [RemoteConfig.hintWindowM] to 1 at 100 m, then blinks once a second under
 * 50 m. Lane moves (keep, exit, fork) blink slowly on their side from the moment Maps announces them.
 * Returns (signal, battery) bars, or null when not navigating (phone values apply).
 */
object TurnHints {
    fun icons(n: NavState?, nowMs: Long, windowM: Int = 400): Pair<Int, Int>? {
        if (n == null) return null
        val side = n.maneuver.side
        if (side == Side.NONE) return 0 to 0
        val d = n.distanceM ?: 0
        val v = when {
            d > windowM -> if (n.maneuver.lane && (nowMs / 2000) % 2 == 0L) 4 else 0
            d <= 50 -> if ((nowMs / 1000) % 2 == 0L) 4 else 0
            else -> ((d + 99) / 100).coerceIn(1, 4)
        }
        return if (side == Side.LEFT) v to 0 else 0 to v
    }
}

/**
 * Coach mode (no navigation): the arrow area becomes a riding coach. Hints change at most every [Config.holdMs]
 * (an "ease off" shows at once). Points: metres ridden in the sweet spot, with the longest streak.
 * Starting values from the Ronin's torque peak (~3,750 rpm) and the 1 Dec city ride (rpm p90 3,800, throttle 0–91).
 */
class Coach(private val cfg: Config = Config()) {
    data class Config(
        val sweetLow: Int = 2500, val sweetHigh: Int = 4500,
        val upRpm: Int = 4800, val upMaxThrottle: Int = 35,
        val downRpm: Int = 2200, val downMinThrottle: Int = 30,
        val easeJump: Int = 45, val holdMs: Long = 3000,
    )

    enum class Kind(val code: Int, val label: String) {
        NONE(TurnCodes.BLANK, "–"), SHIFT_UP(0x07, "Shift up"), SHIFT_DOWN(0x36, "Shift down"),
        SWEET(0x08, "Sweet spot"), EASE(0x28, "Ease off"),
    }

    var shown = Kind.NONE
        private set
    private var shownAt = Long.MIN_VALUE / 4
    private var last: Sample? = null
    var sweetMeters = 0.0
        private set
    var meters = 0.0
        private set
    private var streak = 0.0
    var bestStreakMeters = 0.0
        private set

    fun feed(s: Sample): Kind {
        val prev = last
        last = s
        val gear = s.gear ?: 0
        val want = when {
            s.speedKmh < 5 || gear == 0 -> Kind.NONE
            prev != null && s.atMs - prev.atMs <= 1500 && s.throttle - prev.throttle >= cfg.easeJump -> Kind.EASE
            s.rpm > cfg.upRpm && s.throttle < cfg.upMaxThrottle && gear in 1..4 -> Kind.SHIFT_UP
            s.rpm < cfg.downRpm && gear >= 3 && s.throttle > cfg.downMinThrottle -> Kind.SHIFT_DOWN
            s.rpm in cfg.sweetLow..cfg.sweetHigh -> Kind.SWEET
            else -> Kind.NONE
        }
        val dm = if (prev?.odometerKm != null && s.odometerKm != null) ((s.odometerKm - prev.odometerKm) * 1000).coerceIn(0.0, 200.0) else 0.0
        meters += dm
        if (want == Kind.SWEET) { sweetMeters += dm; streak += dm; if (streak > bestStreakMeters) bestStreakMeters = streak } else streak = 0.0
        if (want != shown && (s.atMs - shownAt >= cfg.holdMs || want == Kind.EASE)) { shown = want; shownAt = s.atMs }
        return shown
    }

    /** Share of distance in the sweet spot, 0–100. */
    fun score(): Int = if (meters < 1) 0 else (sweetMeters * 100 / meters).toInt()
}
