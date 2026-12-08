package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Build0226Test {
    private val all = listOf("ENGINE", "STATUS", "TRIP", "CALL", "PLACE:Home", "PLACE:Work", "ASSIST", "DASH", "PLAY_PAUSE", "NEXT", "REPORT")

    @Test fun morningWhileWarming() {
        // 7 Dec 11:00: the menu showed ENGINE, STATUS, CALL, HOME, MORE and WORK hid under MORE
        val (main, more) = MenuSlots.plan(all, MenuSlots.DEFAULT, MenuSlots.Ctx(hour = 10, warmingUp = true))
        assertEquals(listOf("ENGINE", "PLACE:Work", "CALL", "PLAY_PAUSE"), main)
        assertEquals(listOf("STATUS", "TRIP", "PLACE:Home", "ASSIST", "DASH", "REPORT"), more)
    }

    @Test fun eveningWarmAndMusic() {
        val (main, _) = MenuSlots.plan(all, MenuSlots.DEFAULT, MenuSlots.Ctx(hour = 19, music = true))
        assertEquals(listOf("ENGINE", "PLACE:Home", "CALL", "NEXT"), main)   // warm: the learned first item
    }

    @Test fun navigatingAndRinging() {
        val l = listOf("ANSWER", "REJECT", "NAV_INFO", "ENGINE", "CALL", "PLAY_PAUSE", "STOP_NAV")
        val (main, more) = MenuSlots.plan(l, MenuSlots.DEFAULT, MenuSlots.Ctx(hour = 9, navigating = true, ringing = true))
        assertEquals(listOf("ANSWER", "REJECT", "ENGINE", "NAV_INFO", "CALL", "PLAY_PAUSE"), main)
        assertEquals(listOf("STOP_NAV"), more)
    }

    @Test fun dashRound() {
        assertEquals(listOf("ENG 54C", "RIDE 8.3KM", "RIDE 41KM/L", "LIVE 52KM/L", "USED 202ML", "COST RS 26"),
            DashPages.pages(8.3, 41.0, 52.0, 202.0, 127.0, 54, warming = true))
        assertEquals(listOf("RIDE 30.0KM", "USED 1.2L", "COST RS 152"), DashPages.pages(30.0, null, 0.0, 1200.0, 127.0, 90, warming = false))
        // 0.23.2: Smooth score is the last page (TRIP and SMOOTH merged into DASH)
        val p = DashPages.pages(12.4, 42.0, null, 290.0, 103.0, 90, warming = false, smooth = 88)
        assertEquals(listOf("RIDE 12.4KM", "RIDE 42KM/L", "USED 290ML", "COST RS 30", "SMOOTH 88"), p)
        p.forEach { assertTrue(it, it.length <= 11) }
    }

    @Test fun queueKeepsNewestPerPriorityAndExpires() {
        val q = LineQueue(keepMs = 1_000)
        q.add("EASY <4000", 8, LineArbiter.Priority.GUIDE, 0)
        q.add("NO REDLINE", 8, LineArbiter.Priority.GUIDE, 100)
        q.add("LOW FUEL", 6, LineArbiter.Priority.ALERT, 200)
        assertEquals("LOW FUEL", q.take(500)?.text)
        assertEquals("NO REDLINE", q.take(600)?.text)
        assertNull(q.take(700))
        q.add("X", 1, LineArbiter.Priority.GUIDE, 0)
        assertNull(q.take(5_000))
    }

    @Test fun answerVariants() {
        assertEquals(0x20, IButtonAnswer.steps("A").first().second)
        assertEquals(0x50, IButtonAnswer.steps("b").first().second)
        assertEquals(3, IButtonAnswer.steps("C").size)
    }
}
