package dev.roninlink.features

import dev.roninlink.Prefs
import dev.roninlink.RideHub
import dev.roninlink.protocol.DashPages
import dev.roninlink.protocol.LineArbiter
import dev.roninlink.protocol.Sample
import dev.roninlink.protocol.Telemetry

/**
 * The text line when nothing else needs it (0.22.6): first any message that had to wait (warm-up stage, alert), then
 * the Dash: ride km, ride km/l, live km/l, fuel used, cost, Smooth score, and the engine °C while it warms up. Dash pages have the
 * lowest priority, so the menu, calls, turns, road names and answers always cover them.
 */
class IdleLineFeature : RideFeature {
    private var page = 0
    private var lastAt = 0L

    override fun onSample(host: RideHost, t: Telemetry, s: Sample) {
        val now = s.atMs
        if (!host.lineFree()) return
        host.takeQueued(now)?.let { q ->
            RideHub.log("LINE shows waiting ${q.priority} \"${q.text}\"")
            host.flashText(q.text, q.seconds, q.priority); lastAt = now; return
        }
        if (!host.dashEnabled() || now - lastAt < PAGE_MS) return
        val f = RideHub.fuelLive.value
        val pages = DashPages.pages(
            rideKm = f?.km, rideKmPerL = f?.rideKmPerL, liveKmPerL = f?.instantKmPerL?.takeIf { s.speedKmh > 0 },
            usedMl = f?.usedMl, pricePerL = Prefs.petrolPrice(host.context), engineC = t.engineC, warming = host.warmingUp,
            smooth = RideHub.smoothLive.value,
        )
        if (pages.isEmpty()) return
        host.flashText(pages[page++ % pages.size], 3, LineArbiter.Priority.IDLE)
        lastAt = now
    }

    override fun onLinkLost(host: RideHost) { page = 0 }

    companion object { const val PAGE_MS = 4_000L }
}
