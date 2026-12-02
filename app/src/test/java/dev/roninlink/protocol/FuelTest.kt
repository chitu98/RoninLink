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
