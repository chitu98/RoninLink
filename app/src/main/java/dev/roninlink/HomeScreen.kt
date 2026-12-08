package dev.roninlink

import dev.roninlink.ui.theme.AppSlider
import dev.roninlink.ui.theme.TonalButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.protocol.Fuel
import dev.roninlink.protocol.Maintenance
import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.LineIcons
import dev.roninlink.ui.theme.Look
import dev.roninlink.ui.theme.accent
import dev.roninlink.ui.theme.cardColors
import dev.roninlink.ui.theme.muted

/**
 * Home (0.23.0, rider's pick 7 Dec 2026: mockup v4 design C with a toggle to A). Top row (battery, bike, engine °C), the
 * bike photo with a soft shadow, a status card, then six icons straight on the background, each with one number line
 * (Settings → Look → Numbers under home icons). Tapping an icon opens its details ([onOpen] key).
 */
@Composable
fun HomeTab(onOpen: (String) -> Unit, top: @Composable () -> Unit, bottom: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val t by RideHub.telemetry.collectAsState()
    val link by RideHub.link.collectAsState()
    val warm by RideHub.warmUp.collectAsState()
    val nav by RideHub.nav.collectAsState()
    val rides by RideHub.rides.collectAsState()
    val prefsVersion by RideHub.prefsVersion.collectAsState()
    @Suppress("UNUSED_EXPRESSION") prefsVersion
    val numbers = Prefs.bool(ctx, "homeNumbers", true)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        top()
        // top row: battery chip · bike · engine °C
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.border(1.5.dp, accent, RoundedCornerShape(10.dp)).padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(LineIcons.Battery, null, Modifier.size(16.dp), tint = accent)
                Text(" " + (t.batteryV?.let { "%.1f V".format(it) } ?: "– V"), fontSize = 13.sp)
            }
            Row(Modifier.weight(1f).clickable { onOpen("connection") }.padding(8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text((Prefs.bikeName(ctx) ?: "My bike").replace(Regex("^TVS\\d+$"), "TVS Ronin"), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Icon(LineIcons.ChevronDown, null, Modifier.padding(start = 4.dp).size(18.dp), tint = muted)
            }
            Icon(LineIcons.Temp, null, Modifier.size(20.dp), tint = if (warm != null) accent else MaterialTheme.colorScheme.onSurface)
            Text(t.engineC?.let { "${it}°C" } ?: "–", fontSize = 13.sp)
        }
        BikeHero(Modifier.fillMaxWidth().height(220.dp).clickable { onOpen("connection") })
        StatusCard(link, t, warm != null) { onOpen("connection") }
        nav?.let { n ->
            Card(Modifier.fillMaxWidth().padding(top = 10.dp), colors = cardColors()) {
                Column(Modifier.padding(14.dp)) {
                    Text("${n.maneuver.label}  ${n.distanceM?.let { "in $it m" } ?: "now"}", fontSize = 18.sp, color = accent, fontWeight = FontWeight.Medium)
                    if (n.street.isNotBlank()) Text(n.street, fontSize = 13.sp, color = muted)
                }
            }
        }
        // the six icons, two rows of three
        val places = Prefs.places(ctx).take(2)
        val hour = Prefs.placeSwitchHour(ctx)
        val odo = t.odometerKm ?: Prefs.lastOdo(ctx)
        val last = rides.lastOrNull()
        val range = remember(t.lastSpeedFrameAt / 60_000, rides.size) { runCatching { FuelModel.range(ctx) }.getOrNull() }
        val refuel = remember(range, rides.size) {
            runCatching { (range?.km ?: 999.0) < 60 || Fuel.refuelNeeded(range?.leftL, FuelModel.rides(), Prefs.refuelRides(ctx), Prefs.refuelReserveL(ctx).toDouble()).second }.getOrDefault(false)
        }
        val chain = odo?.let { o -> Prefs.chainDoneAt(ctx).takeIf { it >= 0 }?.let { Maintenance.chain(o, it, Prefs.chainInterval(ctx)) } }
        val tiles = buildList {
            places.forEach { pl ->
                val home = Regex("home", RegexOption.IGNORE_CASE).containsMatchIn(pl.name)
                val work = Regex("work|office", RegexOption.IGNORE_CASE).containsMatchIn(pl.name)
                add(HomeIcon(if (work) LineIcons.Work else if (home) LineIcons.Home else LineIcons.Place,
                    if (home) "Ride home" else "Ride to ${pl.name.lowercase().replaceFirstChar { it.titlecase() }}",
                    if (work) "till $hour:00" else if (home) "after $hour:00" else null) { Actions.navigateTo(ctx, pl) })
            }
            if (places.isEmpty()) add(HomeIcon(LineIcons.Place, "Add places", "in Settings") { RideHub.goTo.value = "settings" })
            add(HomeIcon(LineIcons.Rides, "My rides", last?.let { r -> (r.kmPerL?.let { "%.0f km/l · ".format(it) } ?: "") + "%.1f km".format(r.distanceKm) }) { onOpen("rides") })
            add(HomeIcon(LineIcons.Fuel, "Fuel", range?.let { "%.0f km left".format(it.km) } ?: "tap Refuel", if (refuel) "!" else null) { onOpen("fuel") })
            add(HomeIcon(LineIcons.Trips, "Trips", odo?.let { "%,.0f km".format(it) }) { onOpen("trips") })
            add(HomeIcon(LineIcons.Chain, "Chain", chain?.let { "%.0f km".format(it.sinceKm) }, if (chain?.due == true || chain?.soon == true) "!" else null) { onOpen("chain") })
        }
        tiles.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                row.forEach { HomeIconView(it, numbers, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(16.dp))
        bottom()
        Spacer(Modifier.height(16.dp))
    }
}

