package dev.roninlink.features

import dev.roninlink.Prefs
import dev.roninlink.RideHub
import dev.roninlink.protocol.ActionPages
import dev.roninlink.protocol.LineArbiter
import dev.roninlink.protocol.Sample
import dev.roninlink.protocol.Telemetry
import dev.roninlink.protocol.WarmUp

/** Warm-up guide after each cold start (rules in [WarmUp]); logs each start to tune the table. */
class WarmUpFeature : RideFeature {
    val warm = WarmUp()
    private var wasRunning = false
    private var nextFlashAt = 0L

    override fun onSample(host: RideHost, t: Telemetry, s: Sample) {
        val change = warm.feed(s.atMs, s.rpm, t.engineC, t.intakeC, s.speedKmh)
        val running = s.rpm > 0
        if (wasRunning && !running) warm.summary(s.atMs)?.let { RideHub.log("$it (engine off)") }
        wasRunning = running
        val on = Prefs.warmUpGuide(host.context)
        if (change != null) {
            RideHub.log("WARMUP ${change.stage} at ${t.engineC} C")
            RideHub.warmUp.value = change.phone.takeIf { change.stage != WarmUp.Stage.WARM }
            if (change.stage == WarmUp.Stage.WARM) warm.summary(s.atMs)?.let { RideHub.log(it) }
            // 0.22.1: when warm, show how long it took ("WARM 6M57S") instead of only "ENGINE WARM"
            val text = if (change.stage == WarmUp.Stage.WARM) warm.secondsTo(WarmUp.WARM_C)?.let { "WARM ${ActionPages.mmss(it)}" } ?: change.cluster else change.cluster
            if (on) host.flashText(text, 8, LineArbiter.Priority.GUIDE)
            // 0.24.0: also spoken once (helmet), the cluster text stays the main cue
            if (on && Prefs.bool(host.context, "warmUpVoice", true))
                WarmUp.spoken(change.stage, warm.secondsTo(WarmUp.WARM_C))?.let { host.say(it) }
            nextFlashAt = s.atMs + 30_000
        } else if (warm.active && warm.stage == WarmUp.Stage.WARMING && s.atMs >= nextFlashAt && on) {
            t.engineC?.let { host.flashText("WARMING ${it}C", 6, LineArbiter.Priority.GUIDE) }   // every 30 s while still cold
            nextFlashAt = s.atMs + 30_000
        }
        if (!running && RideHub.warmUp.value != null) RideHub.warmUp.value = null
    }
}
