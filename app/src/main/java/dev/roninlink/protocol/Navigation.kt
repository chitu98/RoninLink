package dev.roninlink.protocol

import java.util.Calendar
import kotlin.math.roundToInt

enum class Side { LEFT, RIGHT, NONE }

enum class Maneuver(val label: String, val side: Side, val lane: Boolean = false, val noStreet: String? = null) {
    STRAIGHT("Straight", Side.NONE),
    LEFT("Turn left", Side.LEFT),
    RIGHT("Turn right", Side.RIGHT),
    SLIGHT_LEFT("Slight left", Side.LEFT),
    SLIGHT_RIGHT("Slight right", Side.RIGHT),
    SHARP_LEFT("Sharp left", Side.LEFT),
    SHARP_RIGHT("Sharp right", Side.RIGHT),
    KEEP_LEFT("Keep left", Side.LEFT, lane = true),
    KEEP_RIGHT("Keep right", Side.RIGHT, lane = true),
    EXIT_LEFT("Exit left", Side.LEFT, lane = true, noStreet = "EXIT"),
    EXIT_RIGHT("Exit right", Side.RIGHT, lane = true, noStreet = "EXIT"),
    FORK_LEFT("Fork left", Side.LEFT, lane = true),
    FORK_RIGHT("Fork right", Side.RIGHT, lane = true),
    MERGE("Merge", Side.NONE, noStreet = "MERGE"),
    /** India drives on the left, so a U-turn swings right. */
    UTURN("U-turn", Side.RIGHT, noStreet = "U-TURN"),
    UTURN_LEFT("U-turn (left)", Side.LEFT, noStreet = "U-TURN"),
    FERRY("Ferry", Side.NONE, noStreet = "FERRY"),
    ROUNDABOUT("Roundabout", Side.NONE, noStreet = "ROUNDABOUT"),
    RB_STRAIGHT("Roundabout: straight", Side.NONE, noStreet = "ROUNDABOUT"),
    RB_SLIGHT_LEFT("Roundabout: slight left", Side.LEFT, noStreet = "ROUNDABOUT"),
    RB_LEFT("Roundabout: left", Side.LEFT, noStreet = "ROUNDABOUT"),
    RB_SHARP_LEFT("Roundabout: sharp left", Side.LEFT, noStreet = "ROUNDABOUT"),
    RB_SLIGHT_RIGHT("Roundabout: slight right", Side.RIGHT, noStreet = "ROUNDABOUT"),
    RB_RIGHT("Roundabout: right", Side.RIGHT, noStreet = "ROUNDABOUT"),
    RB_SHARP_RIGHT("Roundabout: sharp right", Side.RIGHT, noStreet = "ROUNDABOUT"),
    RB_UTURN("Roundabout: U-turn", Side.RIGHT, noStreet = "U-TURN"),
    ARRIVE("Arrived", Side.NONE),
}

/**
 * Turn-arrow codes for byte [9] of the 5A 4E frame, mapped on the rider's Ronin with the Lab sweep videos
 * (1 Dec 2026, codes 0x00–0x73; 0x59 and up repeat 0x58's picture, many codes in between are blank).
 * Overrides from the remote config are applied on top (see [overrides]).
 */
object TurnCodes {
    val base: Map<Maneuver, Int> = mapOf(
        Maneuver.LEFT to 0x00, Maneuver.SHARP_LEFT to 0x01, Maneuver.SLIGHT_LEFT to 0x02,
        Maneuver.RIGHT to 0x03, Maneuver.SHARP_RIGHT to 0x04, Maneuver.SLIGHT_RIGHT to 0x05,
        Maneuver.UTURN_LEFT to 0x06, Maneuver.STRAIGHT to 0x07, Maneuver.ARRIVE to 0x08,
        Maneuver.EXIT_RIGHT to 0x09, Maneuver.EXIT_LEFT to 0x0A,
        Maneuver.FORK_LEFT to 0x0F, Maneuver.FORK_RIGHT to 0x10,
        Maneuver.KEEP_LEFT to 0x13, Maneuver.KEEP_RIGHT to 0x14,
        Maneuver.UTURN to 0x18,
        Maneuver.FERRY to 0x24, Maneuver.MERGE to 0x4D,
        // 0x25 is an arch (tunnel?), not a circle (full sweep 1 Dec): a plain roundabout uses "straight through"
        Maneuver.ROUNDABOUT to 0x32,
        // roundabout exits by direction (8 spokes)
        Maneuver.RB_STRAIGHT to 0x32, Maneuver.RB_SLIGHT_RIGHT to 0x33, Maneuver.RB_RIGHT to 0x34,
        Maneuver.RB_SHARP_RIGHT to 0x35, Maneuver.RB_UTURN to 0x36, Maneuver.RB_SHARP_LEFT to 0x37,
        Maneuver.RB_LEFT to 0x38, Maneuver.RB_SLIGHT_LEFT to 0x39,
    )

