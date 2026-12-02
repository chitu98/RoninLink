package dev.roninlink

import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.accent
import dev.roninlink.ui.theme.muted
import dev.roninlink.ui.theme.cardColors
import dev.roninlink.ui.theme.cardBorder
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.protocol.Guidance
import dev.roninlink.protocol.MapsParser
import dev.roninlink.protocol.Mirror
import dev.roninlink.protocol.NavState
import dev.roninlink.protocol.Telemetry
import dev.roninlink.protocol.TurnCodes
import dev.roninlink.protocol.TurnHints
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

private val Face = Color(0xFFF2F2F0)
private val Ink = Color(0xFF2B2530)
private val Purple = Color(0xFF7A4FA0)
private val Dim = Color(0xFFD9D6DC)
private val Matrix = Color(0xFF5B4A3E)

/**
 * Cluster tab (rider 2 Dec 2026, option A): a replica of the Ronin's connected cluster laid out like the owner's
 * manual (p. 46–47) and the rider's photos, showing the bike's own data plus exactly what the app sent: arrow,
 * distance as the cluster draws it, ETA, text line, phone icons. "Preview" plays a sample route through the same
 * logic the ride uses, on this screen only.
 */
@Composable
fun ClusterTab() {
    val t by RideHub.telemetry.collectAsState()
    val link by RideHub.link.collectAsState()
    val sent by RideHub.mirror.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var preview by remember { mutableStateOf<Preview.Frame?>(null) }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(250) } }
    LaunchedEffect(playing) {
        if (!playing) { preview = null; return@LaunchedEffect }
        for (f in Preview.frames()) { preview = f; delay(Preview.STEP_MS) }
        playing = false
    }
    val tm = rememberTextMeasurer()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val shown = preview?.let { it.mirror to it.telemetry } ?: (sent to t)
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) { drawCluster(tm, shown.second, shown.first, if (preview != null) preview!!.now else now) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!playing) Button(shape = Corner, onClick = { playing = true }) { Text("Preview a route") } else OutlinedButton(shape = Corner, onClick = { playing = false }) { Text("Stop preview") }
        }
        preview?.let { Text(it.caption, fontSize = 13.sp, color = accent) }
        Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Link", fontWeight = FontWeight.Bold)
                val age = if (t.lastFrameAt > 0) (now - t.lastFrameAt) / 1000.0 else null
                Text(
                    "%s · last bike frame %s · frames %d ok / %d bad · we send %.1f writes/s".format(
                        link.name, age?.let { "%.1f s ago".format(it) } ?: "–", t.framesOk, t.framesBad, sent.writesPerSecond(now),
                    ), fontSize = 13.sp,
                )
                Text(
                    "Sent: arrow %s · text \"%s\" · signal %d / battery %d bars · missed %d · messages %d".format(
                        sent.navCode?.let { "%02X".format(it) } ?: "–", sent.text, sent.signal, sent.battery, sent.missed, sent.sms,
                    ), fontSize = 12.sp, color = muted,
                )
            }
        }
        Text(
            "Speed, rpm, gear, odometer and fuel bars come from the bike. The panel under them shows what RoninLink sent. " +
                "The cluster itself rotates its ride time / AVG SPEED there when nothing is sent.",
            fontSize = 12.sp, color = muted,
        )
    }
}

// ------------------------------------------------------------------ drawing

private fun DrawScope.at(x: Float, y: Float) = Offset(x * size.width, y * size.height)

private fun DrawScope.txt(
    tm: TextMeasurer, s: String, x: Float, y: Float, sp: Float, color: Color = Ink,
    bold: Boolean = false, mono: Boolean = false, align: Int = 0,          // -1 left, 0 centre, 1 right
) {
    val px = sp * size.width / 360f
    val style = TextStyle(
        color = color, fontSize = (px / density / fontScale).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
    )
    val r = tm.measure(s, style)
    val left = when (align) { -1 -> x * size.width; 1 -> x * size.width - r.size.width; else -> x * size.width - r.size.width / 2f }
    drawText(r, topLeft = Offset(left, y * size.height - r.size.height / 2f))
}

private fun DrawScope.polar(cx: Float, cy: Float, r: Float, deg: Float): Offset {
    val a = Math.toRadians(deg.toDouble())
    return Offset(cx + (r * cos(a)).toFloat(), cy - (r * sin(a)).toFloat())
}

