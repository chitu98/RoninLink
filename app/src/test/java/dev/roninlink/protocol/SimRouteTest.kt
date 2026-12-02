package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class SimRouteTest {
    private val now: Calendar = Calendar.getInstance().apply { set(2026, 11, 2, 20, 30, 0) }

    @Test fun instructions() {
        assertEquals("Turn right onto Sample Rd", SimRoute.instruction(SimRoute.Leg("turn", "right", "Sample Rd", 300.0), "X"))
        assertEquals("Keep left to take the flyover", SimRoute.instruction(SimRoute.Leg("fork", "slight left", "Sample Flyover", 900.0), "X"))
        assertEquals("At the roundabout, take the 3rd exit onto Lake Rd", SimRoute.instruction(SimRoute.Leg("roundabout", "left", "Lake Rd", 200.0, 3), "X"))
        assertEquals("Make a U-turn", SimRoute.instruction(SimRoute.Leg("turn", "uturn", "", 100.0), "X"))
        assertNull(SimRoute.instruction(SimRoute.Leg("new name", "straight", "Other Rd", 100.0), "X"))
    }

    @Test fun routeSamplesParse() {
        val legs = listOf(
            SimRoute.Leg("depart", null, "Start Rd", 450.0),
            SimRoute.Leg("turn", "right", "Sample Rd", 1200.0),
            SimRoute.Leg("fork", "slight left", "Sample Flyover", 300.0),
            SimRoute.Leg("arrive", "right", "", 0.0),
        )
        val steps = SimRoute.steps(legs, "Sample Place")
        assertEquals("450 m · Turn right onto Sample Rd", steps[1].title)
        assertTrue(steps.any { it.title == "1.2 km · Keep left to take the flyover" })
        assertEquals("Arriving", steps.last().title)
        // everything goes through the real parser
        var prev: NavState? = null
        val parsed = steps.drop(1).map { s -> MapsParser.parse(s.title, s.text, "Arrive 8:48 pm", now, prev, s.street, s.remainingM)!!.also { prev = it } }
        assertEquals(Maneuver.ARRIVE, parsed.last().maneuver)
        assertEquals("FLYOVER", parsed.first { it.raw.contains("flyover") }.structure)
    }

    @Test fun replayFromLog() {
        val log = """
            20:33:20 MAPS title=[Starting navigation…] text=[] sub=[] big=[] icon=none street=[] left=-
            20:33:24 MAPS title=[2.0 km · Keep left to take the flyover] text=[] sub=[Arrive 8:48 pm] big=[] icon=3cf4afbe street=[towards Sample Nagar] left=6142
            20:33:25 MAPS title=[2.0 km · Keep left to take the flyover] text=[] sub=[Arrive 8:48 pm] big=[] icon=3cf4afbe street=[towards Sample Nagar] left=6130
            20:33:32 FROM BIKE 5A 10 EB
            20:33:32 MAPS title=[1.9 km · Keep left to take the flyover] text=[] sub=[Arrive 8:48 pm] big=[] icon=3cf4afbe street=[towards Sample Nagar] left=6050
            20:36:12 MAPS title=[Arriving] text=[at Sample Place] sub=[] big=[] icon=none street=[] left=-
        """.trimIndent()
        val trips = LogReplay.trips(log.lineSequence())
        assertEquals(1, trips.size)
        assertEquals(3, trips[0].steps.size)       // the repeated 2.0 km update is dropped
        assertEquals("towards Sample Nagar", trips[0].steps[0].street)
        assertEquals(6142, trips[0].steps[0].remainingM)
    }
}
