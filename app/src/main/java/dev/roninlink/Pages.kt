package dev.roninlink

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.ui.theme.LineIcons
import dev.roninlink.ui.theme.accent
import dev.roninlink.ui.theme.cardColors
import dev.roninlink.ui.theme.muted

/** Page title in the new look ("‹ Title" when [onBack] is given). */
@Composable
fun PageTitle(title: String, right: String? = null, onBack: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onBack != null) Modifier.clickable(onClick = onBack) else Modifier).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text((if (onBack != null) "‹  " else "") + title, fontSize = 26.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        right?.let { Text(it, fontSize = 13.sp, color = muted) }
    }
}

/** A list row: icon, title, a right-hand value and ›. */
@Composable
fun ListRow(icon: ImageVector, title: String, right: String? = null, rightColor: androidx.compose.ui.graphics.Color? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface)
        Text(title, fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp).weight(1f))
        right?.let { Text(it, fontSize = 13.sp, color = rightColor ?: muted) }
        Text("  ›", fontSize = 16.sp, color = muted)
    }
}

/** A card holding [ListRow]s separated by thin lines. */
@Composable
fun RowsCard(rows: List<@Composable () -> Unit>) {
    Card(Modifier.fillMaxWidth(), colors = cardColors(), shape = RoundedCornerShape(22.dp)) {
        Column {
            rows.forEachIndexed { i, r ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 52.dp), color = MaterialTheme.colorScheme.outlineVariant)
                r()
            }
        }
    }
}

/** A thin progress bar in the accent colour. */
@Composable
fun ThinBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(6.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(3.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).background(accent, RoundedCornerShape(3.dp)))
    }
}

/** Bike tab, new look (mockup "Bike"): live values as icons, the chain bar, rows to the cluster view and all data. */
@Composable
fun BikeLive(t: dev.roninlink.protocol.Telemetry) {
    val link by RideHub.link.collectAsState()
    val warm by RideHub.warmUp.collectAsState()
    val live = link == Link.READY && System.currentTimeMillis() - t.lastFrameAt < 5_000
    PageTitle("Bike", if (live) "● live" else "not connected")
    val cells = listOf(
        Triple(LineIcons.Rides, t.speedKmh?.toString() ?: "–", "km/h"),
        Triple(LineIcons.Rpm, t.rpm?.let { "%,d".format(it) } ?: "–", "rpm"),
        Triple(LineIcons.GearBox, t.gear?.let { if (it == 0) "N" else "$it" } ?: "–", "gear"),
        Triple(LineIcons.Temp, t.engineC?.let { "$it°" } ?: "–", "engine"),
        Triple(LineIcons.Battery, t.batteryV?.let { "%.1f".format(it) } ?: "–", "volt"),
        Triple(LineIcons.Air, t.intakeC?.let { "$it°" } ?: "–", "air"),
        Triple(LineIcons.Odo, t.odometerKm?.let { "%,.0f".format(it) } ?: "–", "ODO km"),
        Triple(LineIcons.Fuel, t.fuelRaw?.toString() ?: "–", "fuel bars"),
    )
    cells.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            row.forEach { (icon, v, label) ->
                Column(Modifier.weight(1f).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, label, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSurface)
                    Text(v, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = if (label == "engine" && warm != null) accent else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 6.dp))
                    Text(label, fontSize = 12.sp, color = muted)
                }
            }
        }
    }
}

/** My rides (home icon): this week in numbers, then each ride with its km/l as a bar; tap a ride for its details. */
@Composable
fun RidesList() {
    val ctx = LocalContext.current
    val rides by RideHub.rides.collectAsState()
    val price = Prefs.petrolPrice(ctx)
    val weekAgo = System.currentTimeMillis() - 7L * 24 * 3600_000
    val week = rides.filter { it.startMs >= weekAgo }
    val km = week.sumOf { it.distanceKm }; val ml = week.sumOf { it.fuelMl }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), shape = RoundedCornerShape(22.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
            listOf("%.1f".format(km) to "km", (if (ml >= 20) "%.0f".format(km / (ml / 1000)) else "–") to "km/l",
                "₹%.0f".format(ml / 1000 * price) to "fuel", "${week.size}" to "rides").forEach { (v, l) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(v, fontSize = 20.sp, fontWeight = FontWeight.Medium); Text(l, fontSize = 12.sp, color = muted)
                }
            }
        }
    }
    Text("KM/L PER RIDE", fontSize = 12.sp, color = muted, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
    if (rides.isEmpty()) Text("No rides yet. A ride is saved when you stop for 3 minutes or switch the ignition off.", fontSize = 13.sp, color = muted)
    val best = (rides.mapNotNull { it.kmPerL }.maxOrNull() ?: 50.0).coerceAtLeast(30.0)
    val fmt = remember { java.text.SimpleDateFormat("d MMM · HH:mm", java.util.Locale.getDefault()) }
    var open by remember { mutableStateOf<Long?>(null) }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            rides.asReversed().take(40).forEachIndexed { i, r ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.fillMaxWidth().clickable { open = if (open == r.startMs) null else r.startMs }.padding(vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(fmt.format(java.util.Date(r.startMs)), fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text("%.1f km · %.0f ml · ₹%.0f".format(r.distanceKm, r.fuelMl, r.fuelMl / 1000 * price), fontSize = 12.sp, color = muted)
                    }
                    ThinBar(((r.kmPerL ?: 0.0) / best).toFloat(), Modifier.padding(top = 8.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(r.kmPerL?.let { "%.0f km/l".format(it) } ?: "km/l after 3 km", fontSize = 12.sp, color = muted, modifier = Modifier.weight(1f))
                        Text("Smooth ${r.score}", fontSize = 12.sp, color = muted)
                    }
                    if (open == r.startMs) {
                        Spacer(Modifier.height(8.dp))
                        Text("${r.minutes} min · avg ${r.avgMovingKmh} · top ${r.topSpeedKmh} km/h · max ${r.maxRpm} rpm", fontSize = 12.sp)
                        RideTimelineView(r.timeline, r.startMs)
                        r.breakdown?.let { RideBreakdownView(it) }
                        Text("harsh brakes ${r.harshBrakes} · harsh accel ${r.harshAccels} · throttle jerks ${r.throttleJerks} · over-rev ${r.overRevSec}s · lugging ${r.luggingSec}s",
                            fontSize = 12.sp, color = muted)
                    }
                }
            }
        }
    }
}

/** Tools: Lab / Games / Log as three icons; the open one outlined like the bottom bar. */
@Composable
fun ToolsSwitch(selected: String, onSelect: (String) -> Unit) {
    val items = listOf(Triple("Lab", LineIcons.Flask, "Lab"), Triple("Games", LineIcons.Game, "Games"), Triple("Log", LineIcons.ListLines, "Log"))
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceAround) {
        items.forEach { (key, icon, label) ->
            val on = key == selected
            Column(
                Modifier.clickable { onSelect(key) }.then(if (on) Modifier.border(1.5.dp, accent, RoundedCornerShape(16.dp)) else Modifier)
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, label, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSurface)
                Text(label, fontSize = 13.sp, color = if (on) MaterialTheme.colorScheme.onSurface else muted, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