private fun DrawScope.drawCluster(tm: TextMeasurer, t: Telemetry, s: Mirror, now: Long) {
    val w = size.width
    val c = Offset(w / 2, w / 2)
    // bezel and face
    drawCircle(Color(0xFF151515), radius = w * 0.5f, center = c)
    drawCircle(Face, radius = w * 0.415f, center = c)

    // rpm arc 0..12 (×1000) from lower left over the top to the upper right, red from 10
    val rpm = (t.rpm ?: 0).coerceIn(0, 12_000)
    for (i in 0..60) {
        val v = i * 200
        val deg = 200f - 170f * v / 12_000f
        val major = v % 2000 == 0
        val outer = polar(c.x, c.y, w * 0.405f, deg)
        val inner = polar(c.x, c.y, w * (if (major) 0.365f else 0.38f), deg)
        val lit = v <= rpm && rpm > 0
        drawLine(
            when { lit && v >= 10_000 -> Color(0xFFD64541); lit -> Purple; v >= 10_000 -> Color(0xFFE8B4B0); else -> Dim },
            inner, outer, strokeWidth = w * (if (major) 0.008f else 0.006f),
        )
        if (major) {
            val p = polar(c.x, c.y, w * 0.335f, deg)
            txt(tm, "${v / 1000}", p.x / w, p.y / w, 13f, Ink)
        }
    }
    txt(tm, "x1000", 0.84f, 0.36f, 10f, Ink, bold = true); txt(tm, "RPM", 0.84f, 0.39f, 10f, Ink, bold = true)

    // clock (what we sent) top centre
    if (s.statusAt > 0) {
        txt(tm, "%d:%02d".format(s.hour, s.minute), 0.5f, 0.19f, 26f, Ink, mono = true)
        s.pm?.let { txt(tm, if (it) "PM" else "AM", 0.62f, 0.2f, 10f, Ink, bold = true) }
    }

    // speed and gear
    txt(tm, "${t.speedKmh ?: 0}", 0.66f, 0.42f, 74f, Purple, bold = true, align = 1)
    txt(tm, "km/h", 0.74f, 0.47f, 13f, Ink, bold = true)
    txt(tm, t.gear?.let { if (it == 0) "N" else "$it" } ?: "–", 0.2f, 0.56f, 52f, if (t.gear == 0) Color(0xFF3DBE6B) else Purple, bold = true)
    txt(tm, "GEAR", 0.2f, 0.62f, 11f, Purple, bold = true)

    // odometer line (the bike's info page: ODO, TRIP A, TRIP B, DTE)
    val (label, value) = when (t.infoPage) {
        1 -> "TRIP A" to t.tripAKm?.let { "%.1f".format(it) }
        2 -> "TRIP B" to t.tripBKm?.let { "%.1f".format(it) }
        3 -> "DTE" to t.dteKm?.toString()
        else -> "ODO" to t.odometerKm?.let { "%.0f".format(it) }
    }
    txt(tm, label, 0.36f, 0.555f, 11f, Purple, bold = true)
    txt(tm, value ?: "–", 0.71f, 0.55f, 26f, Ink, mono = true, align = 1)
    txt(tm, "km", 0.75f, 0.56f, 11f, Ink, bold = true)

    // fuel gauge: 9 bars on the lower right arc
    val bars = (t.fuelRaw ?: 0).coerceIn(0, 9)
    for (i in 0 until 9) {
        val deg = -40f + i * 6.5f
        drawLine(if (i < bars) Purple else Dim, polar(c.x, c.y, w * 0.34f, deg), polar(c.x, c.y, w * 0.39f, deg), strokeWidth = w * 0.012f)
    }
    txt(tm, "F", 0.86f, 0.53f, 11f, Ink, bold = true); txt(tm, "E", 0.79f, 0.75f, 11f, Ink, bold = true)

    // dot-matrix panel
    val panelTop = 0.635f; val panelBottom = 0.8f
    drawRect(Color(0xFFE9E6E2), at(0.25f, panelTop), Size(w * 0.5f, w * (panelBottom - panelTop)))
    val nav = s.navShown(now)
    // top row: our text line, else the phone icons (missed calls, messages, signal, battery)
    when {
        s.callerShown(now) -> txt(tm, "☎ " + s.caller.take(10), 0.27f, panelTop + 0.025f, 14f, Matrix, mono = true, align = -1)
        s.textShown(now) -> txt(tm, s.text.take(11), 0.27f, panelTop + 0.025f, 15f, Matrix, mono = true, bold = true, align = -1)
        else -> {
            txt(tm, "✕%02d".format(s.missed.coerceIn(0, 99)), 0.27f, panelTop + 0.025f, 12f, Matrix, mono = true, align = -1)
            txt(tm, "✉%02d".format(s.sms.coerceIn(0, 99)), 0.39f, panelTop + 0.025f, 12f, Matrix, mono = true, align = -1)
            bars(this, 0.56f, panelTop + 0.035f, s.signal)
            battery(this, 0.66f, panelTop + 0.025f, s.battery)
        }
    }
    if (nav) {
        drawArrow(tm, s.navCode!!, Offset(w * 0.32f, w * (panelTop + 0.1f)), w * 0.05f)
        val (eta, pm) = Mirror.eta(if (s.hour == 0) 12 else s.hour, s.minute, s.pm ?: false, s.navEta)
        txt(tm, "ETA-$eta", 0.73f, panelTop + 0.075f, 13f, Matrix, mono = true, bold = true, align = 1)
        txt(tm, Mirror.distanceText(s.navDist), 0.40f, panelTop + 0.13f, 15f, Matrix, mono = true, bold = true, align = -1)
        txt(tm, if (pm) "PM" else "AM", 0.73f, panelTop + 0.13f, 12f, Matrix, mono = true, bold = true, align = 1)
    } else {
        txt(tm, "⏱ ride", 0.33f, panelTop + 0.09f, 11f, Matrix, mono = true)
        txt(tm, "AVG SPEED", 0.6f, panelTop + 0.09f, 12f, Matrix, mono = true, bold = true)
        txt(tm, "${t.avgSpeedKmh ?: 0}km/h", 0.6f, panelTop + 0.135f, 13f, Matrix, mono = true, bold = true)
    }

    // Bluetooth and ride mode
    txt(tm, "BT", 0.2f, 0.7f, 12f, if (RideHub.link.value == Link.READY) Purple else Dim, bold = true)
    val modePath = Path().apply {
        moveTo(w * 0.18f, w * 0.82f); lineTo(w * 0.47f, w * 0.82f); lineTo(w * 0.44f, w * 0.865f); lineTo(w * 0.22f, w * 0.865f); close()
    }
    drawPath(modePath, Purple)
    txt(tm, if (t.rainMode == true) "RAIN" else "URBAN", 0.33f, 0.843f, 14f, Color.White, bold = true)
}

