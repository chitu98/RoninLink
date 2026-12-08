package dev.roninlink

import dev.roninlink.ui.theme.SoftField
import dev.roninlink.ui.theme.PillButton
import dev.roninlink.ui.theme.TonalButton
import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.accent
import dev.roninlink.ui.theme.muted
import dev.roninlink.ui.theme.cardColors
import dev.roninlink.ui.theme.cardBorder
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.OutlinedTextField
import dev.roninlink.ui.theme.RoninTheme
import kotlinx.coroutines.launch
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
    var view by remember { mutableStateOf<BenchView?>(null) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(250) } }
    val tm = rememberTextMeasurer()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // during a test: what the app expects for this step (recomputed every 250 ms, so flashing shows); else live
        val expected = view?.nav?.let { Preview.frame(it, view?.road, now, view!!.caption) }
        val shown = expected?.let { it.mirror to it.telemetry } ?: (sent to t)
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) { drawCluster(tm, shown.second, shown.first, now) }
        view?.let { Text((if (expected != null) "Expected · " else "") + it.caption, fontSize = 13.sp, color = accent) }
        TestBenchCard(now) { view = it }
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
            "Outside a test the replica shows the bike's data and what RoninLink sent. During a test it shows what the app " +
                "expects for the step, so you can compare it with the real cluster and mark ✓ or ✗.",
            fontSize = 12.sp, color = muted,
        )
    }
}

/** What the bench is showing: a simulated Maps step (or none) and a caption. */
class BenchView(val nav: NavState?, val road: String?, val caption: String)

private fun expectLine(n: NavState, road: String?, now: Long): String {
    val cfg = RideHub.config.value
    val line = dev.roninlink.protocol.structureLine(n, maxOf(cfg.switchDistanceM, cfg.textArrowBelowM))
        ?: Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, road, n, 0, cfg, now)?.text
    val icons = TurnHints.icons(n, now, cfg.hintWindowM)
    return "Arrow: %s (code %02X) · distance: %s · text: \"%s\" · icons: %s".format(
        n.maneuver.label, TurnCodes.of(n.maneuver), n.distanceM?.let { "$it m" } ?: "none (now)", line ?: "–",
        icons?.let { "signal ${it.first}, battery ${it.second}" } ?: "normal",
    )
}

/** Parse simulated steps up to [idx] (a few before it for context), as the ride would have seen them. */
private fun navAt(steps: List<dev.roninlink.protocol.SimStep>, idx: Int): Pair<NavState?, String?> {
    val cal = java.util.Calendar.getInstance()
    var prev: NavState? = null
    val roads = dev.roninlink.protocol.RoadTracker()
    for (i in maxOf(0, idx - 8)..idx) {
        val s = steps.getOrNull(i) ?: continue
        MapsParser.parse(s.title, s.text, "Arrive 9:00 pm", cal, prev, s.street, s.remainingM)?.let { prev = it; roads.update(it) }
    }
    return prev to roads.current
}

