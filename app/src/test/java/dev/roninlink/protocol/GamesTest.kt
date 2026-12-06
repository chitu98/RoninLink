package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamesTest {
    private fun s(t: Long, speed: Int = 0, rpm: Int = 1300, thr: Int = 0, gear: Int? = 0, odo: Double? = null) =
        Sample(t, speed, rpm, thr, gear, odo)

    @Test fun revMatchWinsAfterTwoReadingsInRange() {
        val g = RevMatch(rounds = 1, targets = listOf(4000))
        g.start(0)
        assertEquals("UP 4000", g.feed(s(1000, rpm = 2000), 80).message)
        g.feed(s(2000, rpm = 3900), 80)
        val st = g.feed(s(3000, rpm = 4100), 80)
        assertEquals(RevMatch.Phase.ROUND_WON, st.phase)
        assertTrue(st.lastPoints in 900..1250)
        assertEquals(RevMatch.Phase.FINISHED, g.advance(3500).phase)
    }

    @Test fun revMatchStopsWhenMovingAndWaitsForWarmEngine() {
        val g = RevMatch(rounds = 2, targets = listOf(3000))
        g.start(0)
        assertEquals("WARM UP", g.feed(s(1000, rpm = 3000), 30).message)
        assertEquals(RevMatch.Phase.PLAYING, g.feed(s(2000, rpm = 1300), 60).phase)
        assertEquals("STOP BIKE", g.feed(s(3000, speed = 5), 60).message)
    }

    @Test fun smoothScoreCountsHarshEventsAndEndsAfterLongStop() {
        val sc = SmoothScore()
        var t = 0L
        var odo = 100.0
        assertNull(sc.feed(s(t, speed = 40, rpm = 4000, thr = 30, gear = 4, odo = odo)))
        // 10 km at a steady 40 km/h, one harsh brake
        repeat(900) { t += 1000; odo += 40 / 3600.0; sc.feed(s(t, speed = 40, rpm = 4000, thr = 30, gear = 4, odo = odo)) }
        t += 1000; sc.feed(s(t, speed = 25, rpm = 3000, gear = 3, odo = odo))          // -15: harsh
        for (v in listOf(18, 11, 4)) { t += 1000; sc.feed(s(t, speed = v, rpm = 2000, gear = 2, odo = odo)) }   // gentle
        var done: RideSummary? = null
        while (done == null && t < 2_000_000) { t += 1000; done = sc.feed(s(t, speed = 0, rpm = 1300, gear = 0, odo = odo)) }
        assertNotNull(done)
        assertEquals(1, done!!.harshBrakes)
        assertEquals(10.0, done.distanceKm, 0.2)
        assertEquals(98, done.score)   // 4 points over 10 km
    }

    @Test fun smoothScoreIgnoresBurstArrival() {
        // readings 1 s apart on the bike, but two arrive 300 ms apart on the phone: not a harsh brake
        val sc = SmoothScore()
        sc.feed(s(0, speed = 30, rpm = 3000, gear = 3, odo = 0.0))
        sc.feed(s(1000, speed = 28, rpm = 2900, gear = 3, odo = 0.0))
        sc.feed(s(3000, speed = 25, rpm = 2800, gear = 3, odo = 0.0))
        sc.feed(s(3300, speed = 22, rpm = 2600, gear = 3, odo = 0.0))   // burst
        val r = sc.finish()!!
        assertEquals(0, r.harshBrakes)
    }

    @Test fun rideFuelAndMileage() {
        val sc = SmoothScore()
        var t = 0L; var odo = 0.0; var c = 65_000      // counter wraps during the ride
        sc.feed(s(t, speed = 40, rpm = 4000, thr = 30, gear = 4, odo = odo).copy(fuelCounter = c))
        // 10 km at 40 km/h burning 250 ml (40 km/l): ~278 µl per second
        repeat(900) { t += 1000; odo += 40 / 3600.0; c = (c + 278) and 0xFFFF; sc.feed(s(t, speed = 40, rpm = 4000, thr = 30, gear = 4, odo = odo).copy(fuelCounter = c)) }
        // 60 s idling at a signal: 70 µl/s
        repeat(60) { t += 1000; c = (c + 70) and 0xFFFF; sc.feed(s(t, speed = 0, rpm = 1300, gear = 0, odo = odo).copy(fuelCounter = c)) }
        val live = sc.liveFuel()!!
        assertEquals(254.4, live.usedMl, 0.5)
        assertEquals(4.2, live.idleMl, 0.1)
        val r = sc.finish()!!
        assertEquals(39.3, r.kmPerL!!, 0.5)
    }

    @Test fun rideBreakdown() {
        val b = RideBreakdown()
        var t = 0L
        // 60 s in 3rd at 3500 rpm, Urban, climbing 905 -> 903 hPa; then 30 s in 4th at 4500 rpm, Rain
        repeat(60) { i -> b.feed(s(t, speed = 30, rpm = 3500, gear = 3).copy(rainMode = false, baroHpa = if (i < 30) 905 else 903)); t += 1000 }
        repeat(30) { b.feed(s(t, speed = 36, rpm = 4500, gear = 4).copy(rainMode = true, baroHpa = 903)); t += 1000 }
        val r = b.result()
        assertEquals(59, r.gearSec[3]); assertEquals(30, r.gearSec[4])   // n readings = n-1 gaps
        assertEquals(59, r.rpmBandSec[2]); assertEquals(30, r.rpmBandSec[3])
        assertEquals(30, r.rainSec); assertEquals(0.3, r.rainKm, 0.05)
        assertTrue(r.climbM in 10..20)          // 2 hPa ≈ 17 m, smoothed
        assertEquals(942.0, RideBreakdown.altitudeM(905.0), 2.0)   // Bangalore is ~920 m
    }

    @Test fun healthAlertsFireOnce() {
        val a = HealthAlerts()
        assertEquals(listOf(HealthAlerts.Kind.LOW_FUEL), a.check(Telemetry(fuelRaw = 1), 0))
        assertTrue(a.check(Telemetry(fuelRaw = 1), 1000).isEmpty())
        assertTrue(a.check(Telemetry(fuelRaw = 4), 2000).isEmpty())
        assertEquals(listOf(HealthAlerts.Kind.LOW_FUEL), a.check(Telemetry(fuelRaw = 0), 3000))
        // running at 3000 rpm with 12.4 V for over 30 s: not charging
        assertTrue(a.check(Telemetry(rpm = 3000, batteryV = 12.4), 10_000).isEmpty())
        assertEquals(listOf(HealthAlerts.Kind.NOT_CHARGING), a.check(Telemetry(rpm = 3000, batteryV = 12.4), 41_000))
    }

    @Test fun streetNamesShortened() {
        assertEquals("BRIGADE RD", StreetText.short("Brigade Rd"))
        assertEquals("RESIDENCY R", StreetText.short("Residency Road").let { it })
        assertEquals("100 FEET RD", StreetText.short("100 Feet Road"))
        assertEquals("5TH CROSS", StreetText.short("5th Cross"))
        assertEquals("BRIGADE RD", StreetText.short("Brigade Rd (on the left)"))
    }
}