private fun bars(d: DrawScope, x: Float, y: Float, n: Int) = with(d) {
    for (i in 0 until 4) {
        val h = size.width * 0.008f * (i + 1)
        drawRect(if (i < n) Matrix else Dim, Offset(size.width * (x + i * 0.012f), size.width * y - h), Size(size.width * 0.008f, h))
    }
}

private fun battery(d: DrawScope, x: Float, y: Float, n: Int) = with(d) {
    val w = size.width
    drawRect(Matrix, Offset(w * x, w * (y - 0.012f)), Size(w * 0.05f, w * 0.024f), style = Stroke(w * 0.003f))
    for (i in 0 until 4) if (i < n) drawRect(Matrix, Offset(w * (x + 0.004f + i * 0.0115f), w * (y - 0.008f)), Size(w * 0.009f, w * 0.016f))
}

/** Angle (degrees, 0 = ahead, + = right) of the arrow codes the cluster draws, from the sweep videos. */
private fun angleOf(code: Int): Float? = when (code) {
    0x00, 0x42, 0x0D -> -90f; 0x01, 0x41, 0x11, 0x58 -> -135f; 0x02, 0x43, 0x17, 0x19 -> -45f
    0x03, 0x46, 0x53, 0x0E -> 90f; 0x04, 0x47, 0x12 -> 135f; 0x05, 0x45, 0x54 -> 45f
    0x07, 0x15, 0x32 -> 0f; 0x13, 0x0F, 0x0A, 0x22 -> -25f; 0x14, 0x10, 0x09, 0x23 -> 25f
    in 0x33..0x39 -> 45f * (code - 0x32)
    else -> null
}

