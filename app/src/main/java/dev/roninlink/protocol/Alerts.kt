package dev.roninlink.protocol

/**
 * Bike health alerts from live data. Each alert fires once until its condition clears (with hysteresis), so a
 * flickering fuel gauge does not repeat it every second.
 */
class HealthAlerts {
    enum class Kind(val spoken: String, val cluster: String) {
        LOW_FUEL("Low fuel. Time to refuel.", "LOW FUEL"),
        NOT_CHARGING("Battery is not charging. Check the battery and regulator.", "NO CHARGE"),
        LOW_BATTERY("Bike battery is low.", "LOW BATT"),
        HOT("Engine is very hot. Consider a break.", "ENGINE HOT"),
    }

    companion object {
        const val LOW_FUEL_BARS = 1
        const val HOT_C = 115
        const val CHARGING_V = 13.0          // running above 2000 rpm should charge above this
        const val LOW_V = 11.9               // engine off
    }

    private val active = mutableSetOf<Kind>()
    private var lowChargeSince = 0L

    /** New alerts for this reading. [now] in ms. */
    fun check(t: Telemetry, now: Long): List<Kind> {
        val out = ArrayList<Kind>()
        fun cond(k: Kind, on: Boolean, off: Boolean) {
            if (on && k !in active) { active += k; out += k } else if (off) active -= k
        }
        t.fuelRaw?.let { cond(Kind.LOW_FUEL, it <= LOW_FUEL_BARS, it >= LOW_FUEL_BARS + 2) }
        t.engineC?.let { cond(Kind.HOT, it >= HOT_C, it <= HOT_C - 10) }
        val v = t.batteryV; val rpm = t.rpm ?: 0
        if (v != null) {
            if (rpm > 2_000 && v < CHARGING_V) { if (lowChargeSince == 0L) lowChargeSince = now } else lowChargeSince = 0L
            cond(Kind.NOT_CHARGING, lowChargeSince != 0L && now - lowChargeSince > 30_000, rpm > 2_000 && v >= CHARGING_V + 0.3)
            cond(Kind.LOW_BATTERY, rpm == 0 && v in 5.0..LOW_V, v >= LOW_V + 0.4)
        }
        return out
    }
}

/** Short street names for the cluster's text line (about 11 characters). */
object StreetText {
    /** Characters the message line shows ("HELLO RONIN" fitted, 30 Nov 2026). */
    const val WIDTH = 11

    // road types are always shortened; Main/Cross and "1st/2nd" only when the name does not fit (0.22.4,
    // rider 6 Dec 2026: "1 MN RD / P" read as gibberish)
    private val roadTypes = listOf(
        "Main Road" to "MAIN RD", "Road" to "RD", "Street" to "ST", "Layout" to "LYT", "Nagar" to "NGR", "Avenue" to "AVE",
        "Highway" to "HWY", "Junction" to "JN", "Circle" to "CIR", "Flyover" to "FLYOVER",
    )
    private val words = listOf("Cross" to "CRS", "Main" to "MN")

    private fun abbreviate(s: String, list: List<Pair<String, String>>) =
        list.fold(s) { acc, (long, abbr) -> acc.replace(Regex("\\b$long\\b", RegexOption.IGNORE_CASE), abbr) }

    private fun tidy(s: String) = s.uppercase().replace(Regex("\\s+"), " ").trim()

    /** English letters only, landmarks in brackets and a second name after "/" dropped, road types shortened. */
    private fun base(street: String): String {
        var s = RoninTx.englishOnly(street)
        s = s.replace(Regex("\\(.*?\\)"), " ")                   // drop "(on the left)" etc.
        s = s.substringBefore('/')                                 // "1st Main Rd/Paramahansa Yogananda Rd": the first name
        return abbreviate(s, roadTypes)
    }

    /** For a scrolling line: "1st Main Rd/Paramahansa Rd" -> "1ST MAIN RD". */
    fun full(street: String): String = tidy(base(street))

    /** For a still text of [max] characters: as readable as fits ("8TH MAIN RD", then "8 MN RD", then cut). */
    fun short(street: String, max: Int = WIDTH): String {
        val b = base(street)
        val tries = listOf(tidy(b), tidy(abbreviate(b, words)),
            tidy(abbreviate(b, words).replace(Regex("\\b(\\d+)(st|nd|rd|th)\\b", RegexOption.IGNORE_CASE), "$1")))
        return (tries.firstOrNull { it.length <= max } ?: tries.last()).take(max).trim()
    }
}
