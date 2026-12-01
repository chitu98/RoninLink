package dev.roninlink.protocol

/**
 * Live values decoded from the bike. Null = not received yet.
 * Byte positions below are frame indexes (0 = start byte) after unscrambling.
 * "Verified" = checked against a real ride (29 Nov 2026) or parked capture (4 May 2026).
 */
data class Telemetry(
    val speedKmh: Int? = null,        // 5A10 [2]                 verified
    val odometerKm: Double? = null,   // 5A10 [3..5] / 10         verified
    val fuelRaw: Int? = null,         // 5A10 [6]  bars? (7 near-full, 2 low)  to confirm against the gauge
    val avgSpeedKmh: Int? = null,     // 5A10 [7]                 plausible
    val topSpeedKmh: Int? = null,     // 5A10 [9]                 plausible
    val throttleRaw: Int? = null,     // 5A10 [10]                plausible
    val rpm: Int? = null,             // 5A10 [16..17]            verified (rpm/speed ratio per gear)
    val gear: Int? = null,            // 5A11 [5] low nibble, 0 = neutral   verified
    val intakeC: Int? = null,         // 5A18 [7] - 40            verified (cold bike = ambient)
    val engineC: Int? = null,         // 5A18 [8] - 40            verified
    val baroHpa: Int? = null,         // 5A18 [9..10]             verified (905 hPa in Bangalore)
    val batteryV: Double? = null,     // 5A18 [11] / 10           verified (12.5 off, 14.4 running)
    val tripAKm: Double? = null,      // 5A19 [5..6] / 10         plausible (rises 1 per 100 m)
    val tripBKm: Double? = null,      // 5A19 [8..9] / 10         plausible
    /** 5A18 [16..17]: fuel used, microlitres, wraps at 65 535. Matches 39–42 km/l on two rides (1 Dec 2026). */
    val fuelCounter: Int? = null,
    /** 5A11 [17]: 0x41 Urban, 0x43 Rain (rider's test 1 Dec 2026). null = unknown value. */
    val rainMode: Boolean? = null,
    val framesOk: Long = 0,
    val framesBad: Long = 0,
    val lastFrameAt: Long = 0,
    /** Time of the last 5A 10 frame (speed / rpm), about once per second. */
    val lastSpeedFrameAt: Long = 0,
) {
    /** Merge one raw notification from the bike. */
    fun merge(raw: ByteArray, now: Long = System.currentTimeMillis()): Telemetry {
        val f = Frame.decodeFromBike(raw)
        if (f == null) {
            val start = if (raw.isNotEmpty()) raw[0].toInt() and 0xFF else 0
            // all-zero idle frames and 5B frames are not errors
            return if (start == Frame.START_A) copy(framesBad = framesBad + 1) else this
        }
        fun u(i: Int) = f[i].toInt() and 0xFF
        fun u16(i: Int) = (u(i) shl 8) or u(i + 1)
        val base = copy(framesOk = framesOk + 1, lastFrameAt = now)
        return when (u(1)) {
            0x10 -> base.copy(
                lastSpeedFrameAt = now,
                speedKmh = u(2),
                odometerKm = ((u(3) shl 16) or (u(4) shl 8) or u(5)) / 10.0,
                fuelRaw = u(6),
                avgSpeedKmh = u(7),
                topSpeedKmh = u(9),
                throttleRaw = u(10),
                rpm = u16(16),
            )
            0x11 -> base.copy(
                gear = u(5) and 0x0F,
                rainMode = when (u(17)) { 0x41 -> false; 0x43 -> true; else -> rainMode },
            )
            0x18 -> base.copy(
                intakeC = u(7) - 40,
                engineC = u(8) - 40,
                baroHpa = u16(9),
                batteryV = u(11) / 10.0,
                fuelCounter = u16(16),
            )
            0x19 -> base.copy(tripAKm = u16(5) / 10.0, tripBKm = u16(8) / 10.0)
            else -> base
        }
    }
}
