package dev.roninlink.features

import dev.roninlink.FuelModel
import dev.roninlink.Trips
import dev.roninlink.protocol.Sample
import dev.roninlink.protocol.Telemetry

/** App trip meters ([Trips]) and the fuel-tank tracker ([FuelModel.feedTank]). */
class TripsFuelFeature : RideFeature {
    override fun onSample(host: RideHost, t: Telemetry, s: Sample) {
        Trips.feed(host.context, t, s.speedKmh, t.lastSpeedFrameAt)
        runCatching { FuelModel.feedTank(host.context, t) }
    }

    override fun onLinkLost(host: RideHost) = Trips.disconnected()
}
