package dev.roninlink.features

import dev.roninlink.IAction

/** How menu items sound in the helmet: clear words instead of the cluster's 9-letter labels (0.19). */
object SpokenNames {
    fun of(a: IAction): String = when (a) {
        IAction.STATUS -> "status"
        IAction.ASSIST -> "assistant"
        IAction.PLAY_PAUSE -> "music"
        IAction.NEXT -> "next song"
        IAction.CALL -> "call"
        IAction.HOME -> "navigate"
        IAction.MARK -> "mark this spot"
        IAction.NAV_INFO -> "next turn"
        IAction.STOP_NAV -> "stop navigation"
        IAction.SHARE_ETA -> "share arrival time"
        IAction.FUEL -> "fuel"
        IAction.TRIP -> "trip"
        IAction.ENGINE -> "engine"
        IAction.DASH -> "dash"
        IAction.SMOOTH -> "smooth score"
        IAction.REPORT -> "report issue"
        IAction.ANSWER -> "answer"
        IAction.REJECT -> "reject"
        IAction.OFF, IAction.MENU -> a.label
    }
}
