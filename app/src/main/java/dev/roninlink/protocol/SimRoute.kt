package dev.roninlink.protocol

import java.util.Locale

/** One simulated Google Maps notification for the test bench (rider 2 Dec 2026). */
data class SimStep(
    val title: String,
    val text: String? = null,
    val street: String? = null,
    /** Metres left to the destination, null = unknown. */
    val remainingM: Int? = null,
    /** Original time of day ("20:33:24") for replayed log steps, else null. */
    val clock: String? = null,
)

/**
 * Replays navigation from RoninLink's own logs: every "MAPS title=[…] text=[…] sub=[…] … street=[…] left=N" line is
 * Google's exact wording, so a replay goes through the parser exactly as the ride did (flyover, roundabouts, …).
 */
object LogReplay {
    data class Trip(val start: String, val end: String, val steps: List<SimStep>) {
        val label get() = "$start–$end · ${steps.size} steps" + (steps.firstOrNull()?.remainingM?.let { " · %.1f km".format(Locale.US, it / 1000.0) } ?: "")
    }

    private val re = Regex("""^(\d\d:\d\d:\d\d) MAPS title=\[(.*?)] text=\[(.*?)] sub=\[(.*?)].*?street=\[(.*?)](?: left=(\S+))?""")

    private fun secs(clock: String) = clock.split(':').let { it[0].toInt() * 3600 + it[1].toInt() * 60 + it[2].toInt() }

    /** Trips in one day's log: a new trip at "Starting navigation" or after 5 minutes without Maps updates. */
    fun trips(lines: Sequence<String>): List<Trip> {
        val trips = mutableListOf<Trip>()
        var cur = mutableListOf<SimStep>()
        var lastSec = -1
        fun close() {
            if (cur.size >= 3) trips += Trip(cur.first().clock!!.take(5), cur.last().clock!!.take(5), cur)
            cur = mutableListOf()
        }
        for (line in lines) {
            val m = re.find(line) ?: continue
            val (clock, title, text, _, street, left) = m.destructured
            val sec = secs(clock)
            if (title.startsWith("Starting navigation") || (lastSec >= 0 && sec - lastSec > 300)) close()
            lastSec = sec
            if (title.isBlank() || title.startsWith("Starting navigation")) continue
            val step = SimStep(title, text.ifBlank { null }, street.ifBlank { null }, left.toIntOrNull(), clock)
            val prev = cur.lastOrNull()
            if (prev != null && prev.title == step.title && prev.text == step.text && prev.street == step.street) continue
            cur += step
        }
        close()
        return trips
    }
}

/**
 * A route from OpenStreetMap routing (OSRM) turned into Google-Maps-style notifications, so a route to any place can
 * be played through the same parser. Wording follows the rides' logs ("Turn right onto X", "Keep left to take the
 * flyover", "At the roundabout, take the 2nd exit onto X"); it is close to Google's, not identical.
 */
object SimRoute {
    /** One OSRM step: the manoeuvre at its start, then [distanceM] metres along [name]. */
    data class Leg(val type: String, val modifier: String?, val name: String, val distanceM: Double, val exit: Int? = null)

    private fun ordinal(n: Int) = n.toString() + when { n % 100 in 11..13 -> "th"; n % 10 == 1 -> "st"; n % 10 == 2 -> "nd"; n % 10 == 3 -> "rd"; else -> "th" }

    /** Google-style instruction for the manoeuvre that starts [leg], or null for steps Maps does not announce. */
    fun instruction(leg: Leg, destination: String): String? {
        val onto = if (leg.name.isBlank()) "" else " onto ${leg.name}"
        val mod = leg.modifier.orEmpty()
        val structure = Regex("""\b(flyover|underpass|service road|elevated|tunnel)\b""", RegexOption.IGNORE_CASE).containsMatchIn(leg.name) &&
            !Regex("""\b(flyover|underpass)\s+(rd|road)\b""", RegexOption.IGNORE_CASE).containsMatchIn(leg.name)
        fun turn(): String = when (mod) {
            "left" -> "Turn left$onto"
            "right" -> "Turn right$onto"
            "slight left" -> "Slight left$onto"
            "slight right" -> "Slight right$onto"
            "sharp left" -> "Sharp left$onto"
            "sharp right" -> "Sharp right$onto"
            "uturn" -> "Make a U-turn"
            else -> "Continue$onto"
        }
        val side = if (mod.contains("left")) "left" else "right"
        return when (leg.type) {
            "depart", "exit roundabout", "exit rotary", "notification" -> null
            "arrive" -> "Arriving"
            "turn", "end of road" -> turn()
            "new name", "continue" -> if (mod == "straight" || mod.isBlank()) null else turn()
            "fork" -> if (structure) "Keep $side to take the ${Regex("""(?i)flyover|underpass|service road|elevated|tunnel""").find(leg.name)!!.value.lowercase()}"
                else "Keep $side$onto"
            "merge" -> "Merge$onto"
            "on ramp" -> "Keep $side to take the ramp$onto"
            "off ramp" -> "Keep $side to take exit$onto"
            "roundabout", "rotary" -> when {
                mod == "straight" -> "At the roundabout, continue straight$onto"
                leg.exit != null -> "At the roundabout, take the ${ordinal(leg.exit)} exit$onto"
                else -> "At the roundabout, ${turn().replaceFirstChar { it.lowercase() }}"
            }
            "roundabout turn" -> "At the roundabout, ${turn().replaceFirstChar { it.lowercase() }}"
            else -> turn()
        }
    }

    /** Distance text the way Maps writes it: "1.2 km", 50 m steps to 300 m, 10 m below. */
    fun distanceText(m: Int) = if (m >= 1000) "%.1f km".format(Locale.US, m / 1000.0) else "$m m"

    private fun samples(approachM: Int): List<Int> {
        val out = mutableListOf<Int>()
        var d = approachM
        fun step(x: Int) = when { x > 1000 -> 100; x > 300 -> 50; else -> 10 }
        d -= d % step(d)
        while (d > 0) { out += d; d -= step(d) }
        return out
    }

    /** Every notification the route would produce, from the start to arrival. */
    fun steps(legs: List<Leg>, destination: String): List<SimStep> {
        val total = legs.sumOf { it.distanceM }.toInt()
        val out = mutableListOf<SimStep>()
        var covered = 0.0
        var approach = 0.0
        for ((i, leg) in legs.withIndex()) {
            if (i == 0) { covered += leg.distanceM; approach = leg.distanceM
                out += SimStep("Head straight on ${leg.name.ifBlank { "the road" }}", null, null, total)
                continue }
            val instr = instruction(leg, destination)
            if (instr == null) { covered += leg.distanceM; approach += leg.distanceM; continue }
            val atM = covered     // where this manoeuvre is
            if (leg.type == "arrive") {
                for (d in samples(approach.toInt())) out += SimStep("${distanceText(d)} · Destination will be on the ${if (leg.modifier?.contains("left") == true) "left" else "right"}", null, null, (total - atM + d).toInt().coerceAtLeast(0))
                out += SimStep("Arriving", "at $destination", null, 0)
                break
            }
            for (d in samples(approach.toInt())) out += SimStep("${distanceText(d)} · $instr", null, null, (total - atM + d).toInt().coerceAtLeast(0))
            out += SimStep(instr, null, null, (total - atM).toInt().coerceAtLeast(0))
            covered += leg.distanceM; approach = leg.distanceM
        }
        return out
    }
}
