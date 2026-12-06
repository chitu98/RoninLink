package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

/** Strings below are real Google Maps notifications from the rider's rides (1 Dec 2026). */
class GuidanceTest {
    private val now: Calendar = Calendar.getInstance().apply { set(2026, 11, 1, 20, 10, 0) }
    private fun p(title: String, previous: NavState? = null, text: String? = null) =
        MapsParser.parse(title, text, "Arrive 8:27 pm", now, previous)!!

    @Test fun streetNamesFromTheRide() {
        assertEquals("Flyover", MapsParser.street("Keep left to take the flyover"))
        assertEquals("8th Main Rd", MapsParser.street("Turn left after Trysquare Flooring Pvt Ltd - Wooden Flooring Showroom Bangalore (on the left) onto 8th Main Rd/Nagsandra Rd"))
        assertEquals("Embassy Golf Links Rd", MapsParser.street("At the roundabout, continue straight to stay on Embassy Golf Links Rd"))
        assertEquals("Commissariat Rd", MapsParser.street("Turn right onto Commissariat Rd"))
        assertEquals("Victoria Rd", MapsParser.street("Slight left onto Victoria Rd"))
        assertEquals("Residency Rd", MapsParser.street("Head toward Residency Rd"))
        assertEquals("Brigade Cross Rd", MapsParser.street("Head east on Brigade Cross Rd"))
        assertEquals("Hosur Road", MapsParser.street("Turn right onto the ramp to Hosur Road"))
        assertEquals("", MapsParser.street("Make a U-turn"))
        assertEquals("FLYOVER", Guidance.nextName(p("2.1 km · Keep left to take the flyover")))
        assertEquals("8TH MAIN RD", StreetText.short(p("950 m · Turn left after Trysquare Flooring (on the left) onto 8th Main Rd/Nagsandra Rd").street))
    }

    @Test fun maneuversAndCodes() {
        val rb = p("600 m · At the roundabout, continue straight to stay on Embassy Golf Links Rd")
        assertEquals(Maneuver.RB_STRAIGHT, rb.maneuver); assertEquals(0x32, TurnCodes.of(rb.maneuver))
        assertEquals(0x18, TurnCodes.of(p("5.1 km · Make a U-turn").maneuver))
        val keep = p("2.1 km · Keep left to take the flyover")
        assertEquals(Maneuver.KEEP_LEFT, keep.maneuver); assertEquals(0x13, TurnCodes.of(keep.maneuver))
        assertEquals(0x02, TurnCodes.of(p("1.0 km · Slight left onto Victoria Rd").maneuver))
        assertEquals(0x05, TurnCodes.of(p("300 m · Slight right to stay on Mahatma Gandhi Rd").maneuver))
        assertEquals(0x01, TurnCodes.of(p("260 m · Sharp left onto Residency Rd").maneuver))
        assertEquals(Maneuver.LEFT, p("950 m · Turn left after Ferry Point Bakery (on the left) onto 8th Main Rd").maneuver)
        assertEquals(Maneuver.RB_RIGHT, p("200 m · At the roundabout, take the 3rd exit onto Hosur Rd").maneuver)
        assertEquals(Maneuver.RB_LEFT, p("200 m · At the roundabout, take the 1st exit onto Hosur Rd").maneuver)
        assertEquals(Maneuver.FORK_RIGHT, p("300 m · Keep right at the fork").maneuver)
        val arrive = p("Arriving", text = "at Home")
        assertEquals(Maneuver.ARRIVE, arrive.maneuver)
        TurnCodes.overrides = mapOf(Maneuver.UTURN to 0x29)
        assertEquals(0x29, TurnCodes.of(Maneuver.UTURN))
        TurnCodes.overrides = emptyMap()
    }

    @Test fun textArrows() {
        assertEquals("<<<<< 100M", turnArrows(p("100 m · Turn left onto Magrath Rd"), 100))
        assertEquals(">>> 50M", turnArrows(p("50 m · Turn right onto Magrath Rd"), 100))
        assertEquals("< 10M", turnArrows(p("10 m · Turn left onto Magrath Rd"), 100))
        assertEquals("< NOW", turnArrows(p("Turn left onto Magrath Rd"), 100))
        assertNull(turnArrows(p("150 m · Turn left onto Magrath Rd"), 100))
        assertNull(turnArrows(p("80 m · Turn left onto Magrath Rd"), 0))
    }

