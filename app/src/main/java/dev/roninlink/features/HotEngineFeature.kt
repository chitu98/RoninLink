package dev.roninlink.features

import dev.roninlink.Prefs
import dev.roninlink.RideHub
import dev.roninlink.protocol.HotEngine
import dev.roninlink.protocol.LineArbiter
import dev.roninlink.protocol.Sample
import dev.roninlink.protocol.Telemetry

/** 0.24.0 (8 Dec ride: engine 110 °C when switched off in traffic): ENGINE HOT on the cluster + spoken once. */
class HotEngineFeature : RideFeature {
    private val hot = HotEngine()

    override fun onSample(host: RideHost, t: Telemetry, s: Sample) {
        if (!Prefs.bool(host.context, "hotEngineAlert", true)) return
        if (!hot.feed(s.atMs, t.engineC, s.rpm)) return
        RideHub.log("HOT engine ${t.engineC} C")
        host.flashText("ENGINE HOT", 6, LineArbiter.Priority.ALERT)
        host.say("Engine hot, ${t.engineC} degrees.")
    }

    override fun onLinkLost(host: RideHost) = hot.reset()
}
