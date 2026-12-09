package dev.roninlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Build0252Test {
    /** 9 Dec: 11 L logged as "full". Corrected to "added some": level before (reserve 2.3 L) + 11 L, minus what was used since. */
    @Test fun lastFillUpCorrectedKeepsWhatWasUsedSince() {
        val before = FuelTank().apply { refuel(null, true, null, null, null); consume(11.7) }   // ~2.3 L left, tracked
        val snapBefore = before.encode()
        val wrong = FuelTank.decode(snapBefore).apply { refuel(11.0, true, null, null, null) }
        assertEquals(14.0, wrong.levelL!!, 0.01)
        val now = FuelTank.decode(wrong.encode()).apply { consume(0.4) }                         // ridden since
        val used = now.countedL - wrong.countedL
        val fixed = FuelTank.decode(snapBefore).apply { refuel(11.0, false, null, null, null); consume(used) }
        assertEquals(2.3 + 11.0 - 0.4, fixed.levelL!!, 0.01)
    }

    @Test fun forgetAndAdd() {
        val t = FuelTank().apply { refuel(null, true, null, null, null) }
        t.addL(-2.0); assertEquals(12.0, t.levelL!!, 0.01)
        t.forgetLevel(); assertNull(t.levelL)
    }
}