    @Test fun tensCountdownBelow100() {
        assertEquals(9, p("90 m · Turn left onto Magrath Rd").wireDistance("tens"))
        assertEquals(5, p("50 m · Turn left onto Magrath Rd").wireDistance("tens"))
        assertEquals(1, p("10 m · Turn left onto Magrath Rd").wireDistance("tens"))
        assertEquals(1, p("5 m · Turn left onto Magrath Rd").wireDistance("tens"))
        assertEquals(100, p("100 m · Turn left onto Magrath Rd").wireDistance("tens"))
        assertEquals(0, p("Turn left onto Magrath Rd").wireDistance("tens"))
    }

    @Test fun shortDistances() {
        assertEquals(100, p("60 m · Turn left onto Magrath Rd").wireDistance())
        assertEquals(60, p("60 m · Turn left onto Magrath Rd").wireDistance("exact"))
        assertEquals(130, p("130 m · Turn left onto Magrath Rd").wireDistance())   // no more rounding to 50 m
        assertEquals(0, p("Turn left onto Magrath Rd").wireDistance())
    }

    @Test fun textLineCurrentThenNext() {
        val t = RoadTracker()
        val a = p("1.0 km · Slight left onto Victoria Rd"); t.update(a)
        assertEquals(Guidance.Line("VICTORIA RD", false), Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, t.current, a, 30))
        val now = p("Slight left onto Victoria Rd", a); t.update(now)
        val far = p("2.0 km · Turn right onto Murugeshpalya Airport Wall Rd", now); t.update(far)
        assertEquals("Victoria Rd", t.current)
        // far away: the road you are on
        assertEquals(Guidance.Line("VICTORIA RD", false), Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, t.current, far, 30))
        // next-only mode, or near the turn: the next road, scrolling because it is long
        assertEquals(Guidance.Line("MURUGESHPALYA AIRPORT WALL RD", true), Guidance.line(Guidance.Mode.NEXT_ONLY, t.current, far, 30))
        val near = p("350 m · Turn right onto Murugeshpalya Airport Wall Rd", far)
        assertEquals(true, Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, t.current, near, 30)!!.scroll)
        // 600 m at 80 km/h is 27 s away: switch early
        val fast = p("600 m · Turn right onto Murugeshpalya Airport Wall Rd", far)
        assertEquals(true, Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, t.current, fast, 80)!!.scroll)
        // under 100 m: held still
        val noArrows = RemoteConfig(textArrowBelowM = 0)
        assertEquals(Guidance.Line("MURUGESHPAL", false), Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, t.current, p("80 m · Turn right onto Murugeshpalya Airport Wall Rd", far), 20, noArrows))
        val near80 = p("80 m · Turn right onto Murugeshpalya Airport Wall Rd", far)
        assertEquals(Guidance.Line(">>>> 80M", false), Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, t.current, near80, 20, nowMs = 0))
        assertEquals(Guidance.Line("MURUGESHPAL", false), Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, t.current, near80, 20, nowMs = 1500))
        assertEquals(Guidance.Line("U-TURN", false), Guidance.line(Guidance.Mode.NEXT_ONLY, null, p("200 m · Make a U-turn"), 20))
    }

    @Test fun sideIconHints() {
        assertNull(TurnHints.icons(null, 0))
        assertEquals(0 to 0, TurnHints.icons(p("2.0 km · Continue straight"), 0))
        assertEquals(0 to 0, TurnHints.icons(p("800 m · Turn left onto Magrath Rd"), 0))   // far: blank
        assertEquals(4 to 0, TurnHints.icons(p("400 m · Turn left onto Magrath Rd"), 0))
        assertEquals(2 to 0, TurnHints.icons(p("150 m · Turn left onto Magrath Rd"), 0))
        assertEquals(0 to 1, TurnHints.icons(p("90 m · Turn right onto Brigade Rd"), 0))
        assertEquals(0 to 4, TurnHints.icons(p("Turn right onto Brigade Rd"), 0))         // now: blinking
        assertEquals(0 to 0, TurnHints.icons(p("Turn right onto Brigade Rd"), 1000))
        assertEquals(4 to 0, TurnHints.icons(p("2.1 km · Keep left to take the flyover"), 0))   // lane: slow blink early
        assertEquals(0 to 0, TurnHints.icons(p("2.1 km · Keep left to take the flyover"), 2000))
        assertEquals(0 to 3, TurnHints.icons(p("300 m · Make a U-turn"), 0))               // India: U-turn swings right
    }

    @Test fun telemetryFromTodaysFrames() {
        // 1 Dec 20:03 frames: 5A11 with ride mode 0x61 (Urban), 5A19 with DTE 174
        var t = Telemetry().merge(Frame.parseHex("5A 11 EB EB E8 E9 EB FA EB 2F 6B EB EB DB E8 EB EB 8A 4D FF")!!)
        assertEquals(false, t.rainMode); assertEquals(3, t.infoPage)
        t = t.merge(Frame.parseHex("5A 19 EB EB EB CD B6 EB E8 CD EB EB 45 F4 F7 EB EB EB 1C FF")!!)
        assertEquals(174, t.dteKm)
    }

    @Test fun brightnessFrameMatchesTvsConnect() {
        assertEquals("5A F1 06 00 00 00 00 00 00 00 00 00 00 01 00 00 00 00 00 FF", Frame.hex(RoninTx.brightness(6)))
        assertEquals(0x20, RoninTx.status(now, flags16 = 0x20)[16].toInt())
    }

    @Test fun coachHints() {
        val c = Coach()
        fun s(at: Long, rpm: Int, thr: Int, gear: Int, odo: Double) = Sample(at, 40, rpm, thr, gear, odo)
        assertEquals(Coach.Kind.SWEET, c.feed(s(0, 3000, 20, 3, 100.000)))
        assertEquals(Coach.Kind.SWEET, c.feed(s(1000, 3200, 20, 3, 100.010)))
        assertEquals(Coach.Kind.SWEET, c.feed(s(2000, 5200, 20, 3, 100.020)))      // held 3 s
        assertEquals(Coach.Kind.SHIFT_UP, c.feed(s(3500, 5200, 20, 3, 100.030)))
        assertEquals(Coach.Kind.EASE, c.feed(s(4000, 5200, 80, 3, 100.035)))        // shows at once
        assertEquals(10, c.sweetMeters.toInt())
    }

    @Test fun arrowsOver200m() {
        assertEquals("<<<<< 200M", turnArrows(p("200 m · Turn left onto Magrath Rd"), 200))
        assertEquals(">>> 100M", turnArrows(p("100 m · Turn right onto Magrath Rd"), 200))
        assertEquals("< 30M", turnArrows(p("30 m · Turn left onto Magrath Rd"), 200))
        assertNull(turnArrows(p("250 m · Turn left onto Magrath Rd"), 200))
    }

    @Test fun arrivalSkipsHouseNumber() {
        assertEquals("Lake View Colony", arriveName("at 12/B, Lake View Colony, Sample Nagar, Townsville 500000"))
        assertEquals("Home", arriveName("at Home"))
        assertEquals("Phoenix Mall", arriveName("Phoenix Mall, Whitefield"))
        assertEquals("123 Main St", arriveName("at 123 Main St, Springfield"))
        assertEquals("Indiranagar", arriveName("#12, Indiranagar"))
    }

    @Test fun flyoverStaysOnTheLine() {
        val hint = "towards Sample Nagar / ಕನ್ನಡ / 100 Feet Rd / Sample Flyover"
        fun f(t: String) = MapsParser.parse(t, null, "Arrive 8:48 pm", now, null, streetHint = hint)!!
        val far = f("1.2 km · Keep left to take the flyover")
        assertEquals("FLYOVER", far.structure)
        assertEquals("Sample Nagar / 100 Feet Rd / Sample Flyover", far.street)   // other script dropped, no "/ /"
        assertNull(structureLine(far, 400))
        val near = f("90 m · Keep left to take the flyover")
        assertEquals("< FLYOVER", structureLine(near, 400))
        assertEquals(Guidance.Line("< FLYOVER", false), Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, "Old Rd", near, 30, RemoteConfig(), 1500))
        assertEquals(Guidance.Line("< FLYOVER", false), Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, "Old Rd", near, 30, RemoteConfig(), 0))
        assertEquals("SVC ROAD", MapsParser.structure("Keep right to take the service road"))
        assertEquals("UNDERPASS", MapsParser.structure("Continue straight to stay on the underpass"))
        assertNull(MapsParser.structure("Turn left onto Sample Flyover Rd"))
        assertNull(MapsParser.structure("Turn right onto 100 Feet Rd"))
    }
}
