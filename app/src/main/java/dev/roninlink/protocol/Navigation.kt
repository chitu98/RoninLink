package dev.roninlink.protocol

import java.util.Calendar
import kotlin.math.roundToInt

enum class Maneuver(val label: String) {
    STRAIGHT("Straight"),
    LEFT("Turn left"),
    RIGHT("Turn right"),
    SLIGHT_LEFT("Slight left"),
    SLIGHT_RIGHT("Slight right"),
    SHARP_LEFT("Sharp left"),
    SHARP_RIGHT("Sharp right"),
    KEEP_LEFT("Keep left"),
    KEEP_RIGHT("Keep right"),
    EXIT_LEFT("Exit left"),
    EXIT_RIGHT("Exit right"),
    UTURN("U-turn"),
    ROUNDABOUT("Roundabout"),
    ARRIVE("Arrived"),
}

/**
 * Turn-arrow codes for byte [9] of the 5A 4E frame.
 *
 * Only the first group was seen on the wire (sent by Disha on 29 Nov 2026 for these exact Google Maps
 * instructions). Whether the Ronin draws them is unconfirmed. The rest fall back to the nearest known arrow
 * until the Lab "code sweep" shows which code draws what; then edit this table.
 */
object TurnCodes {
    val table: MutableMap<Maneuver, Int> = mutableMapOf(
        // seen on the wire
        Maneuver.LEFT to 0x00,
        Maneuver.RIGHT to 0x03,          // confirmed on the Ronin cluster 30 Nov 2026
        Maneuver.EXIT_RIGHT to 0x25,
        Maneuver.ARRIVE to 0x08,
        Maneuver.ROUNDABOUT to 0x47,
        Maneuver.STRAIGHT to 0x07,
        // fallbacks until the sweep fills them in
        Maneuver.SLIGHT_LEFT to 0x00,
        Maneuver.SHARP_LEFT to 0x00,
        Maneuver.KEEP_LEFT to 0x00,
        Maneuver.EXIT_LEFT to 0x00,
        Maneuver.UTURN to 0x00,
        Maneuver.SLIGHT_RIGHT to 0x03,
        Maneuver.SHARP_RIGHT to 0x03,
        Maneuver.KEEP_RIGHT to 0x03,
    )

    fun of(m: Maneuver): Int = table[m] ?: 0x07
}

data class NavState(
    val maneuver: Maneuver,
    val distanceM: Int?,       // null = Maps did not show one (turn is now / imminent)
    val etaMin: Int?,          // minutes to arrival
    val street: String,
    val raw: String,
) {
    /** Stage byte: 1 turn ahead, 3 left turn close, 4 right turn close, 5 straight, 8 arrived. */
    fun stage(closeM: Int = 60): Int {
        if (maneuver == Maneuver.ARRIVE) return 8
        if (maneuver == Maneuver.STRAIGHT) return 5
        val close = distanceM == null || distanceM <= closeM
        if (!close) return 1
        return if (isLeft()) 3 else 4
    }

    fun isLeft() = maneuver in setOf(
        Maneuver.LEFT, Maneuver.SLIGHT_LEFT, Maneuver.SHARP_LEFT, Maneuver.KEEP_LEFT, Maneuver.EXIT_LEFT, Maneuver.UTURN,
    )

    /** Distance as the cluster gets it: rounded to 50 m above 100 m. */
    fun wireDistance(): Int {
        val d = distanceM ?: 0
        return if (d > 100) ((d + 25) / 50) * 50 else d
    }
}

/** Reads Google Maps' turn-by-turn notification (English UI). */
object MapsParser {
    const val MAPS_PACKAGE = "com.google.android.apps.maps"

    private val distRe = Regex("""^\s*([\d]+(?:[.,]\d+)?)\s*(km|m|mi|ft|yd)\b\s*[·•\-]?\s*""", RegexOption.IGNORE_CASE)
    private val arriveTimeRe = Regex("""(\d{1,2}):(\d{2})\s*([ap]\.?\s?m\.?)?""", RegexOption.IGNORE_CASE)
    private val etaMinRe = Regex("""(?:(\d+)\s*hr?)?\s*(\d+)\s*min""", RegexOption.IGNORE_CASE)

    /**
     * [title], [text], [sub] are the notification's title, text and sub-text. Returns null when the
     * notification is not a navigation instruction.
     */
    fun parse(
        title: String?, text: String?, sub: String?,
        now: Calendar = Calendar.getInstance(),
        previous: NavState? = null,
    ): NavState? {
        val parts = listOfNotNull(title, text).map { it.replace(' ', ' ').trim() }.filter { it.isNotEmpty() }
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
        val head = lower.split(Regex("""\s(?:onto|toward|towards)\s""")).first()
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
            if (maneuver == Maneuver.LEFT || maneuver == Maneuver.SLIGHT_LEFT || maneuver == Maneuver.KEEP_LEFT) maneuver = Maneuver.EXIT_LEFT
            if (maneuver == Maneuver.RIGHT || maneuver == Maneuver.SLIGHT_RIGHT || maneuver == Maneuver.KEEP_RIGHT) maneuver = Maneuver.EXIT_RIGHT
        }
        val street = Regex("""\b(?:onto|toward|towards|on|to)\s+(.+)$""", RegexOption.IGNORE_CASE)
            .find(joined)?.groupValues?.get(1)?.trim() ?: ""
        return NavState(maneuver, distanceM, eta(sub, now), street, parts.joinToString(" | "))
    }

    fun classify(s: String): Maneuver? = when {
        s.startsWith("arriv") || s.contains("you have arrived") || s.contains("destination will be") -> Maneuver.ARRIVE
        s.contains("u-turn") || s.contains("make a u") -> Maneuver.UTURN
        s.contains("roundabout") || s.contains("rotary") || s.contains("traffic circle") -> Maneuver.ROUNDABOUT
        Regex("""\bexit\b""").containsMatchIn(s) -> if (s.contains("left")) Maneuver.EXIT_LEFT else Maneuver.EXIT_RIGHT
        s.contains("slight left") -> Maneuver.SLIGHT_LEFT
        s.contains("slight right") -> Maneuver.SLIGHT_RIGHT
        s.contains("sharp left") -> Maneuver.SHARP_LEFT
        s.contains("sharp right") -> Maneuver.SHARP_RIGHT
        s.contains("keep left") || s.contains("stay left") || s.contains("merge left") -> Maneuver.KEEP_LEFT
        s.contains("keep right") || s.contains("stay right") || s.contains("merge right") -> Maneuver.KEEP_RIGHT
        s.contains("turn left") || s.startsWith("left") -> Maneuver.LEFT
        s.contains("turn right") || s.startsWith("right") -> Maneuver.RIGHT
        s.startsWith("head") || s.startsWith("continue") || s.contains("straight") -> Maneuver.STRAIGHT
        else -> null
    }

    /** Minutes to arrival from "Arrive 8:21 pm", "20:21 ETA" or "12 min · 4.5 km". */
    fun eta(sub: String?, now: Calendar = Calendar.getInstance()): Int? {
        if (sub.isNullOrBlank()) return null
        val s = sub.replace(' ', ' ')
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