    /** Blank picture (used by Coach mode to clear the arrow). */
    const val BLANK = 0x1A

    @Volatile var overrides: Map<Maneuver, Int> = emptyMap()

    fun of(m: Maneuver): Int = overrides[m] ?: base[m] ?: 0x07
}

data class NavState(
    val maneuver: Maneuver,
    val distanceM: Int?,       // null = Maps did not show one (turn is now / imminent)
    val etaMin: Int?,          // minutes to arrival
    val street: String,        // the road this step leads onto ("" = none)
    val raw: String,
    /** Metres left to the destination (Android 16 progress fields), null = unknown. */
    val remainingM: Int? = null,
    /** FLYOVER / UNDERPASS / SVC ROAD / ELEVATED / TUNNEL when the instruction is about taking one, else null. */
    val structure: String? = null,
) {
    /** Stage byte: 1 turn ahead, 3 left turn close, 4 right turn close, 5 straight, 8 arrived. */
    fun stage(closeM: Int = 60): Int {
        if (maneuver == Maneuver.ARRIVE) return 8
        if (maneuver == Maneuver.STRAIGHT) return 5
        val close = distanceM == null || distanceM <= closeM
        if (!close) return 1
        return if (isLeft()) 3 else 4
    }

    fun isLeft() = maneuver.side == Side.LEFT

    /**
     * Distance as the cluster gets it. Maps already rounds (0.1 km above 1 km, 50 m to 300 m, 10 m below).
     * Below 100 m the Ronin shows only the last digit ("0Xm"), so by default 1–99 m is sent as 100 m
     * ([shortMode] "clamp100"); "tens" sends the tens digit (90 m -> "09m", 10 m -> "01m": a 9-to-1 countdown,
     * rider's choice 2 Dec 2026); "exact" sends it as is. "Now" (no number) is 0.
     */
    fun wireDistance(shortMode: String = "clamp100"): Int {
        val d = distanceM ?: return 0
        if (d !in 1..99) return d
        return when (shortMode) {
            "clamp100" -> 100
            "tens" -> maxOf(1, d / 10)
            else -> d
        }
    }
}

/** Reads Google Maps' turn-by-turn notification (English UI). */
object MapsParser {
    const val MAPS_PACKAGE = "com.google.android.apps.maps"

    private val distRe = Regex("""^\s*([\d]+(?:[.,]\d+)?)\s*(km|m|mi|ft|yd)\b\s*[·•\-]?\s*""", RegexOption.IGNORE_CASE)
    private val arriveTimeRe = Regex("""(\d{1,2}):(\d{2})\s*([ap]\.?\s?m\.?)?""", RegexOption.IGNORE_CASE)
    private val etaMinRe = Regex("""(?:(\d+)\s*hr?)?\s*(\d+)\s*min""", RegexOption.IGNORE_CASE)

    /** Spaces Maps uses (no-break, narrow no-break) to plain spaces. */
    fun clean(s: String) = s.replace('\u00A0', ' ').replace('\u202F', ' ').trim()

