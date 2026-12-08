package dev.roninlink

import dev.roninlink.ui.theme.TonalButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.protocol.MenuSlots
import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.RoninTheme
import dev.roninlink.ui.theme.accent
import dev.roninlink.ui.theme.cardBorder
import dev.roninlink.ui.theme.cardColors
import dev.roninlink.ui.theme.muted
import kotlinx.coroutines.delay

/** Re-check permissions every 2 s while shown (they change in Android's settings, outside the app). */
@Composable
private fun permTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2_000); tick++ } }
    return tick
}

/** Settings → Permissions (0.22.6): every permission with ✓ or Allow. */
@Composable
fun PermissionsSection() {
    val ctx = LocalContext.current
    val tick = permTick()
    var asked by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { asked++ }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Suppress("UNUSED_EXPRESSION") tick; @Suppress("UNUSED_EXPRESSION") asked
            Perms.all.forEach { p ->
                val ok = runCatching { p.granted(ctx) }.getOrDefault(true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text((if (ok) "✓ " else "") + p.title + if (!p.needed) " (optional)" else "", fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            color = if (ok) RoninTheme.ext.good else if (p.needed) accent else muted)
                        Text(p.why, fontSize = 12.sp, color = muted)
                    }
                    if (!ok) TonalButton(shape = Corner, onClick = {
                        runCatching {
                            if (p.runtime.isNotEmpty()) launcher.launch(p.runtime.toTypedArray())
                            else p.settings?.let { SafeOpen.open(ctx, it(ctx), p.title) }
                        }
                    }) { Text("Allow") }
                }
            }
            Text("If Allow shows nothing, Android has blocked the request: allow it in Android Settings → Apps → RoninLink → Permissions.",
                fontSize = 12.sp, color = muted)
        }
    }
}

/** Ride tab: one line when something the menu needs is missing; × hides it until the list changes. */
@Composable
fun PermissionNotice(onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val tick = permTick()
    @Suppress("UNUSED_EXPRESSION") tick
    val missing = Perms.missing(ctx).map { it.id }
    var hidden by remember { mutableStateOf(Prefs.str(ctx, "permNoticeHidden")) }
    val key = missing.sorted().joinToString(",")
    if (missing.isEmpty() || key == hidden) return
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${missing.size} permission${if (missing.size > 1) "s" else ""} missing", color = accent, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TonalButton(shape = Corner, onClick = onOpen) { Text("Open") }
            TonalButton(shape = Corner, onClick = { hidden = key; Prefs.setStr(ctx, "permNoticeHidden", key) }, modifier = Modifier.padding(start = 8.dp)) { Text("×") }
        }
    }
}

/** Settings → What's new (moved from the Log page). */
@Composable
fun WhatsNewList() {
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ReleaseNotes.all.take(4).forEach { n ->
                Text(n.version, fontSize = 13.sp, color = accent, fontWeight = FontWeight.Bold)
                n.items.forEach { Text("• $it", fontSize = 13.sp) }
            }
        }
    }
}

/** Settings → Reports (moved from the Log page): what was said with the menu's REPORT. */
@Composable
fun ReportsList() {
    val ctx = LocalContext.current
    val ver by Reports.version.collectAsState()
    val reports = remember(ver) { Reports.load(ctx).asReversed() }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (reports.isEmpty()) Text("No reports yet. Pick REPORT in the i-menu and say what went wrong.", fontSize = 13.sp, color = muted)
            val fmt = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault())
            reports.take(20).forEach { r -> Text("${fmt.format(java.util.Date(r.timeMs))} · ${r.text.ifBlank { "(marked, no words)" }}", fontSize = 13.sp) }
        }
    }
}

/** i-button & menu: the four fixed slots and when Work changes to Home (0.22.6). */
@Composable
fun MenuSlotsSettings() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(Prefs.bool(ctx, "fixedSlots", true)) }
    var slots by remember { mutableStateOf(Prefs.menuSlots(ctx)) }
    var hour by remember { mutableIntStateOf(Prefs.placeSwitchHour(ctx)) }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Main menu: 4 fixed items, then MORE", fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    Text("Same places every time, so you can count presses", fontSize = 13.sp)
                }
                androidx.compose.material3.Switch(checked = on, onCheckedChange = { on = it; Prefs.setBool(ctx, "fixedSlots", it) })
            }
            if (on) {
                val kinds = listOf(MenuSlots.AUTO to "ENGINE while warming, else most used", MenuSlots.PLACE to "Place for the time of day",
                    "CALL" to "CALL", MenuSlots.MUSIC to "Music (play / next)") +
                    IAction.entries.filter { it.inMenu && it.pickable && it.name !in setOf("CALL", "HOME", "PLAY_PAUSE", "NEXT") }.map { it.name to it.menu }
                slots.forEachIndexed { i, s ->
                    Dropdown("Item ${i + 1}", kinds, s) { pick -> slots = slots.toMutableList().also { it[i] = pick }; Prefs.setMenuSlots(ctx, slots) }
                }
                Dropdown("Work until, then Home", (10..18).map { "$it" to "%d:00".format(it) }, "$hour") { h -> hour = h.toInt(); Prefs.setPlaceSwitchHour(ctx, hour) }
                Text("Before ${hour}:00 the place item is Work (or Office), after it Home. While navigating it is NAV INFO.", fontSize = 12.sp, color = muted)
            }
        }
    }
}

/** Bike & cluster: how long to look for the bike before stopping (0.22.6). */
@Composable
fun StopLookingSetting() {
    val ctx = LocalContext.current
    var min by remember { mutableIntStateOf(Prefs.stopLookingMin(ctx)) }
    Dropdown("Stop looking for the bike after", listOf("1" to "1 min", "3" to "3 min", "5" to "5 min", "10" to "10 min", "0" to "Never"), "$min") {
        min = it.toInt(); Prefs.setStopLookingMin(ctx, min)
    }
    Text("After a ride the app stops searching once the bike has not been found for this long. With Wake up near the bike on, Android starts it again when the bike appears.",
        fontSize = 12.sp, color = muted)
}
