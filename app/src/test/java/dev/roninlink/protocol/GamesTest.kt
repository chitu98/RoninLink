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
}