    /**
     * [title], [text], [sub] are the notification's title, text and sub-text. [streetHint] is Maps' own street
     * field (Android 16 "secondaryInfo") when present. Returns null when it is not a navigation instruction.
     */
    fun parse(
        title: String?, text: String?, sub: String?,
        now: Calendar = Calendar.getInstance(),
        previous: NavState? = null,
        streetHint: String? = null,
        remainingM: Int? = null,
    ): NavState? {
        val parts = listOfNotNull(title, text).map { clean(it) }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        var joined = parts.joinToString(" · ")

        var distanceM: Int? = null
        distRe.find(joined)?.let { m ->
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull()
            if (v != null) {
                distanceM = when (m.groupValues[2].lowercase()) {
                    "km" -> (v * 1000).roundToInt()
                    "mi" -> (v * 1609.34).roundToInt()
                    "ft" -> (v * 0.3048).roundToInt()
                    "yd" -> (v * 0.9144).roundToInt()
                    else -> v.roundToInt()
                }
            }
            joined = joined.substring(m.range.last + 1).trim().trimStart('·', '•', '-').trim()
        }

        val lower = joined.lowercase()
        // classify on the instruction only, so a street called "Ramp Road" does not change the arrow
        // and without landmarks ("Turn left after Ferry Point …"), so a shop name does not change it either
        val head = lower.split(Regex("""\s(?:onto|toward|towards)\s""")).first()
            .replace(Regex("""\s(?:after|past)\s.*$"""), "")
        var maneuver = classify(head)
        if (maneuver == null) {
            // "50 m · Hosur Road": Maps shows the arrow only as an icon. Keep the last known arrow.
            if (distanceM == null) return null
            // a jump in distance means the previous turn is done (after a U-turn: "550 m · One81 R&D")
            val prevDist = previous?.distanceM
            val turnDone = prevDist == null || distanceM!! > prevDist + 50
            maneuver = if (previous == null || turnDone) Maneuver.STRAIGHT else previous.maneuver
        }
        if (lower.contains("onto the ramp") || Regex("""\btake (the )?exit\b""").containsMatchIn(lower)) {
            if (maneuver.side == Side.LEFT && !maneuver.name.startsWith("RB_")) maneuver = Maneuver.EXIT_LEFT
            if (maneuver.side == Side.RIGHT && !maneuver.name.startsWith("RB_") && maneuver != Maneuver.UTURN) maneuver = Maneuver.EXIT_RIGHT
        }
        val street = when {
            maneuver == Maneuver.ARRIVE -> arriveName(parts.getOrNull(1).orEmpty())   // "at Home"
            else -> streetHint?.let { cleanHint(it) }?.takeIf { it.isNotBlank() } ?: street(joined)
        }
        return NavState(maneuver, distanceM, eta(sub, now), street, parts.joinToString(" | "), remainingM, structure(joined))
    }

    /** "towards Brigade Cross Rd" -> "Brigade Cross Rd". */
    /** Maps' street field without "towards", and without parts in other scripts ("A / ಕನ್ನಡ / B" -> "A / B"). */
    private fun cleanHint(s: String) = clean(s).replace(Regex("""^(towards?|onto|on)\s+""", RegexOption.IGNORE_CASE), "")
        .split('/').map { it.trim() }.filter { part -> part.any { it in 'A'..'Z' || it in 'a'..'z' } }.joinToString(" / ")

