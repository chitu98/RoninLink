package dev.roninlink

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.protocol.ClusterSlots
import dev.roninlink.protocol.Maneuver
import dev.roninlink.protocol.NavState
import dev.roninlink.protocol.Telemetry
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Areas of the Ronin cluster, as laid out on the 1 Dec 2026 photo. Rects are in 0..1 units of the drawing. */
enum class ClusterArea(val title: String, val rect: Rect?) {
    CLOCK("Clock", Rect(0.33f, 0.15f, 0.67f, 0.25f)),
    SPEED("Speed", Rect(0.48f, 0.27f, 0.80f, 0.47f)),
    ODO("Odometer", Rect(0.30f, 0.48f, 0.78f, 0.57f)),
    GEAR("Gear", Rect(0.08f, 0.45f, 0.28f, 0.63f)),
    FUEL("Fuel gauge", Rect(0.78f, 0.42f, 0.92f, 0.72f)),
    MISSED("Missed-call number", Rect(0.30f, 0.595f, 0.42f, 0.665f)),
    MESSAGES("Message number", Rect(0.42f, 0.595f, 0.53f, 0.665f)),
    SIGNAL("Signal bars", Rect(0.53f, 0.595f, 0.62f, 0.665f)),
    BATTERY("Battery icon", Rect(0.62f, 0.595f, 0.75f, 0.665f)),
    ARROW("Turn arrow", Rect(0.30f, 0.665f, 0.41f, 0.80f)),
    DISTANCE("Distance to turn", Rect(0.41f, 0.735f, 0.52f, 0.80f)),
    ETA("ETA", Rect(0.52f, 0.665f, 0.75f, 0.80f)),
    BLUETOOTH("Bluetooth", Rect(0.19f, 0.66f, 0.30f, 0.77f)),
    MODE("Ride mode", Rect(0.32f, 0.82f, 0.62f, 0.90f)),
    RPM("RPM bar", null),          // the arc: hit-tested separately
}

private val Face = Color(0xFFE3E6E1)
private val Ink = Color(0xFF3C2C78)
private val Panel = Color(0xFFF2E6C6)
private val PanelInk = Color(0xFF5B3A16)
private val Amber = Color(0xFFE8A33D)

private fun hit(o: Offset, size: Size): ClusterArea? {
    val x = o.x / size.width; val y = o.y / size.height
    ClusterArea.entries.firstOrNull { it.rect?.contains(Offset(x, y)) == true }?.let { return it }
    val r = hypot(x - 0.5f, y - 0.5f)
    return if (r in 0.30f..0.46f && y < 0.55f) ClusterArea.RPM else null
}

@Composable
fun ClusterTab() {
    val ctx = LocalContext.current
    val t by RideHub.telemetry.collectAsState()
    val nav by RideHub.nav.collectAsState()
    val link by RideHub.link.collectAsState()
    val missed by RideHub.phoneMissed.collectAsState()
    val unread by RideHub.phoneUnread.collectAsState()
    val smooth by RideHub.smoothLive.collectAsState()
    var selected by remember { mutableStateOf<ClusterArea?>(null) }
    var refresh by remember { mutableStateOf(0) }     // bumps after a setting changes, so the drawing redraws
    val measurer = rememberTextMeasurer()

    // what the app currently puts in the four phone-panel slots (re-read when a setting changes)
    val settingsVersion = refresh
    val slotMissed = if (Prefs.missedByte(ctx) >= 2) ClusterSlots.value(Prefs.slotMissed(ctx), missed, smooth, t) else null
    val slotMsg = if (Prefs.msgByte(ctx) >= 2) ClusterSlots.value(Prefs.slotMsg(ctx), unread, smooth, t) else null
    val bars = when (Prefs.signalSource(ctx)) {
        ClusterSlots.SignalSource.PHONE -> 4
        ClusterSlots.SignalSource.COUNTDOWN -> ClusterSlots.countdownBars(nav?.distanceM) ?: 4
        ClusterSlots.SignalSource.EMPTY -> 0
    }
    val use24 = Prefs.use24h(ctx, DateFormat.is24HourFormat(ctx))

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Tap any part of the cluster", fontSize = 13.sp, color = Color.Gray)
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(1f).pointerInput(Unit) {
                detectTapGestures { o -> selected = hit(o, Size(size.width.toFloat(), size.height.toFloat())) }
            },
        ) {
            drawCluster(measurer, t, nav, link == Link.READY, slotMissed, slotMsg, bars, use24, selected)
        }
        selected?.let { AreaPanel(it, t, nav, onChanged = { refresh++ }) }
            ?: Text("Bike-controlled areas show live values; app-controlled areas can be customised.", fontSize = 13.sp)
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------- drawing

