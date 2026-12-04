package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeMenuWarmTest {
    private fun ModeGestures.run(vararg steps: Triple<Long, Int, Boolean?>): List<ModeGestures.Event> =
        steps.flatMap { (t, c, r) -> onSample(t, c, r) }

    @Test fun singlePressSwitchesModeOnce() {
        val g = ModeGestures(idleMs = 1200, longMs = 4000)
        val ev = g.run(
            Triple(0, 0, false), Triple(500, 3, false), Triple(800, 3, true), Triple(2500, 0, true),
            Triple(3000, 0, true), Triple(3800, 0, true),
        )
        assertEquals(listOf(ModeGestures.Event.Press, ModeGestures.Event.Single(modeChanged = true)), ev)
    }

    @Test fun doublePressMergedIntoOneLatchCountsByModeChanges() {
        val g = ModeGestures()
        // the bike latches "3" for ~2 s, so the second press only shows as a second Urban/Rain switch
        val ev = g.run(
            Triple(0, 0, false), Triple(500, 3, false), Triple(700, 3, true), Triple(1100, 3, false),
            Triple(2600, 0, false), Triple(4000, 0, false),
        )
        assertEquals(2, ev.count { it == ModeGestures.Event.Press })
        assertEquals(ModeGestures.Event.Double(modeChanged = false), ev.last())
    }

    @Test fun twoSeparateEdgesAreADouble() {
        val g = ModeGestures()
        val ev = g.run(
            Triple(0, 0, false), Triple(100, 3, true), Triple(600, 0, true), Triple(900, 3, false), Triple(1400, 0, false),
            Triple(3000, 0, false),
        )
        assertEquals(ModeGestures.Event.Double(modeChanged = false), ev.last())
    }

    @Test fun longHoldFiresOnceAndNoSingleAfter() {
        val g = ModeGestures(longMs = 2600)
        val ev = g.run(
            Triple(0, 0, false), Triple(1000, 3, false), Triple(3000, 3, false), Triple(5100, 3, false),
            Triple(6000, 0, false), Triple(9000, 0, false),
        )
        assertEquals(ModeGestures.Event.Press, ev.first())
        assertTrue(ev[1] is ModeGestures.Event.Long)
        assertEquals(2, ev.size)
    }

    @Test fun smartMenuPutsRingingAndNavFirst() {
        val rider = listOf("CALL", "PLAY_PAUSE", "NEXT", "NAV_INFO", "STOP_NAV", "SHARE_ETA", "FUEL", "TRIP")
        assertEquals(listOf("CALL", "PLAY_PAUSE", "NEXT", "FUEL", "TRIP"), MenuOrder.order(rider, false, false, false))   // SHARE ETA only with nav (4 Dec)
        val ring = MenuOrder.order(rider, ringing = true, navigating = true, music = true)
        assertEquals(listOf("ANSWER", "REJECT", "NAV_INFO", "SHARE_ETA", "FUEL", "STOP_NAV", "NEXT", "PLAY_PAUSE", "CALL", "TRIP"), ring)
        assertEquals(rider, MenuOrder.order(rider, false, true, true, smart = false))
    }

    @Test fun warmUpStagesFromColdStart() {
        val w = WarmUp()
        assertNull(w.feed(0, 0, 30, 27, 0))                          // ignition on: air 27 °C
        assertEquals(WarmUp.Stage.WARMING, w.feed(1000, 1650, 31, 26, 0)?.stage)
        assertNull(w.feed(20_000, 1640, 34, 26, 0))
        assertEquals(WarmUp.Stage.EASY, w.feed(42_000, 1600, 35, 26, 0)?.stage)   // 40 s idle at air > 25 °C
        assertNull(w.feed(60_000, 1600, 40, 26, 0))
        assertEquals(WarmUp.Stage.NORMAL, w.feed(300_000, 3000, 71, 30, 30)?.stage)
        assertEquals(WarmUp.Stage.WARM, w.feed(600_000, 3000, 81, 30, 40)?.stage)
        val sum = w.summary(600_000)!!
        assertTrue(sum, sum.startsWith("WARMUP air 27C start 31C to40 0m59s to70 4m59s to80 9m59s fastIdle 1650"))
    }

    @Test fun warmStartGetsNoGuide() {
        val w = WarmUp()
        assertNull(w.feed(0, 1500, 85, 40, 0))
        assertEquals(false, w.active)
        assertNull(w.summary(10_000))
    }

    @Test fun revMatchNeedsEngineRunningAndGentleTargetsWhenCool() {
        val g = RevMatch(rounds = 3, targets = listOf(3000, 5000), random = java.util.Random(1))
        g.start(0)
        assertEquals("START ENGINE", g.feed(Sample(1000, 0, 0, 0, 0, null), 45).message)
        assertEquals("WARM UP", g.feed(Sample(2000, 0, 1750, 0, 0, null), 45).message)   // fast idle still high
        val st = g.feed(Sample(3000, 0, 1500, 0, 0, null), 45)
        assertEquals(RevMatch.Phase.PLAYING, st.phase)
        assertEquals(3000, st.target)                                                    // <= 4000 below 60 °C
    }
}

