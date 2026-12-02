package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

/** Frames below are real notifications from the Ronin (29 Nov 2026 ride, 4 May 2026 parked). */
class ProtocolTest {
    private fun f(s: String) = Frame.parseHex(s)!!

    @Test fun decodesRideFrame() {
        // parked, 30 Nov: odometer 13965.0 km
        val t = Telemetry().merge(f("5A 10 EB E9 CA 69 ED F7 CE 9F EB EB EB CE EB EB EB EB FB FF"))
        assertEquals(1, t.framesOk)
    }

    @Test fun decodesMayParkedFrames() {
        var t = Telemetry()
        t = t.merge(f("5A-10-EB-EA-28-29-E9-EB-CE-9F-EB-EB-EB-CE-EB-EB-EB-EB-A4-FF"))
        t = t.merge(f("5A-18-EB-EB-EB-EB-EB-A4-A6-E8-6F-96-EB-EB-EB-EB-EB-EB-06-FF"))
        assertEquals(11565.0, t.odometerKm!!, 0.01)
        assertEquals(2, t.fuelRaw)
        assertEquals(39, t.intakeC)
        assertEquals(37, t.engineC)
        assertEquals(900, t.baroHpa)
        assertEquals(12.5, t.batteryV!!, 0.01)
    }

    @Test fun rejectsBadChecksumAndIdleFrames() {
        assertNull(Frame.decodeFromBike(f("5A-10-EB-EA-28-29-E9-EB-CE-9F-EB-EB-EB-CE-EB-EB-EB-EB-A5-FF")))
        assertNull(Frame.decodeFromBike(ByteArray(20)))
    }

    @Test fun navFrameRoundTrips() {
        val wire = TxOptions().encode(RoninTx.nav(400, 0, 0x25, 1), needsChecksum = true)
        val plain = Frame.decodeFromBike(wire)
        assertNotNull(plain)
        assertEquals(0x01, plain!![2].toInt() and 0xFF)
        assertEquals(0x90, plain[3].toInt() and 0xFF)
        assertEquals(0x25, plain[9].toInt() and 0xFF)
    }

    @Test fun statusFrameLayout() {
        val cal = Calendar.getInstance().apply { set(2026, 10, 29, 20, 11, 6) }
        val s = RoninTx.status(cal, use24h = true, batteryPercent = 85, signalBars = 5)
        assertEquals("5B 4A 54 00 00 00 14 0B 06 11 00 00 1D 0B 1A 00 00 00 00 FF", Frame.hex(s))
    }

    @Test fun parsesMapsNotifications() {
        val now = Calendar.getInstance().apply { set(2026, 10, 29, 20, 16, 0) }
        val a = MapsParser.parse("400 m · Turn right onto the ramp to Hosur Road", null, "Arrive 8:21 pm", now)!!
        assertEquals(Maneuver.EXIT_RIGHT, a.maneuver); assertEquals(400, a.distanceM); assertEquals(5, a.etaMin)
        val b = MapsParser.parse("1.2 km · Turn left onto 4th Cross", null, null, now)!!
        assertEquals(Maneuver.LEFT, b.maneuver); assertEquals(1200, b.distanceM)
        val c = MapsParser.parse("50 m · Hosur Road", null, null, now, previous = b)!!
        assertEquals(Maneuver.LEFT, c.maneuver); assertEquals(50, c.distanceM)
        assertEquals(Maneuver.ARRIVE, MapsParser.parse("Arriving", null, null, now)!!.maneuver)
    }

    @Test fun callerMarquee() {
        assertEquals(listOf("Rahul"), RoninTx.marquee("Rahul", 10))
        val steps = RoninTx.marquee("+91 Chitransh Sharma", 10)   // "Chitransh Sharma", 16 chars
        assertEquals(7, steps.size)
        assertEquals("Chitransh ", steps.first())
        assertEquals("hitransh S", steps[1])
        assertEquals("nsh Sharma", steps.last())
    }

    @Test fun dropsCharactersTheClusterCannotShow() {
        assertEquals("Maa", String(RoninTx.ascii("まぁ Maa", 16), Charsets.US_ASCII))
        assertEquals("Turn right", String(RoninTx.ascii("Turn right", 16), Charsets.US_ASCII))
    }

    @Test fun statusVoiceFlag() {
        val cal = Calendar.getInstance().apply { set(2026, 11, 1, 11, 0, 0) }
        assertEquals(1, RoninTx.status(cal, voiceAssist = true)[16].toInt())
        assertEquals(0, RoninTx.status(cal)[16].toInt())
    }