private fun DrawScope.u(x: Float, y: Float) = Offset(x * size.width, y * size.height)

private fun DrawScope.text(m: TextMeasurer, s: String, x: Float, y: Float, sizeSp: Float, color: Color, bold: Boolean = false, center: Boolean = true) {
    // sizes are designed for a 360 px wide drawing and scaled to the real width
    val style = TextStyle(fontSize = (sizeSp * size.width / 360f).toSp(), color = color, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    val r = m.measure(s, style)
    val p = u(x, y)
    drawText(r, topLeft = if (center) Offset(p.x - r.size.width / 2f, p.y - r.size.height / 2f) else Offset(p.x, p.y - r.size.height / 2f))
}

private fun DrawScope.drawCluster(
    m: TextMeasurer, t: Telemetry, nav: NavState?, connected: Boolean,
    slotMissed: Int?, slotMsg: Int?, bars: Int, use24: Boolean, selected: ClusterArea?,
) {
    val w = size.width
    // bezel and face
    drawCircle(Color(0xFF161616), radius = w * 0.5f, center = center)
    drawCircle(Face, radius = w * 0.45f, center = center)

    // RPM arc 0..12 (x1000) from lower left round to the right
    val start = 160f; val sweep = 220f
    val arcR = w * 0.39f
    val tl = Offset(center.x - arcR, center.y - arcR)
    drawArc(Color(0xFFBFC3BD), start, sweep, false, tl, Size(arcR * 2, arcR * 2), style = Stroke(w * 0.018f))
    val rpmFrac = ((t.rpm ?: 0) / 12000f).coerceIn(0f, 1f)
    if (rpmFrac > 0f) drawArc(Ink, start, sweep * rpmFrac, false, tl, Size(arcR * 2, arcR * 2), style = Stroke(w * 0.018f, cap = StrokeCap.Round))
    drawArc(Color(0xFF9B2335), start + sweep * 10 / 12f, sweep * 2 / 12f, false, tl, Size(arcR * 2, arcR * 2), style = Stroke(w * 0.018f))
    for (k in 0..12 step 2) {
        val a = Math.toRadians((start + sweep * k / 12f).toDouble())
        val lr = w * 0.335f
        text(m, "$k", 0.5f + (lr / w) * cos(a).toFloat(), 0.5f + (lr / w) * sin(a).toFloat(), 11f, Ink)
    }

    // clock
    val cal = Calendar.getInstance()
    val h = cal.get(Calendar.HOUR_OF_DAY).let { if (use24) it else (it % 12).let { x -> if (x == 0) 12 else x } }
    val clock = "%d:%02d".format(h, cal.get(Calendar.MINUTE)) + if (use24) "" else if (cal.get(Calendar.HOUR_OF_DAY) < 12) " AM" else " PM"
    text(m, clock, 0.5f, 0.2f, 20f, Ink)

    // speed, odometer, gear
    text(m, "${t.speedKmh ?: 0}", 0.62f, 0.37f, 60f, Ink, bold = true)
    text(m, "km/h", 0.75f, 0.42f, 11f, Ink, center = false)
    text(m, "ODO", 0.36f, 0.525f, 10f, Ink)
    text(m, t.odometerKm?.let { "%.0f km".format(it) } ?: "----- km", 0.6f, 0.525f, 18f, Ink)
    text(m, t.gear?.let { if (it == 0) "N" else "$it" } ?: "–", 0.18f, 0.53f, 34f, Ink, bold = true)
    text(m, "GEAR", 0.18f, 0.6f, 9f, Ink)

    // fuel bars (raw value, 0..7)
    val fuel = (t.fuelRaw ?: 0).coerceIn(0, 8)
    for (i in 0 until 8) {
        val y = 0.69f - i * 0.03f
        drawRoundRect(if (i < fuel) Ink else Color(0xFFC9CCC6), u(0.81f, y), Size(w * 0.06f, w * 0.018f), CornerRadius(2f))
    }
    text(m, "F", 0.885f, 0.47f, 9f, Ink); text(m, "E", 0.885f, 0.7f, 9f, Ink)

    // phone panel
    drawRoundRect(Panel, u(0.29f, 0.59f), Size(w * 0.47f, w * 0.215f), CornerRadius(w * 0.01f))
    text(m, "✆ " + (slotMissed?.toString() ?: "--"), 0.355f, 0.63f, 12f, PanelInk)
    text(m, "✉ " + (slotMsg?.toString() ?: "--"), 0.47f, 0.63f, 12f, PanelInk)
    for (i in 0 until 4) {   // signal bars
        val bh = w * (0.008f + i * 0.007f)
        drawRect(if (i < bars) PanelInk else Color(0xFFD9CCAA), Offset(w * (0.555f + i * 0.014f), w * 0.645f - bh), Size(w * 0.009f, bh))
    }
    drawRoundRect(PanelInk, u(0.65f, 0.618f), Size(w * 0.07f, w * 0.026f), CornerRadius(2f), style = Stroke(2f))

    // arrow, distance, ETA
    if (nav != null) {
        drawTurn(nav.maneuver, u(0.355f, 0.705f), w * 0.07f)
        text(m, "${nav.distanceM ?: 0}m", 0.465f, 0.77f, 13f, PanelInk)
        val eta = nav.etaMin?.let { Calendar.getInstance().apply { add(Calendar.MINUTE, it) } }
        val etaText = eta?.let { e ->
            val hh = e.get(Calendar.HOUR_OF_DAY).let { if (use24) it else (it % 12).let { x -> if (x == 0) 12 else x } }
            "ETA-%d:%02d".format(hh, e.get(Calendar.MINUTE))
        } ?: "ETA --:--"
        text(m, etaText, 0.635f, 0.7f, 13f, PanelInk)
        if (!use24 && eta != null) text(m, if (eta.get(Calendar.HOUR_OF_DAY) < 12) "AM" else "PM", 0.68f, 0.77f, 11f, PanelInk)
    } else {
        text(m, "no navigation", 0.52f, 0.73f, 11f, PanelInk.copy(alpha = 0.5f))
    }

    // bluetooth and ride mode
    text(m, "BT", 0.245f, 0.715f, 13f, if (connected) Color(0xFF2D5BD3) else Color.Gray)
    drawRoundRect(Ink, u(0.33f, 0.835f), Size(w * 0.28f, w * 0.05f), CornerRadius(4f))
    text(m, when (t.rainMode) { true -> "RAIN"; false -> "URBAN"; null -> "MODE" }, 0.47f, 0.86f, 12f, Color.White)

    // selection outline
    selected?.rect?.let { r ->
        drawRoundRect(Amber, u(r.left, r.top), Size(w * r.width, w * r.height), CornerRadius(6f), style = Stroke(w * 0.008f))
    }
    if (selected == ClusterArea.RPM) drawArc(Amber, start, sweep, false, tl, Size(arcR * 2, arcR * 2), style = Stroke(w * 0.006f))
}

/** Generic turn arrow (left/right/straight/U-turn) drawn in a box of side [s] centred at [c]. */
private fun DrawScope.drawTurn(mn: Maneuver, c: Offset, s: Float) {
    val dir = when (mn) {
        Maneuver.LEFT, Maneuver.SLIGHT_LEFT, Maneuver.SHARP_LEFT, Maneuver.KEEP_LEFT, Maneuver.EXIT_LEFT -> -1f
        Maneuver.RIGHT, Maneuver.SLIGHT_RIGHT, Maneuver.SHARP_RIGHT, Maneuver.KEEP_RIGHT, Maneuver.EXIT_RIGHT, Maneuver.ROUNDABOUT -> 1f
        else -> 0f
    }
    val stroke = Stroke(s * 0.18f, cap = StrokeCap.Square)
    val p = Path()
    if (mn == Maneuver.UTURN) {
        p.moveTo(c.x + s * 0.25f, c.y + s * 0.5f); p.lineTo(c.x + s * 0.25f, c.y - s * 0.2f)
        p.quadraticBezierTo(c.x, c.y - s * 0.6f, c.x - s * 0.25f, c.y - s * 0.2f); p.lineTo(c.x - s * 0.25f, c.y + s * 0.2f)
        drawPath(p, PanelInk, style = stroke)
        val head = Path().apply { moveTo(c.x - s * 0.45f, c.y + s * 0.1f); lineTo(c.x - s * 0.05f, c.y + s * 0.1f); lineTo(c.x - s * 0.25f, c.y + s * 0.4f); close() }
        drawPath(head, PanelInk); return
    }
    if (dir == 0f) {
        p.moveTo(c.x, c.y + s * 0.5f); p.lineTo(c.x, c.y - s * 0.2f)
        drawPath(p, PanelInk, style = stroke)
        val head = Path().apply { moveTo(c.x - s * 0.25f, c.y - s * 0.15f); lineTo(c.x + s * 0.25f, c.y - s * 0.15f); lineTo(c.x, c.y - s * 0.5f); close() }
        drawPath(head, PanelInk); return
    }
    p.moveTo(c.x - dir * s * 0.15f, c.y + s * 0.5f); p.lineTo(c.x - dir * s * 0.15f, c.y - s * 0.15f); p.lineTo(c.x + dir * s * 0.15f, c.y - s * 0.15f)
    drawPath(p, PanelInk, style = stroke)
    val head = Path().apply {
        moveTo(c.x + dir * s * 0.15f, c.y - s * 0.4f); lineTo(c.x + dir * s * 0.15f, c.y + s * 0.1f); lineTo(c.x + dir * s * 0.5f, c.y - s * 0.15f); close()
    }
    drawPath(head, PanelInk)
}

// ---------------------------------------------------------------- info + customisation

@Composable
private fun AreaPanel(a: ClusterArea, t: Telemetry, nav: NavState?, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val svc = RideService.instance
    val ready by RideHub.link.collectAsState()
    val canSend = ready == Link.READY && svc != null
    val probing by RideHub.probing.collectAsState()

    val (owner, status, about) = when (a) {
        ClusterArea.CLOCK -> Triple("App", "Confirmed", "Set by the app when it connects and every minute (more often when a number display shows live data).")
        ClusterArea.SPEED -> Triple("Bike", "Read-only", "Shown by the bike. Now: ${t.speedKmh ?: "–"} km/h.")
        ClusterArea.ODO -> Triple("Bike", "Read-only", "Odometer and trips are the bike's. Now: ${t.odometerKm ?: "–"} km · trip A ${t.tripAKm ?: "–"} · trip B ${t.tripBKm ?: "–"}.")
        ClusterArea.GEAR -> Triple("Bike", "Read-only", "Gear position from the bike. Now: ${t.gear?.let { if (it == 0) "N" else "$it" } ?: "–"}.")
        ClusterArea.FUEL -> Triple("Bike", "Read-only", "Fuel gauge from the bike. The app reads ${t.fuelRaw ?: "–"} (bars).")
        ClusterArea.RPM -> Triple("Bike", "Read-only", "Engine speed from the bike. Now: ${t.rpm ?: "–"} rpm.")
        ClusterArea.MODE -> Triple("Bike", "Read-only", "Ride mode is set on the bike with the MODE button. Now: ${when (t.rainMode) { true -> "Rain"; false -> "Urban"; null -> "–" }}.")
        ClusterArea.BLUETOOTH -> Triple("Bike", "Status", "Lit while a phone is connected. Link now: $ready.")
        ClusterArea.MISSED, ClusterArea.MESSAGES -> Triple(
            "App", if (Prefs.missedByte(ctx) >= 2) "Customisable" else "Needs a 30 s test",
            "A 2-digit number display (0–99). TVS uses them for missed calls and unread messages; you can show anything that fits.",
        )
        ClusterArea.SIGNAL -> Triple("App", "Customisable", "Four bars, normally phone signal. Can count down to the next turn instead.")
        ClusterArea.BATTERY -> Triple("App", "Customisable", "Normally the phone's battery. Can show the bike's battery health instead, or hide both the battery and signal icons.")
        ClusterArea.ARROW -> Triple("App", "Confirmed (right arrow)", "Turn arrow from Google Maps. Now: ${nav?.maneuver?.label ?: "no navigation"}. Other arrow shapes are still being mapped.")
        ClusterArea.DISTANCE -> Triple("App", "Confirmed", "Metres to the next turn from Google Maps, rounded to 50 m above 100 m.")
        ClusterArea.ETA -> Triple("App", "Confirmed", "The app sends minutes to arrival; the cluster adds them to its clock and shows the arrival time.")
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(a.title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Controlled by: $owner · $status", fontSize = 12.sp, color = if (owner == "App") Amber else Color.Gray)
            Text(about, fontSize = 14.sp)

            when (a) {
                ClusterArea.CLOCK -> {
                    var use24 by remember { mutableStateOf(Prefs.use24h(ctx, DateFormat.is24HourFormat(ctx))) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = use24, onCheckedChange = { use24 = it; Prefs.setUse24h(ctx, it); svc?.sendStatus(); onChanged() })
                        Spacer(Modifier.padding(4.dp)); Text("24-hour clock")
                    }
                }
                ClusterArea.MISSED, ClusterArea.MESSAGES -> {
                    val identified = Prefs.missedByte(ctx) >= 2 || Prefs.msgByte(ctx) >= 2
                    if (!identified || probing) ProbeHelper(canSend, probing, onChanged)
                    if (identified && !probing) {
                        val isMissed = a == ClusterArea.MISSED
                        var cur by remember(a) { mutableStateOf(if (isMissed) Prefs.slotMissed(ctx) else Prefs.slotMsg(ctx)) }
                        Text("Show here:", fontSize = 13.sp)
                        Choices(ClusterSlots.Source.entries.map { it.label }, ClusterSlots.Source.entries.indexOf(cur)) { i ->
                            cur = ClusterSlots.Source.entries[i]
                            if (isMissed) Prefs.setSlotMissed(ctx, cur) else Prefs.setSlotMsg(ctx, cur)
                            RideHub.log("CLUSTER ${a.name} shows ${cur.name}")
                            svc?.sendStatus(); onChanged()
                        }
                        Text(
                            "Phone count = ${if (isMissed) "missed calls" else "unread message notifications"} on the phone. " +
                                "Live values update every 10 s.",
                            fontSize = 12.sp, color = Color.Gray,
                        )
                        OutlinedButton(onClick = { Prefs.setSlotBytes(ctx, -1, -1); onChanged() }) { Text("Redo the 30 s test") }
                    }
                }
                ClusterArea.SIGNAL -> {
                    var cur by remember { mutableStateOf(Prefs.signalSource(ctx)) }
                    Choices(ClusterSlots.SignalSource.entries.map { it.label }, ClusterSlots.SignalSource.entries.indexOf(cur)) { i ->
                        cur = ClusterSlots.SignalSource.entries[i]; Prefs.setSignalSource(ctx, cur)
                        RideHub.log("CLUSTER SIGNAL shows ${cur.name}"); svc?.sendStatus(); onChanged()
                    }
                    Text("Turn countdown: 4 bars over 400 m, 3 over 200 m, 2 over 100 m, 1 over 50 m, 0 at the turn.", fontSize = 12.sp, color = Color.Gray)
                }
                ClusterArea.BATTERY -> {
                    var cur by remember { mutableStateOf(Prefs.batterySource(ctx)) }
                    Choices(ClusterSlots.BatterySource.entries.map { it.label }, ClusterSlots.BatterySource.entries.indexOf(cur)) { i ->
                        cur = ClusterSlots.BatterySource.entries[i]; Prefs.setBatterySource(ctx, cur)
                        RideHub.log("CLUSTER BATTERY shows ${cur.name}"); svc?.sendStatus(); onChanged()
                    }
                    Text("Bike battery: 4 bars charging (14 V+), 3 full (12.6 V+), 2, 1, 0 below 12 V. Now ${t.batteryV ?: "–"} V.", fontSize = 12.sp, color = Color.Gray)
                }
                ClusterArea.ARROW, ClusterArea.DISTANCE, ClusterArea.ETA -> {
                    Button(enabled = canSend && !RideHub.labBusy.value, onClick = { svc?.labNav(0x03, 350, 1, "Turn right", 10) }) {
                        Text("Show a test turn for 10 s")
                    }
                }
                ClusterArea.BLUETOOTH -> {
                    OutlinedButton(onClick = { RideService.start(ctx, RideService.ACTION_CONNECT, Prefs.address(ctx)) }) { Text("Reconnect") }
                }
                else -> {}
            }
        }
    }
}