class TripMeterTest {
    @Test fun countsTripBIncreaseAndWrap() {
        val m = TripMeter()
        assertEquals(0.0, m.feed(999.8, 98.4, 13999.0).km, 0.001)
        assertEquals(0.1, m.feed(999.9, 98.5, 14000.0).km, 0.001)
        // Trip A wraps in the frame (999.9 -> 0.0): not a reset
        val s = m.feed(0.0, 98.6, 14000.0)
        assertEquals(0.1, s.km, 0.001)
        assertNull(s.reset)
    }

    @Test fun reportsAResetAndKeepsCountingFromTheOther() {
        val m = TripMeter()
        m.feed(532.1, 98.0, 14000.0)
        val s = m.feed(0.0, 98.2, 14000.0)
        assertEquals(Triple("A", 532.1, 0.0), s.reset)
        assertEquals(0.2, s.km, 0.001)
    }

    @Test fun refuelNeedsAJumpThatHolds() {
        val r = RefuelDetect(minJump = 2, holdMs = 20_000)
        assertEquals(false, r.feed(0, 2, 30))
        assertEquals(false, r.feed(1000, 5, 0))
        assertEquals(false, r.feed(15_000, 5, 0))
        assertEquals(true, r.feed(21_000, 5, 0))
        assertEquals(false, r.feed(30_000, 5, 0))
    }
}

class TripCatchUpTest {
    @Test fun usesTripBWhenItAgreesWithOdo() {
        assertEquals(12.3, TripMeter.catchUp(98.5, 14000.0, 110.8, 14012.0), 0.001)
        assertEquals(5.0, TripMeter.catchUp(98.5, 14000.0, 0.0, 14005.0), 0.001)   // B was reset meanwhile: odometer
        assertEquals(0.0, TripMeter.catchUp(98.5, 14000.0, 99.0, 13990.0), 0.001)
    }
}

class MenuLearnTest {
    @Test fun eveningHomeMorningWork() {
        val m = MenuLearn()
        repeat(4) { m.record("PLACE:Work", 10); m.record("PLACE:Home", 19) }
        m.record("PLACE:Home", 18)
        val rider = listOf("STATUS", "CALL", "PLACE:Home", "PLACE:Work", "TRIP")
        assertEquals(listOf("PLACE:Work", "STATUS", "CALL", "PLACE:Home", "TRIP"), m.order(rider, 9))
        assertEquals(listOf("PLACE:Home", "STATUS", "CALL", "PLACE:Work", "TRIP"), m.order(rider, 18))
        assertEquals(rider, m.order(rider, 14))                                   // no habit at 2 pm
        val back = MenuLearn.decode(m.encode())
        assertEquals(m.order(rider, 18), back.order(rider, 18))
    }
}