@Composable
private fun TestBenchCard(now: Long, onView: (BenchView?) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val send by Bench.sendToBike.collectAsState()
    val tally by Bench.tally.collectAsState()
    val remoteSc by Bench.remote.collectAsState()
    val t by RideHub.telemetry.collectAsState()
    var tab by remember { mutableStateOf(0) }
    var scenario by remember { mutableStateOf<Bench.Scenario?>(null) }
    var idx by remember { mutableStateOf(0) }
    var sim by remember { mutableStateOf<List<dev.roninlink.protocol.SimStep>?>(null) }
    var simName by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    var trips by remember { mutableStateOf<List<Pair<String, dev.roninlink.protocol.LogReplay.Trip>>?>(null) }
    var from by remember { mutableStateOf(Prefs.places(ctx).firstOrNull()?.value.orEmpty()) }
    var to by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val blocked = remember(now / 1000) { Bench.blocked() }

    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { Bench.release(); onView(null) } }
    // 0.22.2: opened from Lab → To run
    val goTo by RideHub.goTo.collectAsState()
    LaunchedEffect(goTo) {
        val id = goTo?.removePrefix("bench:")?.takeIf { goTo?.startsWith("bench:") == true } ?: return@LaunchedEffect
        Bench.all().firstOrNull { it.id == id }?.let { s ->
            tab = 0; scenario = s; idx = 0; playing = false
            Prefs.setBool(ctx, benchRanKey(s.id), true); RideHub.log("TEST start ${s.id} (from To run)")
        }
        RideHub.goTo.value = null
    }
    LaunchedEffect(t.speedKmh) { if ((t.speedKmh ?: 0) > 0) { Bench.release(); playing = false } }

    // the step being shown, whichever mode
    val sc = scenario
    val step: Bench.Step? = if (tab == 0 && sc != null) sc.steps.getOrNull(idx) else null
    val simList = sim
    val stepKey = if (tab == 0) "sc:${sc?.id}:$idx" else "sim:$simName:$idx:${simList?.size}"
    val current: Pair<NavState?, String?> = remember(stepKey) {
        when {
            tab == 0 && sc != null && step?.type == "maps" -> {
                val maps = sc.steps.take(idx + 1).filter { it.type == "maps" }.map { dev.roninlink.protocol.SimStep(it.title ?: "", it.text, it.street) }
                navAt(maps, maps.lastIndex)
            }
            tab != 0 && simList != null -> navAt(simList, idx)
            else -> null to null
        }
    }
    val caption = when {
        tab == 0 && sc != null && step != null -> "${sc.title} · ${idx + 1}/${sc.steps.size} · ${step.label}"
        tab != 0 && simList != null -> simList.getOrNull(idx)?.let { s ->
            "${idx + 1}/${simList.size}" + (s.remainingM?.let { " · %.1f km left".format(it / 1000.0) } ?: "") + (s.clock?.let { " · $it" } ?: "") +
                " · " + s.title + (s.text?.let { " · $it" } ?: "")
        } ?: ""
        else -> ""
    }
    val active = (tab == 0 && sc != null) || (tab != 0 && simList != null)
    LaunchedEffect(stepKey, active, send) {
        if (!active) { Bench.release(); onView(null); return@LaunchedEffect }
        onView(BenchView(current.first, current.second, caption))
        if (step != null && step.type != "maps") { if (step.type == "clear") Bench.release() else Bench.run(step) }
        else if (current.first != null) Bench.showNav(current.first) else Bench.release()
        if (!send) Bench.release()
    }
    LaunchedEffect(playing, idx) {
        if (!playing) return@LaunchedEffect
        delay(1500)
        val last = (simList?.size ?: 1) - 1
        if (idx < last) idx++ else playing = false
    }
    // MODE steps: count presses and mode changes while the step shows
    var modePresses by remember(stepKey) { mutableStateOf(0) }
    var modeChanges by remember(stepKey) { mutableStateOf(0) }
    if (step?.type == "mode") LaunchedEffect(stepKey) {
        var last = RideHub.telemetry.value.switchCode; var mode = RideHub.telemetry.value.rainMode
        RideHub.telemetry.collect { x ->
            if (x.switchCode == 3 && last != 3) modePresses++
            if (x.rainMode != null && mode != null && x.rainMode != mode) modeChanges++
            last = x.switchCode; if (x.rainMode != null) mode = x.rainMode
        }
    }

    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Test bench", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Scenarios", "Replay ride", "Any place").forEachIndexed { i, label ->
                    if (tab == i) PillButton(shape = Corner, onClick = {}) { Text(label, fontSize = 12.sp) }
                    else TonalButton(shape = Corner, onClick = { tab = i; idx = 0; playing = false; error = null }) { Text(label, fontSize = 12.sp) }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    Text("Send to the bike", fontSize = 13.sp)
                }
                androidx.compose.material3.Switch(checked = send, onCheckedChange = { Bench.sendToBike.value = it; if (!it) Bench.release() })
            }
            if (send && blocked != null) Text(blocked, fontSize = 12.sp, color = RoninTheme.ext.ok)
            if (!send) Text("Phone only: the replica shows what would be sent.", fontSize = 12.sp, color = muted)
            Text("Steps move only when you tap the buttons below on the phone. Your bike buttons are not needed (except in the menu and MODE tests).", fontSize = 11.sp, color = muted)

            when (tab) {
                0 -> if (sc == null) {
                    Bench.all().forEach { s ->
                        TonalButton(shape = Corner, modifier = Modifier.fillMaxWidth(), onClick = { scenario = s; idx = 0; Prefs.setBool(ctx, benchRanKey(s.id), true); RideHub.log("TEST start ${s.id}") }) {
                            Text(s.title + if (s.remote) "  · remote" else "", fontSize = 13.sp)
                        }
                    }
                    if (remoteSc.isEmpty()) Text("Remote scenarios appear here when added to the remote branch.", fontSize = 11.sp, color = muted)
                } else {
                    Text(sc.help, fontSize = 12.sp, color = muted)
                }
                1 -> if (simList == null) {
                    if (trips == null) PillButton(shape = Corner, enabled = busy == null, onClick = {
                        busy = "Reading logs…"
                        scope.launch { trips = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { Bench.trips() }.getOrDefault(emptyList()) }; busy = null }
                    }) { Text("Find rides with navigation (last 7 days)") }
                    trips?.let { list ->
                        if (list.isEmpty()) Text("No navigation found in the logs.", fontSize = 12.sp, color = muted)
                        list.take(15).forEach { (day, trip) ->
                            TonalButton(shape = Corner, modifier = Modifier.fillMaxWidth(), onClick = {
                                sim = trip.steps; simName = "$day ${trip.label}"; idx = 0; RideHub.log("TEST replay $day ${trip.start}–${trip.end}")
                            }) { Text("$day · ${trip.label}", fontSize = 12.sp) }
                        }
                    }
                }
                2 -> if (simList == null) {
                    SoftField(from, { from = it }, label = { Text("From (place, address or lat,lng)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    SoftField(to, { to = it }, label = { Text("To") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    PillButton(shape = Corner, enabled = busy == null && from.isNotBlank() && to.isNotBlank(), onClick = {
                        busy = "Finding the route…"; error = null
                        scope.launch {
                            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { Bench.route(ctx, from, to) } }
                            r.onSuccess { sim = it; simName = to; idx = 0 }.onFailure { error = it.message ?: "Route failed" }
                            busy = null
                        }
                    }) { Text("Get route") }
                    Text("Route from OpenStreetMap's free route server (only the two points are sent). Wording is close to Google's, not identical; Replay ride uses Google's exact words.", fontSize = 11.sp, color = muted)
                }
            }
            busy?.let { Text(it, fontSize = 12.sp, color = muted) }
            error?.let { Text(it, fontSize = 12.sp, color = RoninTheme.ext.bad) }

            // ---- the step player (all modes)
            if (active) {
                val count = if (tab == 0) sc!!.steps.size else simList!!.size
                Text(caption, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                current.first?.let { Text("Expect: " + expectLine(it, current.second, now), fontSize = 12.sp) }
                if (step != null && step.expect.isNotBlank()) Text("Look for: ${step.expect}", fontSize = 12.sp, color = accent)
                if (step?.type == "mode") Text("MODE presses seen: $modePresses · mode changes: $modeChanges · mode now: ${when (t.rainMode) { true -> "Rain"; false -> "Urban"; null -> "?" }}", fontSize = 12.sp, style = dev.roninlink.ui.theme.LiveValue)
                if (tab != 0 && count > 1) dev.roninlink.ui.theme.AppSlider(
                    value = idx.toFloat(), onValueChange = { idx = kotlin.math.round(it).toInt().coerceIn(0, count - 1) },
                    valueRange = 0f..(count - 1).toFloat(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TonalButton(shape = Corner, enabled = idx > 0, onClick = { idx--; playing = false }) { Text("◀") }
                    if (step?.type == "menu-pick" || step?.type == "menu-open") TonalButton(shape = Corner, onClick = { Bench.run(Bench.Step("menu-pick", "pick")) }) { Text("Pick now") }
                    if (tab != 0) TonalButton(shape = Corner, onClick = { playing = !playing }) { Text(if (playing) "Pause" else "Play") }
                    TonalButton(shape = Corner, enabled = idx < count - 1, onClick = { idx++; playing = false }) { Text("▶") }
                }
                MarkRow(stepKey) { ok, note ->
                    val where = if (tab == 0) sc!!.id else "route $simName"
                    val label = if (tab == 0) step?.label ?: "" else (simList?.getOrNull(idx)?.title ?: "")
                    val extra = buildString {
                        current.first?.let { append(expectLine(it, current.second, System.currentTimeMillis())) }
                        if (step?.type == "mode") append("presses=$modePresses modeChanges=$modeChanges")
                    }
                    Bench.mark(where, label, ok, note, extra)
                    if (idx < count - 1) idx++
                }
                androidx.compose.material3.TextButton(onClick = {
                    RideHub.log("TEST end ${if (tab == 0) sc?.id else simName}")
                    Bench.release(); scenario = null; sim = null; playing = false; idx = 0
                }) { Text("Finish (clears the cluster)") }
            }
            if (tally.first + tally.second > 0) Text("This session: ${tally.first} ✓ · ${tally.second} ✗ (in the log as TEST lines)", fontSize = 12.sp, color = muted)
        }
    }
}