private fun DrawScope.drawArrow(tm: TextMeasurer, code: Int, c: Offset, s: Float) {
    val ink = Matrix
    val sw = s * 0.28f
    when (code) {
        0x06, 0x16, 0x18, 0x29 -> {                     // U-turn (left- or right-hand)
            val dir = if (code == 0x18 || code == 0x29) 1f else -1f
            val p = Path().apply {
                moveTo(c.x - dir * s * 0.4f, c.y + s); lineTo(c.x - dir * s * 0.4f, c.y - s * 0.3f)
                quadraticTo(c.x, c.y - s * 1.1f, c.x + dir * s * 0.4f, c.y - s * 0.3f); lineTo(c.x + dir * s * 0.4f, c.y + s * 0.4f)
            }
            drawPath(p, ink, style = Stroke(sw, cap = StrokeCap.Round))
            head(this, Offset(c.x + dir * s * 0.4f, c.y + s * 0.5f), 180f, s, ink)
        }
        0x08 -> { drawCircle(ink, s * 0.7f, c, style = Stroke(sw * 0.7f)); drawCircle(ink, s * 0.25f, c) }
        0x4E -> txt(tm, "☕", c.x / size.width, c.y / size.width, 22f, ink)
        0x4F, 0x50 -> txt(tm, "🍴", c.x / size.width, c.y / size.width, 22f, ink)
        0x51 -> txt(tm, "⛽", c.x / size.width, c.y / size.width, 22f, ink)
        0x24 -> txt(tm, "⛴", c.x / size.width, c.y / size.width, 22f, ink)
        0x28 -> { drawCircle(ink, s * 0.75f, c, style = Stroke(sw * 0.7f)); drawLine(ink, Offset(c.x - s * 0.45f, c.y), Offset(c.x + s * 0.45f, c.y), sw) }
        0x36 -> { drawLine(ink, Offset(c.x, c.y - s), Offset(c.x, c.y + s * 0.4f), sw, StrokeCap.Round); head(this, Offset(c.x, c.y + s * 0.5f), 180f, s, ink) }
        else -> {
            val a = angleOf(code)
            if (a == null) { txt(tm, "%02X".format(code), c.x / size.width, c.y / size.width, 14f, ink, mono = true); return }
            if (code in 0x32..0x39) drawCircle(ink, s * 0.3f, Offset(c.x, c.y + s * 0.1f), style = Stroke(sw * 0.6f))
            // stem from below, then a bend towards the turn
            val base = Offset(c.x, c.y + s)
            val bend = Offset(c.x, c.y)
            val rad = Math.toRadians(a.toDouble())
            val tip = Offset(bend.x + (s * 0.8f * sin(rad)).toFloat(), bend.y - (s * 0.8f * cos(rad)).toFloat())
            drawLine(ink, base, bend, sw, StrokeCap.Round)
            drawLine(ink, bend, tip, sw, StrokeCap.Round)
            head(this, tip, a, s, ink)
        }
    }
}

private fun head(d: DrawScope, tip: Offset, deg: Float, s: Float, color: Color) = with(d) {
    rotate(deg, pivot = tip) {
        val p = Path().apply {
            moveTo(tip.x, tip.y - s * 0.35f); lineTo(tip.x - s * 0.35f, tip.y + s * 0.1f); lineTo(tip.x + s * 0.35f, tip.y + s * 0.1f); close()
        }
        drawPath(p, color)
    }
}

// ------------------------------------------------------------------ preview

/** A sample route played through the ride's own logic (distance mode, arrows, text line, side icons). */
private object Preview {
    const val STEP_MS = 700L

    class Frame(val mirror: Mirror, val telemetry: Telemetry, val now: Long, val caption: String)

    fun frames(): List<Frame> {
        val cfg = RideHub.config.value
        val cal = java.util.Calendar.getInstance()
        val steps = buildList {
            listOf(500, 450, 400, 350, 300, 250, 200, 150, 100, 90, 80, 70, 60, 50, 40, 30, 20, 10).forEach { add("$it m · Turn right onto Brigade Rd") }
            add("Turn right onto Brigade Rd")
            listOf(300, 250, 200, 150, 100, 80, 60, 40, 20).forEach { add("$it m · Turn left onto Residency Rd") }
            add("Turn left onto Residency Rd")
            listOf(200, 150, 100, 50).forEach { add("$it m · Make a U-turn") }
            add("Arriving · at Work")
        }
        var prev: NavState? = null
        var t0 = System.currentTimeMillis()
        val out = mutableListOf<Frame>()
        for ((i, title) in steps.withIndex()) {
            val parts = title.split(" · ")
            val n = MapsParser.parse(parts[0], parts.getOrNull(1), "Arrive 11:27 am", cal, prev) ?: continue
            prev = n
            val now = t0 + i * STEP_MS
            val h = TurnHints.icons(n, now, cfg.hintWindowM) ?: (4 to 4)
            val line = Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, "MG Rd", n, 25, cfg, now)
            var m = Mirror()
                .onSent(dev.roninlink.protocol.RoninTx.status(cal, false, signalBars = h.first, batteryRaw = h.second), now)
                .onSent(dev.roninlink.protocol.RoninTx.nav(n.wireDistance(cfg.shortDistanceMode), 12, TurnCodes.of(n.maneuver), n.stage()), now)
            line?.let { m = m.onSent(dev.roninlink.protocol.RoninTx.message(it.text), now) }
            out += Frame(m, Telemetry(speedKmh = 25, rpm = 3200, gear = 3, odometerKm = 14012.0, fuelRaw = 5, infoPage = 3, dteKm = 155), now, "Maps: $title")
        }
        return out
    }
}
