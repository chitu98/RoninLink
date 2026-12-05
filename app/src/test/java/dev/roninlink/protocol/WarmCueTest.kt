package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WarmCueTest {
    @Test fun blinksWhileWarming() {
        assertEquals(1, ClusterSlots.warmCue(0, true, 40, null))          // stage 1 ...
        assertEquals(2, ClusterSlots.warmCue(2_000, true, 40, null))      // ... one bar more 2 s later
        assertEquals(4, ClusterSlots.warmCue(2_000, true, 79, null))      // never above 4
        assertEquals(0, ClusterSlots.warmCue(0, true, 24, null))
    }

    @Test fun steadyFourForAMinuteThenNormal() {
        assertEquals(4, ClusterSlots.warmCue(10_000, false, 82, 0))
        assertEquals(4, ClusterSlots.warmCue(59_999, false, 82, 0))
        assertNull(ClusterSlots.warmCue(60_000, false, 82, 0))
        assertNull(ClusterSlots.warmCue(10_000, false, 82, null))
    }

    @Test fun warmUpRemembersWhenItGotWarm() {
        val w = WarmUp()
        w.feed(0, 0, 25, 25, 0)
        w.feed(1_000, 1500, 25, 25, 0)
        w.feed(400_000, 1500, 81, 25, 0)
        assertEquals(400_000L, w.warmAtMs())
        assertEquals(399L, w.secondsTo(WarmUp.WARM_C))
    }

    @Test fun modeResetIgnoresTheOldSessionsMode() {
        val g = ModeGestures()
        g.onSample(0, 0, true)                 // old session: Rain
        g.reset(false)                         // new connection: the bike says Urban
        val ev = g.onSample(1_000, 0, false) + g.tick(5_000)
        assertTrue(ev.toString(), ev.isEmpty())
    }
}