class FuelTankTest {
    @Test fun fullFillChecksTheBikeAndTracksPartFills() {
        val t = FuelTank()
        // before: no fixed point, the gauge decides (4 bars ≈ 6.1 L, owner's manual)
        assertEquals(6.1, t.leftL(4)!!, 0.01)
        // full fill-up with 8 L: the tank held 6 L; at 43 km/l that is 258 km, the bike said 136
        val c = t.refuel(8.0, full = true, bikeDte = 136, appRange = 255.0, kmPerL = 43.0)!!
        assertEquals(6.0, c.trueLeftL, 0.001)
        assertEquals(-47.3, c.bikeErrorPct!!, 0.1)
        assertEquals(14.0, t.leftL(9)!!, 0.01)
        // use 3 L counted by the bike (counter in µl, wrapping at 65536), then a 2 L part fill
        var ctr = 60_000
        t.feed(ctr, 9, 1.0, null, null, null)
        repeat(3000) { ctr = (ctr + 1000) and 0xFFFF; t.feed(ctr, 9, 1.0, null, null, null) }
        assertEquals(11.0, t.leftL(null)!!, 0.01)
        t.refuel(2.0, full = false, bikeDte = null, appRange = null, kmPerL = null)
        assertEquals(13.0, t.leftL(null)!!, 0.01)
        assertTrue(t.exact)
        val back = FuelTank.decode(t.encode())
        assertEquals(13.0, back.leftL(null)!!, 0.01)
    }

    @Test fun lowFuelBlinkIsAFixedPoint() {
        val t = FuelTank()
        t.feed(null, 1, 1.0, null, null, null)
        val c = t.feed(null, 0, 1.0, 40, 70.0, 40.0)!!
        assertEquals(92.0, c.trueRangeKm!!, 0.01)
        assertEquals("reserve", t.fixedBy)
    }
}

class LineArbiterTest {
    @Test fun prioritiesDecideWhoGetsTheLine() {
        val P = LineArbiter.Priority.values().associateBy { it.name }
        // nothing showing: anything goes, except near a turn
        assertTrue(LineArbiter.canShow(P["SONG"]!!, null, nearTurn = false, callerShowing = false))
        assertEquals(false, LineArbiter.canShow(P["SONG"]!!, null, nearTurn = true, callerShowing = false))
        assertTrue(LineArbiter.canShow(P["ALERT"]!!, null, nearTurn = true, callerShowing = false))
        // the menu is not covered by a song or info, but an alert or another menu step may replace it
        assertEquals(false, LineArbiter.canShow(P["INFO"]!!, P["MENU"], nearTurn = false, callerShowing = false))
        assertTrue(LineArbiter.canShow(P["MENU"]!!, P["MENU"], nearTurn = false, callerShowing = false))
        // while a caller shows, only alerts and the menu (to answer / reject)
        assertEquals(false, LineArbiter.canShow(P["INFO"]!!, null, nearTurn = false, callerShowing = true))
        assertTrue(LineArbiter.canShow(P["MENU"]!!, null, nearTurn = false, callerShowing = true))
    }
}

class CleanTextTest {
    @Test fun symbolsTheClusterCannotDrawAreReplaced() {
        assertEquals("F.I.R. - Ep 406 - Full Episode", String(RoninTx.ascii("| F.I.R. | Ep 406 | Full Episode", 64), Charsets.US_ASCII))
        assertEquals("100 FEET RD / DOMLUR", String(RoninTx.ascii("100 FEET RD / DOMLUR", 64), Charsets.US_ASCII))
        assertEquals("<<< 60M", String(RoninTx.ascii("<<< 60M", 64), Charsets.US_ASCII))
        assertEquals("A B", String(RoninTx.ascii("A_[B]", 64), Charsets.US_ASCII))
    }
}

class BikeFinderTest {
    private fun frame(id: Int, vararg set: Pair<Int, Int>) = ByteArray(20).also { f ->
        f[0] = 0x5A; f[1] = id.toByte(); for ((i, v) in set) f[i] = v.toByte()
    }

