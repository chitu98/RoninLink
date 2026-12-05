package dev.roninlink.protocol

/**
 * MODE button gestures from the bike's frames. The bike reports a press as 5A10[11] = 3 (latched ~2 s) and every
 * press switches Urban/Rain (5A11[17]). Two quick presses can merge into one latched "3", so a press is counted
 * from a rising edge of the switch code or from a ride-mode change, whichever shows more.
 *
 * Events: [Event.Press] right away (menu: next item), then one of [Event.Single], [Event.Double], [Event.Many]
 * once the button has been quiet for [idleMs], or [Event.Long] when the code stays 3 for [longMs].
 */
class ModeGestures(var idleMs: Long = 1200, var longMs: Long = 2600) {
    sealed class Event {
        object Press : Event()
        /** [modeChanged]: the ride mode differs from before the gesture (false = net unchanged). */
        data class Single(val modeChanged: Boolean) : Event()
        data class Double(val modeChanged: Boolean) : Event()
        data class Many(val presses: Int, val modeChanged: Boolean) : Event()
        data class Long(val heldMs: kotlin.Long, val modeChanged: Boolean) : Event()
        override fun toString(): String = javaClass.simpleName
    }

    private var lastCode = 0
    private var lastRain: Boolean? = null
    private var active = false
    private var edges = 0
    private var toggles = 0
    private var startRain: Boolean? = null
    private var heldSince = 0L
    private var lastActivity = 0L
    private var longSent = false

    /** Presses counted in the gesture so far. */
    val presses get() = maxOf(edges, toggles)

    /** Forget everything (new connection): [rain] = the mode the bike reports now, so it is not taken as a press. */
    fun reset(rain: Boolean?) { lastCode = 0; lastRain = rain; active = false; edges = 0; toggles = 0; heldSince = 0; longSent = false }

    /** Feed every bike status sample (switch code 5A10[11] and ride mode, null when unknown). */
    fun onSample(now: Long, switchCode: Int, rain: Boolean?): List<Event> {
        val out = mutableListOf<Event>()
        val pressed = switchCode == 3
        val rose = pressed && lastCode != 3
        val toggled = rain != null && lastRain != null && rain != lastRain
        if ((rose || toggled) && !active) {
            active = true; edges = 0; toggles = 0; longSent = false
            startRain = lastRain ?: rain
            out += Event.Press
        } else if (active && ((rose && edges + 1 > toggles) || (toggled && toggles + 1 > edges))) {
            out += Event.Press           // a second press inside the gesture (also when only the mode change shows it)
        }
        if (active) {
            if (rose) { edges++; heldSince = now }
            if (toggled) toggles++
            if (rose || toggled || pressed) lastActivity = now
            if (pressed && !longSent && heldSince > 0 && now - heldSince >= longMs) {
                longSent = true
                out += Event.Long(now - heldSince, changed(rain))
            }
        }
        if (!pressed) heldSince = 0
        lastCode = switchCode
        if (rain != null) lastRain = rain
        out += tick(now)
        return out
    }

    /** Call now and then (or with each sample): ends a gesture once the button has been quiet for [idleMs]. */
    fun tick(now: Long): List<Event> {
        if (!active || lastCode == 3 || now - lastActivity < idleMs) return emptyList()
        active = false
        if (longSent) return emptyList()
        val changed = changed(lastRain)
        return listOf(when (presses) {
            0, 1 -> Event.Single(changed)
            2 -> Event.Double(changed)
            else -> Event.Many(presses, changed)
        })
    }

    private fun changed(rain: Boolean?) = rain != null && startRain != null && rain != startRain
}
