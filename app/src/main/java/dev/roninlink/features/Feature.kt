package dev.roninlink.features

import android.content.Context
import dev.roninlink.protocol.LineArbiter
import dev.roninlink.protocol.Sample
import dev.roninlink.protocol.Telemetry

/**
 * What a feature may use (0.18 restructure): the ride service implements it, so a feature never touches the service's
 * insides. Add a feature = one file implementing [RideFeature] + one line in the service's feature list.
 */
interface RideHost {
    val context: Context
    /** Text line, through [LineArbiter] (who may cover what). */
    fun flashText(text: String, seconds: Int = 10, priority: LineArbiter.Priority = LineArbiter.Priority.INFO)
    /** Spoken in the helmet. */
    fun say(text: String)
    /** Nothing uses the text line now (0.22.6). */
    fun lineFree(): Boolean = false
    /**
     * 0.24.0: only the road name holds the line during navigation and the next turn is farther than the switch
     * distance (8 Dec ride: NO REDLINE waited 90 s behind a road name and was dropped). Waiting messages may cover it.
     */
    fun roadNameOnly(): Boolean = false
    /** A message that waited for a free line, or null. */
    fun takeQueued(now: Long): dev.roninlink.protocol.LineQueue.Item? = null
    /** Engine still warming up (before 80 °C). */
    val warmingUp: Boolean get() = false
    /** Dash on the free text line (Settings). */
    fun dashEnabled(): Boolean = false
}

/** A feature that follows the ride. All hooks are optional. */
interface RideFeature {
    /** Each bike reading with a new speed frame (about once a second). */
    fun onSample(host: RideHost, t: Telemetry, s: Sample) {}
    /** The link to the bike was lost. */
    fun onLinkLost(host: RideHost) {}
}