    @Test fun switchFinderIgnoresBytesThatMoveWhenIdle() {
        val b = BikeFinder()
        b.startBaseline()
        // byte 10 flickers on its own (light sensor), byte 3 stays
        repeat(6) { k -> b.feed(frame(0x11, 10 to (k % 2) * 0x80, 3 to 0)) }
        b.startAction()
        repeat(6) { k -> b.feed(frame(0x11, 10 to (k % 2) * 0x80, 3 to if (k >= 2) 1 else 0)) }
        val r = b.switchResult()
        assertEquals(1, r.size)
        assertTrue(r[0], r[0].startsWith("5A11[3] 0→1"))
    }

    @Test fun valueFinderTriesScalings() {
        val b = BikeFinder()
        b.feed(frame(0x10, 7 to 32, 9 to 116))
        b.feed(frame(0x19, 13 to 0x1F, 14 to 0x1D))
        assertTrue(b.findValue(32.0).any { it.startsWith("5A10[7] = 32") })
        assertTrue(b.findValue(7965.0).any { it.startsWith("5A19[13..14] = 7965") })
    }
}

class Build20Test {
    @Test fun warmBarsFollowEngineTemperature() {
        assertEquals(0, ClusterSlots.warmBars(30)); assertEquals(1, ClusterSlots.warmBars(40))
        assertEquals(3, ClusterSlots.warmBars(72)); assertEquals(4, ClusterSlots.warmBars(85))
    }

    @Test fun refuelReminderKeepsThreeRidesPlusTwoLitres() {
        val rides = (1..10).map { Fuel.RideFuel(it.toLong(), 9.0, 200.0) }
        val (need, due) = Fuel.refuelNeeded(2.5, rides)
        assertEquals(2.6, need, 0.001); assertTrue(due)
        assertEquals(false, Fuel.refuelNeeded(3.0, rides).second)
    }

    @Test fun shareEtaOnlyWhileNavigatingUnlessAllowed() {
        val rider = listOf("SHARE_ETA", "TRIP")
        assertEquals(listOf("TRIP"), MenuOrder.order(rider, false, false, false))
        assertEquals(rider, MenuOrder.order(rider, false, false, false, shareEtaWithoutNav = true))
    }

    @Test fun newBytesFromTheBikeFinder() {
        fun frame(id: Int, vararg set: Pair<Int, Int>): ByteArray {
            val p = ByteArray(16); for ((i, v) in set) p[i - 2] = v.toByte()
            return Frame.xor(Frame.plain(Frame.START_A, id, p, withChecksum = true))
        }
        var t = Telemetry()
        t = t.merge(frame(0x11, 13 to 0x03, 2 to 0x10, 6 to 0x01))
        assertEquals(true, t.indicatorLeft); assertEquals(false, t.indicatorRight)
        assertEquals(true, t.sideStandDown); assertEquals(true, t.runFlag)
        t = t.merge(frame(0x19, 14 to 28))
        assertEquals(28, t.tripAvgKmh)
    }
}

class MenuPlanTest {
    private val base = listOf("STATUS", "CALL", "PLACE:Home", "PLACE:Work", "ASSIST", "TRIP", "ENGINE", "FUEL", "NEXT", "SMOOTH", "DASH")

    @Test fun stoppedShowsAllWithoutNextSongWhenNoMusic() {
        val (main, more) = MenuPlan.plan(base, MenuPlan.Now())
        assertEquals(base - "NEXT", main); assertTrue(more.isEmpty())
    }

    @Test fun movingShowsFiveWithMoreAndBoostsFirst() {
        val (main, more) = MenuPlan.plan(base, MenuPlan.Now(moving = true, warmingUp = true, fuelLow = true, lastPick = "PLACE:Work"))
        assertEquals(listOf("PLACE:Work", "ENGINE", "FUEL", "STATUS"), main)
        assertEquals(listOf("CALL", "PLACE:Home", "ASSIST", "TRIP", "SMOOTH", "DASH"), more)
    }

    @Test fun ringingStaysFirstAndJustStoppedBringsTripAndSmooth() {
        val (main, _) = MenuPlan.plan(listOf("ANSWER", "REJECT") + base, MenuPlan.Now(justStopped = true, music = true))
        assertEquals(listOf("ANSWER", "REJECT", "TRIP", "SMOOTH", "STATUS"), main.take(5))
    }
}
