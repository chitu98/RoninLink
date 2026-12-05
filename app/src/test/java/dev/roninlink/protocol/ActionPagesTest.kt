package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionPagesTest {
    @Test fun mmss() { assertEquals("6M57S", ActionPages.mmss(417)); assertEquals("0M05S", ActionPages.mmss(5)) }

    @Test fun engineWarmingShowsTimeSinceStart() {
        assertEquals(listOf("ENGINE 54C", "EASY <4000", "UP 4M10S"), ActionPages.engine(54, 2200, 250, null))
    }

    @Test fun engineWarmShowsWarmUpTime() {
        // 5 Dec ride: 24 C start, 80 C after 6m57s
        assertEquals(listOf("ENGINE 82C", "FULLY WARM", "WARM 6M57S"), ActionPages.engine(82, 3000, 600, 417))
    }

    @Test fun engineHotStartNoTime() {
        assertEquals(listOf("ENGINE 95C", "FULLY WARM"), ActionPages.engine(95, 1400, null, null))
        assertEquals(listOf("ENGINE ?"), ActionPages.engine(null, 0, null, null))
    }

    @Test fun tripAndStatusFit() {
        val t = ActionPages.trip(3.3, 32.4, 102.0, 88, 1234.0, null)
        assertEquals(listOf("RIDE 3.3KM", "32KM/L", "USED 102ML", "SMOOTH 88", "LONG 1234KM"), t)
        assertEquals(listOf("NO RIDE YET"), ActionPages.trip(null, null, null, null, null, null))
        val s = ActionPages.status("12:54", 210.0, 4, null, "13:20")
        assertEquals(listOf("12:54", "RANGE 210KM", "FUEL 4 BARS", "ETA 13:20"), s)
        (t + s).forEach { assertTrue(it, it.length <= ActionPages.WIDTH) }
    }

    @Test fun smoothPages() {
        assertEquals(listOf("SMOOTH 90", "ALL SMOOTH"), ActionPages.smooth(90, 0, 0, 0))
        assertEquals(listOf("SMOOTH 70", "BRAKES 2", "JERKS 1"), ActionPages.smooth(70, 2, 0, 1))
    }
}
