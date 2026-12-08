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
 *
 * 0.24.0 (8 Dec ride: NO REDLINE was dropped behind a road name, Dash never showed while navigating): while only the
 * road name holds the line and the next turn is far, waiting messages show over it, and with "Dash over the road
 * name" one Dash page every [OVER_ROAD_MS] when the turn is more than [OVER_ROAD_M] away.
 */
class IdleLineFeature : RideFeature {
    private var page = 0
    private var lastAt = 0L
    private var lastOverRoadAt = 0L

    override fun onSample(host: RideHost, t: Telemetry, s: Sample) {
        val now = s.atMs
        val free = host.lineFree()
        val overRoad = !free && host.roadNameOnly()
        if (!free && !overRoad) return
        host.takeQueued(now)?.let { q ->
            RideHub.log("LINE shows waiting ${q.priority} \"${q.text}\"${if (overRoad) " over the road name" else ""}")
            host.flashText(q.text, q.seconds, q.priority); lastAt = now; lastOverRoadAt = now; return
        }
        if (!host.dashEnabled()) return
        if (free) {
            if (now - lastAt < PAGE_MS) return
            showPage(host, t, s, LineArbiter.Priority.IDLE)
            lastAt = now
        } else {
            if (!Prefs.bool(host.context, "dashOverRoad", true)) return
            val d = RideHub.nav.value?.distanceM ?: return
            if (d <= OVER_ROAD_M || now - lastOverRoadAt < OVER_ROAD_MS) return
            // INFO: the arbiter lets it cover the road name (no turn near), and anything more important covers it
            showPage(host, t, s, LineArbiter.Priority.INFO)
            lastOverRoadAt = now
        }
    }

    private fun showPage(host: RideHost, t: Telemetry, s: Sample, priority: LineArbiter.Priority) {
        val f = RideHub.fuelLive.value
        val pages = DashPages.pages(
            rideKm = f?.km, rideKmPerL = f?.rideKmPerL, liveKmPerL = f?.instantKmPerL?.takeIf { s.speedKmh > 0 },
            usedMl = f?.usedMl, pricePerL = Prefs.petrolPrice(host.context), engineC = t.engineC, warming = host.warmingUp,
            smooth = RideHub.smoothLive.value,
        )
        if (pages.isEmpty()) return
        host.flashText(pages[page++ % pages.size], 3, priority)
    }

    override fun onLinkLost(host: RideHost) { page = 0; lastAt = 0L; lastOverRoadAt = 0L }

    companion object {
        const val PAGE_MS = 4_000L
        const val OVER_ROAD_MS = 20_000L
        const val OVER_ROAD_M = 1_000
    }
}
