package dev.roninlink.protocol

/**
 * Who may use the cluster's text line (0.18 restructure). Before, every feature checked the others by hand
 * ("is the caller showing? is the menu open?"), which let some messages cover a turn and others vanish. Now each
 * message has a priority; a new one is shown only if it is at least as important as what is showing, and near a turn
 * only messages above [Priority.TURN] get through.
 */
object LineArbiter {
    enum class Priority(val level: Int) {
        IDLE(5),        // Dash pages on a free line (0.22.6): anything else covers them
        COACH(10),      // km/l every few minutes in Coach mode
        SONG(20),       // song title on track change
        INFO(40),       // MODE info line, stop stats, action results ("ETA SENT")
        GUIDE(50),      // warm-up guide, ride-mode reminder
        TURN(60),       // the navigation text near a turn (under 300 m)
        ALERT(70),      // health alerts (low fuel, battery, engine hot)
        MENU(90),       // the i-button menu
    }

    /**
     * May [new] start now? [current] = the message showing (null = none), [nearTurn] = navigation is within 300 m of
     * a turn, [callerShowing] = an incoming call is on the caller field (only the menu and alerts may still use the line).
     */
    fun canShow(new: Priority, current: Priority?, nearTurn: Boolean, callerShowing: Boolean): Boolean {
        if (callerShowing && new.level < Priority.ALERT.level) return false
        if (nearTurn && new.level <= Priority.TURN.level) return false
        return current == null || new.level >= current.level
    }
}