class HomeIcon(val icon: ImageVector, val label: String, val sub: String?, val badge: String? = null, val onClick: () -> Unit)

@Composable
private fun HomeIconView(i: HomeIcon, numbers: Boolean, modifier: Modifier) {
    Column(modifier.clickable(onClick = i.onClick).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            Icon(i.icon, i.label, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onSurface)
            i.badge?.let { b ->
                Box(Modifier.align(Alignment.TopEnd).offset(x = 14.dp, y = (-8).dp).size(20.dp).background(accent, CircleShape), contentAlignment = Alignment.Center) {
                    Text(b, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
        Text(i.label, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp), maxLines = 1)
        if (numbers && i.sub != null) Text(i.sub, fontSize = 12.sp, color = muted, maxLines = 1)
    }
}

/** Connected / Searching · Parked / Riding / Warming: changes while riding (design D). */
@Composable
private fun StatusCard(link: Link, t: dev.roninlink.protocol.Telemetry, warming: Boolean, onClick: () -> Unit) {
    val receiving = link == Link.READY && System.currentTimeMillis() - t.lastFrameAt < 5_000
    val (linkText, linkIcon) = when {
        receiving -> "Connected" to LineIcons.Signal
        link == Link.READY -> "Connected" to LineIcons.Signal
        link == Link.CONNECTING || link == Link.CONNECTED -> "Searching…" to LineIcons.Signal
        link == Link.SCANNING -> "Scanning…" to LineIcons.Signal
        else -> "Not connected" to LineIcons.NoSignal
    }
    val speed = t.speedKmh ?: 0
    Card(Modifier.fillMaxWidth().padding(top = 6.dp).clickable(onClick = onClick), colors = cardColors(), shape = RoundedCornerShape(22.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
            StatusCell(linkIcon, linkText, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
            when {
                warming -> StatusCell(LineIcons.Temp, "Warming ${t.engineC ?: "–"}°C", accent, Modifier.weight(1f))
                receiving && speed > 0 -> StatusCell(LineIcons.Riding, "Riding · $speed km/h", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                receiving -> StatusCell(LineIcons.Parked, "Parked", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                else -> StatusCell(LineIcons.Bike, "Tap to connect", muted, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatusCell(icon: ImageVector, text: String, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(26.dp), tint = color)
        Text(text, fontSize = 13.sp, color = color, modifier = Modifier.padding(top = 6.dp), maxLines = 1)
    }
}

/** The rider's bike photo (Settings → Look), or a drawing; a soft shadow under the wheels. */
@Composable
fun BikeHero(modifier: Modifier) {
    val ctx = LocalContext.current
    val v by BikePhoto.version.collectAsState()
    val photo = remember(v) { BikePhoto.load(ctx) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth(0.8f).height(30.dp).align(Alignment.BottomCenter).offset(y = (-18).dp)) {
            drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent), center = center, radius = size.width / 2),
                topLeft = Offset.Zero, size = size)
        }
        if (photo != null) Image(photo, "Your bike", Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), contentScale = ContentScale.Fit)
        else BikeDrawing(Modifier.fillMaxWidth(0.85f).height(170.dp))
    }
}

/** Fallback drawing (own simple shapes). */
@Composable
private fun BikeDrawing(modifier: Modifier) {
    val acc = accent
    Canvas(modifier) {
        val s = size.width / 380f
        fun o(x: Float, y: Float) = Offset(x * s, y * s + (size.height - 200 * s) / 2)
        val tyre = Color(0xFF151518); val rim = Color(0xFF36373C); val metal = Color(0xFF9A9CA2); val light = Color(0xFFE6E6E8)
        for (cx in listOf(88f, 292f)) {
            drawCircle(tyre, 46 * s, o(cx, 146f)); drawCircle(rim, 33 * s, o(cx, 146f))
            drawCircle(metal, 27 * s, o(cx, 146f), style = Stroke(2 * s)); drawCircle(light, 7 * s, o(cx, 146f))
        }
        drawLine(Color(0xFFC9CAD0), o(88f, 146f), o(128f, 64f), 7 * s)
        drawLine(light, o(120f, 50f), o(152f, 42f), 5 * s)
        drawCircle(light, 13 * s, o(135f, 66f)); drawCircle(Color(0xFFFFF4D6), 7 * s, o(135f, 66f))
        drawLine(metal, o(226f, 132f), o(292f, 146f), 8 * s)
        drawRoundRect(Color(0xFF4A4B51), o(160f, 104f), Size(70 * s, 42 * s), androidx.compose.ui.geometry.CornerRadius(10 * s))
        val tank = Path().apply { moveTo(o(148f, 80f).x, o(148f, 80f).y); cubicTo(o(164f, 54f).x, o(164f, 54f).y, o(218f, 52f).x, o(218f, 52f).y, o(234f, 74f).x, o(234f, 74f).y)
            lineTo(o(228f, 104f).x, o(228f, 104f).y); lineTo(o(156f, 106f).x, o(156f, 106f).y); close() }
        drawPath(tank, Color(0xFFEFEFF1))
        drawLine(acc, o(166f, 72f), o(222f, 70f), 6 * s)
        val seat = Path().apply { moveTo(o(232f, 78f).x, o(232f, 78f).y); lineTo(o(292f, 82f).x, o(292f, 82f).y); lineTo(o(298f, 96f).x, o(298f, 96f).y); lineTo(o(230f, 102f).x, o(230f, 102f).y); close() }
        drawPath(seat, Color(0xFF3A3B40))
    }
}

/** Bottom bar (reference design): the open tab is an outlined pill with its name, the others icons only. */
@Composable
fun BottomBar(tabs: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val icons = listOf(LineIcons.Home, LineIcons.Bike, LineIcons.Settings, LineIcons.Tools)
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(76.dp).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(26.dp)).padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { i, name ->
                val on = i == selected
                // 0.25.0: the pill grows and fades between tabs instead of jumping
                val edge by androidx.compose.animation.animateColorAsState(if (on) accent else Color.Transparent, label = "tabEdge")
                Row(
                    Modifier.clip(RoundedCornerShape(18.dp)).clickable { onSelect(i) }
                        .border(1.5.dp, edge, RoundedCornerShape(18.dp))
                        .animateContentSize()
                        .padding(horizontal = if (on) 20.dp else 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icons.getOrElse(i) { LineIcons.Home }, name, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSurface)
                    androidx.compose.animation.AnimatedVisibility(on, enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandHorizontally(),
                        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkHorizontally()) {
                        Text("  $name", fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

/** Settings → Look: accent colour, background level, numbers under home icons, bike photo. */
@Composable
fun LookSettings() {
    val ctx = LocalContext.current
    val a by Look.accent.collectAsState()
    val b by Look.background.collectAsState()
    var numbers by remember { mutableStateOf(Prefs.bool(ctx, "homeNumbers", true)) }
    var picking by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    val v by BikePhoto.version.collectAsState()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) msg = BikePhoto.save(ctx, uri) }
    Card(Modifier.fillMaxWidth(), colors = cardColors()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 0.24.0: presets + a colour picker for both (rider 8 Dec: "darker or black", "colour picker")
            Text("Accent colour · ${Look.accentName(a)}", fontWeight = FontWeight.Medium)
            SwatchRow(Look.accents.map { it.second }, a, { Look.setAccent(ctx, it) }) { picking = "accent" }
            Text("Background · ${Look.backgroundName(b)}", fontWeight = FontWeight.Medium)
            SwatchRow(Look.backgrounds.map { it.second }, b, { Look.setBackground(ctx, it) }) { picking = "background" }
            val bv = hsvOf(b)
            Text("Darker ↔ lighter", fontSize = 12.sp, color = muted)
            AppSlider(value = bv[2], onValueChange = { Look.setBackground(ctx, hsvColor(bv[0], bv[1], it)) }, valueRange = 0f..Look.BG_MAX_VALUE)
            when (picking) {
                "accent" -> ColorPickerDialog("Accent colour", a, onPick = { Look.setAccent(ctx, it); picking = "" }, onDismiss = { picking = "" })
                "background" -> ColorPickerDialog("Background", b, maxValue = Look.BG_MAX_VALUE, onPick = { Look.setBackground(ctx, it); picking = "" }, onDismiss = { picking = "" })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Numbers under home icons", modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = numbers, onCheckedChange = { numbers = it; Prefs.setBool(ctx, "homeNumbers", it); RideHub.prefsVersion.value++ })
            }
            val hasPhoto = remember(v) { BikePhoto.exists(ctx) }
            Text("Bike photo" + if (hasPhoto) " · your photo" else " · drawing", fontWeight = FontWeight.Medium)
            Text("Best: a transparent PNG, side view facing right, about 1600 × 900 px (at least 1200 px wide), under 2 MB. " +
                "Kept on this phone and in your private backup only.", fontSize = 12.sp, color = muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TonalButton(shape = Corner, onClick = { runCatching { pick.launch("image/*") }.onFailure { msg = "Could not open the picker" } }) { Text("Choose photo") }
                if (hasPhoto) TonalButton(shape = Corner, onClick = { BikePhoto.reset(ctx); msg = "Back to the drawing" }) { Text("Reset") }
            }
            msg?.let { Text(it, fontSize = 12.sp, color = accent) }
        }
    }
}

