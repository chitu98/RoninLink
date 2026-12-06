package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NavTextTest {
    @Test fun streetNamesReadableFirst() {
        // 6 Dec 2026: "1 MN RD / P" read as gibberish
        assertEquals("1ST MAIN RD", StreetText.short("1st Main Rd / Paramahansa Yogananda Rd"))
        assertEquals("1ST MAIN RD", StreetText.full("1st Main Rd/Paramahansa Yogananda Rd"))
        assertEquals("1ST CRS RD", StreetText.short("1st Cross Rd"))
        assertEquals("100 FEET RD", StreetText.short("100 Feet Rd"))
        assertEquals("27TH MN RD", StreetText.short("27th Main Road"))   // "27TH MAIN RD" is 12
    }

    @Test fun nowOnlyBrieflyForAStepWithoutDistance() {
        val n = NavState(Maneuver.RIGHT, null, 8, "100 Feet Rd", "Turn right onto 100 Feet Rd")
        val cfg = RemoteConfig()
        assertEquals(Guidance.Line("> NOW", false),
            Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, null, n, 20, cfg, nowMs = 0, stepAgeMs = 1_000))
        val later = Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, null, n, 20, cfg, nowMs = 0, stepAgeMs = 30_000)
        assertNotEquals(turnArrows(n, cfg.textArrowBelowM), later?.text)
        assertEquals("100 FEET RD", later?.text)
    }

    @Test fun stepAgeFromTracker() {
        val t = RoadTracker()
        val a = NavState(Maneuver.RIGHT, null, 8, "100 Feet Rd", "Turn right onto 100 Feet Rd")
        t.update(a, 1_000); t.update(a, 5_000)
        assertEquals(9_000L, t.stepAgeMs(10_000))
        t.update(a.copy(street = "2nd Cross Rd"), 12_000)
        assertEquals(1_000L, t.stepAgeMs(13_000))
    }
}
