package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareIntervalTest {
    @Test fun automatic() {
        assertEquals(10_000L, ShareInterval.ms("AUTO", true, false, 30_000))     // riding
        assertEquals(10_000L, ShareInterval.ms("AUTO", false, true, -1))         // navigating
        assertEquals(60_000L, ShareInterval.ms("AUTO", true, false, 600_000))    // parked, connected
        assertEquals(300_000L, ShareInterval.ms("AUTO", false, false, -1))       // bike not connected
    }

    @Test fun fixed() {
        assertEquals(20_000L, ShareInterval.ms("20", false, false, -1))
        assertEquals(300_000L, ShareInterval.ms("300", true, true, 0))
        assertEquals(5_000L, ShareInterval.ms("1", true, true, 0))
    }
}