/** ✓ / ✗ with an optional note; [onMark] gets (ok, note). Resets for every step. */
@Composable
private fun MarkRow(key: String, onMark: (Boolean, String) -> Unit) {
    var note by remember(key) { mutableStateOf("") }
    SoftField(note, { note = it }, label = { Text("Note (what the cluster showed)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(shape = Corner, onClick = { onMark(true, note); note = "" }) { Text("✓ Matches") }
        TonalButton(shape = Corner, onClick = { onMark(false, note); note = "" }) { Text("✗ Different") }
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
    0x03, 0x46, 0x53, 0x52, 0x0E -> 90f; 0x57 -> -155f; 0x04, 0x47, 0x12 -> 135f; 0x05, 0x45, 0x54 -> 45f
    0x07, 0x15, 0x32 -> 0f; 0x13, 0x0F, 0x0A, 0x22 -> -25f; 0x14, 0x10, 0x09, 0x23 -> 25f
    in 0x33..0x39 -> 45f * (code - 0x32)
    else -> null
}

private fun DrawScope.drawArrow(tm: TextMeasurer, code: Int, c: Offset, s: Float, emojiSp: Float = 22f, ink: Color = Matrix) {
    val sw = s * 0.28f
    when (code) {
        // 0.22.7: drawings for the pictures that only showed their code (sweep notes 1 Dec; approximations)
        0x25 -> {                                       // arch / tunnel
            drawArc(ink, 180f, 180f, false, Offset(c.x - s * 0.7f, c.y - s * 0.6f), androidx.compose.ui.geometry.Size(s * 1.4f, s * 1.4f), style = Stroke(sw))
            drawLine(ink, Offset(c.x - s * 0.7f, c.y + s * 0.1f), Offset(c.x - s * 0.7f, c.y + s), sw)
            drawLine(ink, Offset(c.x + s * 0.7f, c.y + s * 0.1f), Offset(c.x + s * 0.7f, c.y + s), sw)
        }
        0x44, 0x55 -> {                                 // S-bend
            val p = Path().apply {
                moveTo(c.x, c.y + s); cubicTo(c.x + s * 0.9f, c.y + s * 0.4f, c.x - s * 0.9f, c.y - s * 0.2f, c.x, c.y - s * 0.7f)
            }
            drawPath(p, ink, style = Stroke(sw, cap = StrokeCap.Round))
            head(this, Offset(c.x, c.y - s * 0.75f), 0f, s, ink)
        }
        0x4D -> {                                       // merge: two roads into one
            drawLine(ink, Offset(c.x - s * 0.6f, c.y + s), Offset(c.x, c.y + s * 0.1f), sw, StrokeCap.Round)
            drawLine(ink, Offset(c.x + s * 0.6f, c.y + s), Offset(c.x, c.y + s * 0.1f), sw, StrokeCap.Round)
            drawLine(ink, Offset(c.x, c.y + s * 0.1f), Offset(c.x, c.y - s * 0.6f), sw, StrokeCap.Round)
            head(this, Offset(c.x, c.y - s * 0.65f), 0f, s, ink)
        }
        0x56 -> {                                       // hook left: up, then round to the left and down
            val p = Path().apply {
                moveTo(c.x + s * 0.3f, c.y + s); lineTo(c.x + s * 0.3f, c.y - s * 0.2f)
                quadraticTo(c.x + s * 0.3f, c.y - s * 0.9f, c.x - s * 0.3f, c.y - s * 0.6f); lineTo(c.x - s * 0.3f, c.y)
            }
            drawPath(p, ink, style = Stroke(sw, cap = StrokeCap.Round))
            head(this, Offset(c.x - s * 0.3f, c.y + s * 0.1f), 180f, s, ink)
        }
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
        0x4E -> txt(tm, "☕", c.x / size.width, c.y / size.width, emojiSp, ink)
        0x4F, 0x50 -> txt(tm, "🍴", c.x / size.width, c.y / size.width, emojiSp, ink)
        0x51 -> txt(tm, "⛽", c.x / size.width, c.y / size.width, emojiSp, ink)
        0x24 -> txt(tm, "⛴", c.x / size.width, c.y / size.width, emojiSp, ink)
        0x28 -> { drawCircle(ink, s * 0.75f, c, style = Stroke(sw * 0.7f)); drawLine(ink, Offset(c.x - s * 0.45f, c.y), Offset(c.x + s * 0.45f, c.y), sw) }
        0x36 -> { drawLine(ink, Offset(c.x, c.y - s), Offset(c.x, c.y + s * 0.4f), sw, StrokeCap.Round); head(this, Offset(c.x, c.y + s * 0.5f), 180f, s, ink) }
        else -> {
            val a = angleOf(code)
            if (a == null) { txt(tm, "%02X".format(code), c.x / size.width, c.y / size.width, emojiSp * 14f / 22f, ink, mono = true); return }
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

// ------------------------------------------------------------------ expected frames

/** What the app would send for a Maps step, built with the ride's own logic (distance mode, arrows, text, icons). */
private object Preview {
    class Frame(val mirror: Mirror, val telemetry: Telemetry, val now: Long, val caption: String)

    fun frame(n: NavState, road: String?, now: Long, caption: String): Frame {
        val cfg = RideHub.config.value
        val cal = java.util.Calendar.getInstance()
        val h = TurnHints.icons(n, now, cfg.hintWindowM) ?: (4 to 4)
        val line = dev.roninlink.protocol.structureLine(n, maxOf(cfg.switchDistanceM, cfg.textArrowBelowM))
            ?: Guidance.line(Guidance.Mode.CURRENT_THEN_NEXT, road, n, 0, cfg, now)?.text
        var m = Mirror()
            .onSent(dev.roninlink.protocol.RoninTx.status(cal, false, signalBars = h.first, batteryRaw = h.second), now)
            .onSent(dev.roninlink.protocol.RoninTx.nav(n.wireDistance(cfg.shortDistanceMode), n.etaMin ?: 0, TurnCodes.of(n.maneuver), n.stage(), n.remainingM ?: 0), now)
        line?.let { m = m.onSent(dev.roninlink.protocol.RoninTx.message(it.take(11)), now) }
        val t = RideHub.telemetry.value
        return Frame(m, t.copy(speedKmh = t.speedKmh ?: 0), now, caption)
    }
}


/**
 * A small drawing of a cluster picture for lists (0.22.7, rider 7 Dec 2026: "show the icon in the dropdown"). The app's
 * own drawings from the sweep videos, close to but not the cluster's pixels; "Show on bike" shows the real one.
 */
@Composable
fun IconThumb(code: Int, size: androidx.compose.ui.unit.Dp = 28.dp) {
    val tm = rememberTextMeasurer()
    Canvas(Modifier.size(size)) {
        drawRoundRect(Face, cornerRadius = androidx.compose.ui.geometry.CornerRadius(this.size.width * 0.18f))
        if (code == TurnCodes.BLANK) return@Canvas
        val w = this.size.width
        drawArrow(tm, code, Offset(w / 2, w / 2), w * 0.3f, emojiSp = 220f, ink = Ink)
    }
}
