package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FuelTest {
    private val h = 3_600_000L
    private fun fill(t: Long, odo: Double, full: Boolean = true, l: Double? = null, type: String = "Petrol") =
        Fuel.Refuel(t * h, odo, full, l, type, 103.0)

    @Test fun sinceRefuelMeasuredAndEstimated() {
        val refuels = listOf(fill(0, 14000.0))
        // 40 km measured on rides (1 L), 10 km more on the odometer without the app
        val rides = listOf(Fuel.RideFuel(1 * h, 30.0, 750.0), Fuel.RideFuel(2 * h, 10.0, 250.0), Fuel.RideFuel(-1 * h, 5.0, 100.0))
        val s = Fuel.since(refuels, rides, 14050.0)!!
        assertEquals(50.0, s.km, 1e-6)
        assertEquals(40.0, s.kmPerL!!, 1e-6)
        assertEquals(0.25, s.estimatedL, 1e-6)
        assertEquals(1.25, s.usedL, 1e-6)
        assertEquals(12.75, s.leftL!!, 1e-6)
        assertEquals(510.0, s.rangeKm!!, 1e-6)
    }

    @Test fun partialFillHasNoTankLevel() {
        val s = Fuel.since(listOf(fill(0, 100.0, full = false, l = 3.0)), emptyList(), 120.0, fallbackKmPerL = 40.0)!!
        assertNull(s.leftL)
        assertEquals(0.5, s.usedL, 1e-6)
    }

    @Test fun tankToTankAndByType() {
        val refuels = listOf(fill(0, 1000.0, type = "Petrol"), fill(10, 1400.0, l = 10.0, type = "Power"), fill(20, 1840.0, l = 10.0, type = "petrol"))
        val p = Fuel.periods(refuels)
        assertEquals(listOf(40.0, 44.0), p.map { it.kmPerL })
        val t = Fuel.byType(refuels, emptyList())
        assertEquals(40.0, t["PETROL"]!!, 1e-6)
        assertEquals(44.0, t["POWER"]!!, 1e-6)
    }

    @Test fun barsFromTheManual() {
        assertEquals(3.2, Fuel.litresFromBars(1), 1e-6)
        assertEquals(6.1, Fuel.litresFromBars(4), 1e-6)
        assertEquals(11.5, Fuel.litresFromBars(9), 1e-6)
        assertEquals(4.167, Fuel.litresFromBars(2), 0.01)
    }

    @Test fun calibrationLearnsFromFills() {
        val c = Fuel.Calibration().learn(10.0, 9.0)
        assertEquals(10.0 / 9.0, c.counterScale, 1e-6)
        assertEquals(1, c.fills)
        assertEquals(c, c.learn(0.5, 9.0))           // ignored: too little
    }

    @Test fun rangeFromBarsAndTracking() {
        val rides = listOf(Fuel.RideFuel(1 * h, 40.0, 1000.0))     // 40 km/l
        assertEquals(6.1 * 40, Fuel.range(null, 4, rides)!!.km, 1e-6)
        // tracking says 12.75 L left but 4 bars (~6.1 L): kept within 1.5 L of the gauge
        val s = Fuel.since(listOf(fill(0, 14000.0)), rides, 14050.0)!!
        assertEquals(7.6, Fuel.range(s, 4, rides)!!.leftL, 1e-6)
        assertNull(Fuel.range(null, 4, emptyList()))
    }

    @Test fun dteHonesty() {
        assertEquals(1.2, Fuel.dteRatio(listOf(Triple(10.0, 200, 188)))!!, 1e-6)
        assertNull(Fuel.dteRatio(listOf(Triple(5.0, 200, 194))))
    }

    @Test fun noRefuelNoStatus() = assertNull(Fuel.since(emptyList(), emptyList(), 100.0))
}

class TimelineTest {
    @Test fun slicesAndGrades() {
        val t = TimelineTracker(15_000)
        var pts = 0.0
        for (i in 0 until 30) {          // 30 s at 1 sample/s: smooth then a harsh brake in the second slice
            if (i == 20) pts += 4.0
            t.feed(Sample(i * 1000L, if (i < 15) 40 else 30, 3000, 20, 3, null), pts)
        }
        val s = t.result(pts)
        assertEquals(2, s.size)
        assertEquals(Slice.Grade.GOOD, s[0].grade)
        assertEquals(Slice.Grade.BAD, s[1].grade)
        assertEquals(3, s[0].gear)
        assertEquals(Slice(0, 900, 1, 0.0, 0).grade, Slice.Grade.STOPPED)
    }
}

class MirrorTest {
    @Test fun decodesWhatWeSend() {
        var m = Mirror()
        m = m.onSent(RoninTx.nav(9, 31, 0x03, 4), 1000)
        assertEquals(0x03, m.navCode); assertEquals(9, m.navDist); assertEquals(31, m.navEta); assertEquals(4, m.navStage)
        m = m.onSent(RoninTx.message("BRIGADE RD"), 1500)
        assertEquals("BRIGADE RD", m.text)
        assertEquals("09m", Mirror.distanceText(9)); assertEquals("300m", Mirror.distanceText(300)); assertEquals("1.5km", Mirror.distanceText(1500))
        assertEquals("12:26" to false, Mirror.eta(2, 26, true, 600))
        assertEquals("11:29" to false, Mirror.eta(10, 58, false, 31))
    }
}