/** One-time test to find which status byte feeds each number display. */
@Composable
private fun ProbeHelper(canSend: Boolean, probing: Boolean, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val numbers = listOf(11, 22, 33, 44)
    var missedPick by remember { mutableStateOf<Int?>(null) }
    var msgPick by remember { mutableStateOf<Int?>(null) }
    Text("Find out which number display is which (30 s):", fontWeight = FontWeight.Bold, fontSize = 13.sp)
    Text("1. Tap Start. For 30 s the bike shows test numbers (11, 22, 33 or 44) next to the two icons.\n2. Pick the number you see next to each icon, then Save.", fontSize = 13.sp)
    Button(enabled = canSend && !probing, onClick = { RideService.instance?.startProbe(30) }) {
        Text(if (probing) "Showing test numbers…" else "Start")
    }
    Text("Next to ✆ (missed calls):", fontSize = 13.sp)
    Choices(numbers.map { "$it" } + "none", numbers.indexOf(missedPick).let { if (it < 0 && missedPick == 0) 4 else it }) { i ->
        missedPick = if (i < 4) numbers[i] else 0
    }
    Text("Next to ✉ (messages):", fontSize = 13.sp)
    Choices(numbers.map { "$it" } + "none", numbers.indexOf(msgPick).let { if (it < 0 && msgPick == 0) 4 else it }) { i ->
        msgPick = if (i < 4) numbers[i] else 0
    }
    Button(enabled = missedPick != null && msgPick != null, onClick = {
        val mb = missedPick?.let { ClusterSlots.byteForProbeNumber(it) } ?: -1
        val sb = msgPick?.let { ClusterSlots.byteForProbeNumber(it) } ?: -1
        Prefs.setSlotBytes(ctx, mb, sb)
        RideHub.log("PROBE result: missed=$missedPick (byte $mb) messages=$msgPick (byte $sb)")
        RideService.instance?.sendStatus(); onChanged()
    }) { Text("Save") }
}

/** Simple single-choice buttons, three per row. */
@Composable
private fun Choices(options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.chunked(3).forEachIndexed { row, chunk ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chunk.forEachIndexed { col, label ->
                    val i = row * 3 + col
                    if (i == selected) Button(onClick = { onPick(i) }) { Text(label, fontSize = 12.sp) }
                    else OutlinedButton(onClick = { onPick(i) }) { Text(label, fontSize = 12.sp) }
                }
            }
        }
    }
}