    private val structureRe = Regex(
        """\b(?:take|stay on|onto|use|continue on|enter)\s+(?:the\s+)?(?:[\w.]+\s+){0,3}?(flyover|underpass|service road|elevated|tunnel)\b(?!\s+(?:rd|road)\b)""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Rider 2 Dec 2026: "Keep left to take the flyover" showed only the towards-name (KORAMANGALA) and the arrows, so
     * the flyover could be missed. The instruction (not the street field, which lists names like "X Flyover") decides.
     */
    fun structure(instruction: String): String? = structureRe.find(clean(instruction))?.groupValues?.get(1)?.lowercase()?.let {
        when (it) { "service road" -> "SVC ROAD"; else -> it.uppercase() }
    }

    /**
     * The road a step leads onto, from the instruction. Landmarks in brackets go first, then the LAST "onto",
     * else "stay on", else "toward(s)", else "Head east on X". "Take the flyover" -> "Flyover". "A/B" -> "A".
     * The 1 Dec ride cut "to take the flyover", "(on the left) onto …" and "to stay on …" wrongly.
     */
    fun street(instruction: String): String {
        val s = clean(instruction).replace(Regex("""\([^)]*\)"""), " ").replace(Regex("""\s+"""), " ").trim()
        fun after(re: String): String? = Regex(re, RegexOption.IGNORE_CASE).findAll(s).lastOrNull()?.groupValues?.get(1)?.trim()
        val road = after("""\bonto\s+(.+?)$""")
            ?: after("""\bstay on\s+(.+?)$""")
            ?: after("""\btowards?\s+(.+?)$""")
            ?: after("""^(?:head|continue)\s+\w*\s*on\s+(.+?)$""")
        if (road != null) return road.replace(Regex("""^the ramp (?:to|towards)\s+""", RegexOption.IGNORE_CASE), "").split('/').first().trim()
        Regex("""\btake the (flyover|underpass|bridge|tunnel|ramp|service road)\b""", RegexOption.IGNORE_CASE).find(s)?.let {
            return it.groupValues[1].replaceFirstChar { c -> c.uppercase() }
        }
        return ""
    }

    private val ordinal = Regex("""\b(1st|first|2nd|second|3rd|third|4th|fourth|5th|fifth|6th|sixth)\s+exit\b""")

    fun classify(s: String): Maneuver? = when {
        s.startsWith("arriv") || s.contains("you have arrived") || s.contains("destination will be") -> Maneuver.ARRIVE
        s.contains("roundabout") || s.contains("rotary") || s.contains("traffic circle") -> roundabout(s)
        s.contains("u-turn") || s.contains("make a u") -> Maneuver.UTURN
        s.contains("ferry") -> Maneuver.FERRY
        s.contains("fork") -> if (s.contains("left")) Maneuver.FORK_LEFT else Maneuver.FORK_RIGHT
        s.startsWith("merge") || s.contains(" merge") -> when {
            s.contains("merge left") -> Maneuver.KEEP_LEFT
            s.contains("merge right") -> Maneuver.KEEP_RIGHT
            else -> Maneuver.MERGE
        }
        Regex("""\bexit\b""").containsMatchIn(s) -> if (s.contains("left")) Maneuver.EXIT_LEFT else Maneuver.EXIT_RIGHT
        s.contains("slight left") -> Maneuver.SLIGHT_LEFT
        s.contains("slight right") -> Maneuver.SLIGHT_RIGHT
        s.contains("sharp left") -> Maneuver.SHARP_LEFT
        s.contains("sharp right") -> Maneuver.SHARP_RIGHT
        s.contains("keep left") || s.contains("stay left") -> Maneuver.KEEP_LEFT
        s.contains("keep right") || s.contains("stay right") -> Maneuver.KEEP_RIGHT
        s.contains("turn left") || s.startsWith("left") -> Maneuver.LEFT
        s.contains("turn right") || s.startsWith("right") -> Maneuver.RIGHT
        s.startsWith("head") || s.startsWith("continue") || s.contains("straight") -> Maneuver.STRAIGHT
        else -> null
    }

    /**
     * Roundabout: Maps gives a direction ("continue straight", "turn right") or an exit number. India drives on
     * the left (clockwise), so exit 1 is usually left, 2 straight, 3 right, 4 back.
     */
    private fun roundabout(s: String): Maneuver {
        val tail = s.substringAfter("roundabout", s)
        return when {
            tail.contains("u-turn") -> Maneuver.RB_UTURN
            tail.contains("straight") -> Maneuver.RB_STRAIGHT
            tail.contains("slight left") -> Maneuver.RB_SLIGHT_LEFT
            tail.contains("slight right") -> Maneuver.RB_SLIGHT_RIGHT
            tail.contains("sharp left") -> Maneuver.RB_SHARP_LEFT
            tail.contains("sharp right") -> Maneuver.RB_SHARP_RIGHT
            tail.contains("left") -> Maneuver.RB_LEFT
            tail.contains("right") -> Maneuver.RB_RIGHT
            else -> when (ordinal.find(s)?.groupValues?.get(1)) {
                "1st", "first" -> Maneuver.RB_LEFT
                "2nd", "second" -> Maneuver.RB_STRAIGHT
                "3rd", "third" -> Maneuver.RB_RIGHT
                "4th", "fourth" -> Maneuver.RB_UTURN
                "5th", "fifth", "6th", "sixth" -> Maneuver.RB_UTURN
                else -> Maneuver.ROUNDABOUT
            }
        }
    }

    /** Minutes to arrival from "Arrive 8:21 pm", "20:21 ETA" or "12 min · 4.5 km". */
    fun eta(sub: String?, now: Calendar = Calendar.getInstance()): Int? {
        if (sub.isNullOrBlank()) return null
        val s = clean(sub)
        arriveTimeRe.find(s)?.let { m ->
            var h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            val ap = m.groupValues[3].lowercase().replace(".", "").replace(" ", "")
            if (ap == "pm" && h < 12) h += 12
            if (ap == "am" && h == 12) h = 0
            val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            var diff = h * 60 + min - nowMin
            if (diff < 0) diff += 24 * 60
            return diff
        }
        etaMinRe.find(s)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: 0
            return h * 60 + m.groupValues[2].toInt()
        }
        return null
    }

    /** Text line for the cluster: the short instruction. */
    fun clusterText(n: NavState): String = n.maneuver.label
}

/**
 * Destination name for the text line on arrival. Maps gives "at Home" or a full address ("at 12/B, Some Nagar, City
 * 500000"): skip a leading house number like "12/B" or "#12" so the line shows a place name, not "12/B, SOME".
 * Rider 2 Dec 2026: "one gibberish word came in navigation".
 */
fun arriveName(text: String): String {
    val s = text.trim().replace(Regex("""^at\s+""", RegexOption.IGNORE_CASE), "")
    val parts = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size <= 1) return s
    val houseNo = Regex("""^#?[\dA-Za-z/\-]{1,6}$""")
    return parts.firstOrNull { !(it.any(Char::isDigit) && houseNo.matches(it)) } ?: parts.first()
}