    @Test fun distanceJumpEndsPreviousTurn() {
        val now = Calendar.getInstance()
        val u = MapsParser.parse("Make a U-turn", null, null, now)!!
        val after = MapsParser.parse("550 m · One81 R&D technologies", null, null, now, previous = u)!!
        assertEquals(Maneuver.STRAIGHT, after.maneuver)
        val left = MapsParser.parse("300 m · Turn left onto 1st Main Rd", null, null, now)!!
        assertEquals(Maneuver.LEFT, MapsParser.parse("250 m · 1st Main Rd", null, null, now, previous = left)!!.maneuver)
    }

    @Test fun clusterSlots() {
        val cal = Calendar.getInstance().apply { set(2026, 11, 1, 11, 15, 0) }
        val f = RoninTx.status(cal, extra = ClusterSlots.PROBE)
        assertEquals(11, f[3].toInt()); assertEquals(22, f[10].toInt()); assertEquals(33, f[15].toInt()); assertEquals(44, f[5].toInt())
        assertEquals(10, ClusterSlots.byteForProbeNumber(22))
        assertEquals(3, ClusterSlots.countdownBars(350)); assertEquals(0, ClusterSlots.countdownBars(40))
        assertEquals(4, ClusterSlots.bikeBatteryLevel(14.4)); assertEquals(3, ClusterSlots.bikeBatteryLevel(12.6))
        assertEquals(99, ClusterSlots.value(ClusterSlots.Source.ENGINE_C, 0, null, Telemetry(engineC = 120)))
    }

    @Test fun englishOnlyNames() {
        assertEquals("Maa", RoninTx.englishOnly("\u307e\u3041 Maa"))
        assertEquals("Tanaka", RoninTx.englishOnly("\u7530\u4e2d Tanaka"))
        assertEquals("", RoninTx.englishOnly("\u307e\u3041"))
        assertEquals("", RoninTx.englishOnly("123"))
    }

    @Test fun chainReminder() {
        val ok = Maintenance.chain(14_100.0, 14_000.0, 250)
        assertEquals(150.0, ok.remainingKm, 0.01); assertNull(ok.clusterText())
        assertEquals("CHAIN 10KM", Maintenance.chain(14_240.0, 14_000.0, 250).clusterText())
        assertEquals("CLEAN CHAIN", Maintenance.chain(14_260.0, 14_000.0, 250).clusterText())
    }

    @Test fun fuelCounterDecoded() {
        // 1 Dec 2026 frame: 5A18 with counter bytes
        val t = Telemetry().merge(f("5A-18-EB-EB-EB-EB-EB-A4-A6-E8-6F-96-EB-EB-EB-EB-EB-EB-06-FF"))
        assertEquals(0, t.fuelCounter)
    }

    @Test fun distanceProbeVariants() {
        val v = DistanceProbe.variants(45)
        assertEquals(17, v.size)
        fun u(f: ByteArray, i: Int) = f[i].toInt() and 0xFF
        v.forEachIndexed { i, x ->
            assertEquals(i + 1, u(x.frame, 5))                               // ETA marks the variant
            assertEquals(Frame.checksum(x.frame), u(x.frame, 18))
        }
        assertEquals(45, u(v[0].frame, 3)); assertEquals(1, u(v[0].frame, 14))
        assertEquals(3, u(v[2].frame, 14))
        assertEquals(0, u(v[4].frame, 10)); assertEquals(2, u(v[7].frame, 11))
        assertEquals(0x45, u(v[8].frame, 3))                                 // BCD
        assertEquals(450, (u(v[9].frame, 2) shl 8) or u(v[9].frame, 3))
        assertEquals(45, u(v[10].frame, 8))                                  // remaining
        assertEquals(1, u(v[15].frame, 17))
        assertEquals(145, u(v[16].frame, 3))
    }

    @Test fun rideModeByte() {
        // 5A11 with byte 17 = 0x41 (Urban) and 0x43 (Rain), built from a plain frame
        fun frame(mode: Int): ByteArray {
            val p = Frame.plain(0x5A, 0x11, ByteArray(16).also { it[15] = mode.toByte() })
            return Frame.xor(p)
        }
        assertEquals(false, Telemetry().merge(frame(0x41)).rainMode)
        assertEquals(true, Telemetry().merge(frame(0x43)).rainMode)
    }
}
