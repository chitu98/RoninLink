package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Build0240Test {
    @Test fun hotEngineOncePerHeatUp() {
        val h = HotEngine()
        assertFalse(h.feed(0, 105, 1500))
        assertTrue(h.feed(1_000, 110, 1500))
        assertFalse(h.feed(2_000, 112, 1500))                 // once
        assertFalse(h.feed(3_000, 99, 1500))                  // cooled: armed again
        assertFalse(h.feed(4_000, 111, 1500))                 // but not within 10 min
        assertTrue(h.feed(11 * 60_000L, 111, 1500))
        val off = HotEngine()
        assertFalse(off.feed(0, 115, 0))                      // engine off (heat soak after the ride): no alert
    }

    @Test fun warmUpSpokenFromEasy() {
        assertNull(WarmUp.spoken(WarmUp.Stage.WARMING, null))
        assertEquals("Ready to ride gently, under 4000 rpm.", WarmUp.spoken(WarmUp.Stage.EASY, null))
        assertEquals("Engine warm after 6 minutes 56.", WarmUp.spoken(WarmUp.Stage.WARM, 416))
    }

    @Test fun dashUsedFromTenMl() {
        // 8 Dec 11:00:16: "USED 2ML" right after the start
        assertEquals(listOf("RIDE 0.1KM"), DashPages.pages(0.1, null, null, 2.0, 103.0, 40, warming = false))
        assertEquals(listOf("USED 12ML", "COST RS 1"), DashPages.pages(null, null, null, 12.0, 103.0, 40, warming = false))
    }

    @Test fun enginePageHotAt110() {
        assertEquals("FULLY WARM", ActionPages.engine(108, 1500, null, null)[1])
        assertEquals("ENGINE HOT", ActionPages.engine(110, 1500, null, null)[1])
    }
}
