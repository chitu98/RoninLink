package dev.roninlink

import dev.roninlink.ui.theme.PillButton
import dev.roninlink.ui.theme.TonalButton
import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.RoninTheme
import dev.roninlink.ui.theme.accent
import dev.roninlink.ui.theme.muted
import dev.roninlink.ui.theme.cardColors
import dev.roninlink.ui.theme.cardBorder
import dev.roninlink.ui.theme.LiveValue
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.provider.ContactsContract
import android.view.KeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.protocol.Guidance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


@Composable
private fun SwitchRow(label: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
            Column { Text(label); Text(sub, fontSize = 12.sp, color = muted) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 14.sp)
    }
}

/**
 * A choice from a long list as a dropdown (0.21, rider 4 Dec 2026: radio lists were too long). [options] =
 * (value, label); the button shows the selected label.
 */
@Composable
fun Dropdown(title: String, options: List<Pair<String, String>>, selected: String, leading: (@Composable (String) -> Unit)? = null, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second ?: options.firstOrNull()?.second.orEmpty()
    Column(Modifier.fillMaxWidth()) {
        Text(title, fontSize = 13.sp, color = muted)
        androidx.compose.foundation.layout.Box {
            TonalButton(shape = Corner, onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                leading?.let { it(selected); Spacer(Modifier.padding(4.dp)) }
                Text(current, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Text(" ▾")
            }
            androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (v, label) ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text((if (v == selected) "✓ " else "") + label, fontSize = 14.sp) },
                        leadingIcon = leading?.let { l -> { l(v) } },
                        onClick = { open = false; onSelect(v) },
                    )
                }
            }
        }
    }
}

/** Ride tab: navigation text line, side-icon hints, coach mode, brightness. */
@Composable
fun NavigationSettings() {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(Prefs.streetText(ctx)) }
    var mode by remember { mutableStateOf(Prefs.textMode(ctx)) }
    var hints by remember { mutableStateOf(Prefs.sideHints(ctx)) }
    var coach by remember { mutableStateOf(Prefs.coach(ctx)) }
    var bright by remember { mutableIntStateOf(Prefs.brightness(ctx)) }
    val link by RideHub.link.collectAsState()
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Navigation on the cluster", fontWeight = FontWeight.Bold)
            SwitchRow("Street names on the text line", "Long names scroll; still under 100 m", text) { text = it; Prefs.setStreetText(ctx, it) }
            if (text) Guidance.Mode.entries.forEach { m ->
                Choice(m.label, mode == m) { mode = m; Prefs.setTextMode(ctx, m) }
            }
            SwitchRow(
                "Turn hints on the signal / battery icons",
                "Empty when going straight. Left turn: signal icon counts down from 400 m and blinks under 50 m; right turn: battery icon. Keep/exit/fork: slow blink early.",
                hints,
            ) { hints = it; Prefs.setSideHints(ctx, it) }
            SwitchRow(
                "Coach mode (no navigation)",
                "Arrow area while riding: ↑ shift up, ↓ shift down, ◎ sweet spot, ⊖ ease off; km/l every 3 min; break after 2 h",
                coach,
            ) { coach = it; Prefs.setCoach(ctx, it) }
            Text("Cluster brightness", fontSize = 14.sp)
            // the Ronin dims only at 20–50 %; 60–100 % all look like full, and 10 % jumps to full (rider, 1 Dec)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(2 to "20%", 3 to "30%", 4 to "40%", 5 to "50%", 10 to "Max").forEach { (lv, label) ->
                    val chosen = bright == lv
                    if (chosen) PillButton(shape = Corner, enabled = link == Link.READY, onClick = { RideService.instance?.setBrightness(lv) }, modifier = Modifier.weight(1f)) { Text(label, fontSize = 12.sp) }
                    else TonalButton(shape = Corner, enabled = link == Link.READY, onClick = { bright = lv; RideService.instance?.setBrightness(lv) }, modifier = Modifier.weight(1f)) { Text(label, fontSize = 12.sp) }
                }
            }
            Text("Applied again at every connection once set.", fontSize = 12.sp, color = muted)
        }
    }
}

/** Move item [i] one place up (d = -1) or down (d = 1). */
private fun <T> List<T>.moved(i: Int, d: Int): List<T> {
    val j = i + d
    if (i !in indices || j !in indices) return this
    return toMutableList().also { val t = it[i]; it[i] = it[j]; it[j] = t }
}

/** ▲ ▼ buttons for reordering a list row. */
@Composable
private fun UpDown(i: Int, size: Int, onMove: (Int) -> Unit) {
    androidx.compose.material3.TextButton(enabled = i > 0, onClick = { onMove(-1) }) { Text("▲") }
    androidx.compose.material3.TextButton(enabled = i < size - 1, onClick = { onMove(1) }) { Text("▼") }
}

/**
 * In-app timing settings (rider 2 Dec 2026): override config.json. Each row: value, − / +, and "Default" to go
 * back to the remote value.
 */
@Composable
private fun TimingSettings() {
    val ctx = LocalContext.current
    val cfg by RideHub.config.collectAsState()
    @Composable
    fun row(title: String, key: String, value: Long, remote: Long, step: Long, min: Long, max: Long, show: (Long) -> String) {
        val own = Remote.Local.get(key) != null
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp)
                Text(show(value) + if (own) " (yours; default ${show(remote)})" else " (default)", fontSize = 12.sp, color = if (own) accent else muted, style = LiveValue)
            }
            TonalButton(shape = Corner, enabled = value > min, onClick = { Remote.Local.set(ctx, key, (value - step).coerceAtLeast(min)) }) { Text("−") }
            Spacer(Modifier.padding(2.dp))
            TonalButton(shape = Corner, enabled = value < max, onClick = { Remote.Local.set(ctx, key, (value + step).coerceAtMost(max)) }) { Text("+") }
            if (own) androidx.compose.material3.TextButton(onClick = { Remote.Local.set(ctx, key, null) }) { Text("Default") }
        }
    }
    Text("Timing", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    row("Menu: time per item", Remote.Local.MENU_ITEM_MS, cfg.menuItemMs, Remote.base.menuItemMs, 500, 1500, 10_000) { "%.1f s".format(it / 1000.0) }
    row("Turn arrows on the text line from", Remote.Local.TEXT_ARROW_M, cfg.textArrowBelowM.toLong(), Remote.base.textArrowBelowM.toLong(), 50, 0, 400) { if (it == 0L) "off" else "$it m" }
    row("Arrows / street name switch every", Remote.Local.ARROW_FLASH_MS, cfg.arrowFlashMs, Remote.base.arrowFlashMs, 500, 0, 5_000) { if (it == 0L) "off (arrows only)" else "%.1f s".format(it / 1000.0) }
}

/** Ride tab: what a long press of the i-button does. */
@Composable
fun IButtonSettings() {
    val ctx = LocalContext.current
    var action by remember { mutableStateOf(Prefs.iAction(ctx)) }
    var items by remember { mutableStateOf(Prefs.menuItems(ctx)) }
    var favs by remember { mutableStateOf(Prefs.favourites(ctx)) }
    var music by remember { mutableStateOf(Prefs.musicApp(ctx)) }
    val apps = remember { Actions.musicApps(ctx) }
    var canCall by remember { mutableStateOf(Actions.canCall(ctx)) }
    val askCall = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canCall = it }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data
        if (r.resultCode == Activity.RESULT_OK && uri != null) {
            runCatching {
                ctx.contentResolver.query(
                    uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                    null, null, null,
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val name = c.getString(0).orEmpty(); val number = c.getString(1).orEmpty()
                        favs = (favs.filter { it.value != number } + Prefs.Entry(name, number)).take(5)
                        Prefs.setFavourites(ctx, favs)
                        RideHub.log("FAVOURITE added: $name (${favs.size} now)")
                    }
                }
            }
            if (!Actions.canCall(ctx)) askCall.launch(Manifest.permission.CALL_PHONE)
        }
    }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("i-button (long press)", fontWeight = FontWeight.Bold)
            Text(
                "The bike only reports a long press (about 1 s). A second long press within 5 s opens the menu: items show " +
                    "on the text line one by one, every few seconds; long-press again to pick the one showing.",
                fontSize = 12.sp, color = muted,
            )
            Dropdown("One long press does", IAction.entries.filter { it != IAction.OFF && it.pickable }.map { it.name to it.label }, action.name) {
                action = IAction.valueOf(it); Prefs.setIAction(ctx, action)
            }
            Text("Menu items", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            Text("Shown on the cluster in this order. Tick to include, ▲ ▼ to move.", fontSize = 12.sp, color = muted)
            val others = IAction.entries.filter { it.inMenu && it !in items }
            (items + others).forEach { a ->
                val i = items.indexOf(a)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = i >= 0, onCheckedChange = { on ->
                        items = if (on) items + a else items - a
                        Prefs.setMenuItems(ctx, items)
                    })
                    Text(
                        (if (i >= 0) "${i + 1}. " else "") + "${a.menu} · ${a.label}", fontSize = 14.sp,
                        color = if (i >= 0) androidx.compose.ui.graphics.Color.Unspecified else muted, modifier = Modifier.weight(1f),
                    )
                    if (i >= 0) UpDown(i, items.size) { d -> items = items.moved(i, d); Prefs.setMenuItems(ctx, items) }
                }
            }
            var smart by remember { mutableStateOf(Prefs.smartMenu(ctx)) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    Column {
                    Text("Smart order")
                    Text("Ringing: ANSWER, REJECT first. Navigating: NAV INFO, SHARE ETA, FUEL, STOP NAV. Music: NEXT SONG. Then your order.", fontSize = 12.sp, color = muted)
                }
                }
                Switch(checked = smart, onCheckedChange = { smart = it; Prefs.setSmartMenu(ctx, it) })
            }
            TimingSettings()
            ModeButtonSettings()
            NewItemPermissions(favs)
            Text("Favourite contacts (CALL; up to 5, chosen in a submenu when more than one)", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            favs.forEachIndexed { i, f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${f.name}", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    UpDown(i, favs.size) { d -> favs = favs.moved(i, d); Prefs.setFavourites(ctx, favs) }
                    TonalButton(shape = Corner, onClick = { favs = favs - f; Prefs.setFavourites(ctx, favs) }) { Text("Remove") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TonalButton(shape = Corner, enabled = favs.size < 5, onClick = {
                    pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                }) { Text("Add favourite") }
                if (favs.isNotEmpty() && !canCall) TonalButton(shape = Corner, onClick = { askCall.launch(Manifest.permission.CALL_PHONE) }) { Text("Allow calls") }
            }
            var bg by remember { mutableStateOf(Actions.canOpenFromBackground(ctx)) }
            if (!bg) {
                Text(
                    "Voice assistant and Ride to need \"Display over other apps\" to open while the phone is in your pocket.",
                    fontSize = 13.sp, color = accent,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(shape = Corner, onClick = {
                        SafeOpen.open(ctx, Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}")), "overlay settings")
                    }) { Text("Allow") }
                    TonalButton(shape = Corner, onClick = { bg = Actions.canOpenFromBackground(ctx) }) { Text("I have allowed it") }
                }
            }
            Text("Music app to start when nothing is playing", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            Dropdown("Music app", listOf("" to "Last one that played (${Prefs.lastMusicApp(ctx).ifBlank { "none yet" }})") + apps, music) {
                music = it; Prefs.setMusicApp(ctx, it)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(shape = Corner, onClick = { RideService.instance?.onIButtonLong(simulated = true) }) { Text("Try it (as a long press)") }
            }
            val marks = Prefs.marks(ctx)
            if (marks.isNotEmpty()) Text("Marked: " + marks.takeLast(3).reversed().joinToString(" · "), fontSize = 12.sp, color = muted)
            Text("Intercom button: not in this build (it would take over your music's play/pause).", fontSize = 12.sp, color = muted)
        }
    }
}

/** Ride tab: up to 5 places for "Ride to …" buttons and the i-button NAV menu. */
@Composable
fun PlacesCard() {
    val ctx = LocalContext.current
    var places by remember { mutableStateOf(Prefs.places(ctx)) }
    var name by remember { mutableStateOf("") }
    var addr by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Saved places", fontWeight = FontWeight.Bold)
            Text("Up to 5. The first one is \"Ride home\" (and the home-screen shortcut). On the bike: NAV in the i-button menu.", fontSize = 12.sp, color = muted)
            places.forEachIndexed { i, pl ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${i + 1}. ${pl.name}", fontSize = 14.sp)
                        Text(pl.value, fontSize = 12.sp, color = muted)
                    }
                    UpDown(i, places.size) { d -> places = places.moved(i, d); Prefs.setPlaces(ctx, places) }
                    TonalButton(shape = Corner, onClick = { places = places - pl; Prefs.setPlaces(ctx, places) }) { Text("Remove") }
                }
            }
            if (places.size < 5) {
                androidx.compose.material3.OutlinedTextField(name, { name = it.take(20) }, label = { Text("Name (Home, Office …)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                androidx.compose.material3.OutlinedTextField(addr, { addr = it }, label = { Text("Address, place name or lat,lng") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                PillButton(shape = Corner, enabled = name.isNotBlank() && addr.isNotBlank(), onClick = {
                    places = places + Prefs.Entry(name.trim(), addr.trim()); Prefs.setPlaces(ctx, places); name = ""; addr = ""
                }) { Text("Add place") }
            }
        }
    }
}

/** Ride tab: live coach state while it is on. */
@Composable
fun CoachLive() {
    val kind by RideHub.coachKind.collectAsState()
    val score by RideHub.coachScore.collectAsState()
    val k = kind ?: return
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp)) {
            Text("Coach", fontWeight = FontWeight.Bold)
            Text(k.label, fontSize = 22.sp, color = accent, style = LiveValue)
            score?.let { Text("Sweet spot $it % of this ride", fontSize = 13.sp, color = muted) }
        }
    }
}

/** Lab: tests downloaded without an APK update, music and i-button tools. */
@Composable
fun LabExtras(ready: Boolean, busy: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val recipes by RideHub.recipes.collectAsState()
    val runs by RideHub.recipeRuns.collectAsState()
    val track by RideHub.track.collectAsState()
    var result by remember { mutableStateOf(Remote.lastResult) }
    var note by remember { mutableStateOf("") }
    val svc = RideService.instance

    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Downloaded tests", fontWeight = FontWeight.Bold)
            Text("New tests arrive here without an app update. They run only when the bike is stopped.", fontSize = 13.sp)
            TonalButton(shape = Corner, onClick = { scope.launch { result = withContext(Dispatchers.IO) { Remote.refresh(ctx) } } }) { Text("Check for tests") }
            Text("Last check: $result", fontSize = 12.sp, color = muted)
            val fmt = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault())
            @Suppress("UNUSED_EXPRESSION") runs   // re-read the marks after a test finishes
            var done by remember { mutableStateOf(Prefs.testsDone(ctx)) }
            var deleted by remember { mutableStateOf(Prefs.testsDeleted(ctx)) }
            var showDone by remember { mutableStateOf(false) }
            var undo by remember { mutableStateOf<Remote.Recipe?>(null) }       // 0.22.2: Delete can be undone
            androidx.compose.runtime.LaunchedEffect(undo) { if (undo != null) { kotlinx.coroutines.delay(8_000); undo = null } }
            undo?.let { u ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Deleted: ${u.title.take(30)}", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    PillButton(shape = Corner, onClick = { deleted = deleted - u.id; Prefs.setTestsDeleted(ctx, deleted); undo = null }) { Text("Undo") }
                }
            }
            val visible = recipes.filter { it.id !in deleted }
            val (finished, open) = visible.partition { it.id in done }

            @Composable
            fun TestRow(r: Remote.Recipe, isDone: Boolean) {
                val ran = Prefs.recipeRan(ctx, r.id)
                Column(Modifier.padding(top = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (ran == 0L) "NEW" else "✓ ran ${fmt.format(java.util.Date(ran))}",
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (ran == 0L) accent else RoninTheme.ext.good,
                        )
                        Spacer(Modifier.padding(4.dp))
                        Text(r.title.replace(Regex("^(NEW · |✓ done · )"), ""), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    if (!isDone && r.help.isNotBlank()) Text(r.help, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isDone) {
                            PillButton(shape = Corner, enabled = ready && !busy, onClick = { note = svc?.runRecipe(r) ?: "" }) { Text("Run (${r.steps.size})") }
                            TonalButton(shape = Corner, enabled = busy, onClick = { svc?.labStop() }) { Text("Stop") }
                            TonalButton(shape = Corner, onClick = { done = done + r.id; Prefs.setTestsDone(ctx, done) }) { Text("Done") }
                        } else {
                            TonalButton(shape = Corner, onClick = { done = done - r.id; Prefs.setTestsDone(ctx, done) }) { Text("Back to list") }
                        }
                        TonalButton(shape = Corner, onClick = { deleted = deleted + r.id; Prefs.setTestsDeleted(ctx, deleted); undo = r }) { Text("Delete") }
                    }
                }
            }

            open.sortedBy { if (Prefs.recipeRan(ctx, it.id) == 0L) 0 else 1 }.forEach { TestRow(it, false) }
            if (open.isEmpty()) Text("No open tests.", fontSize = 13.sp, color = muted)
            if (finished.isNotEmpty()) {
                TonalButton(shape = Corner, onClick = { showDone = !showDone }) { Text((if (showDone) "▾ " else "▸ ") + "Done (${finished.size})") }
                if (showDone) finished.forEach { TestRow(it, true) }
            }
            if (deleted.isNotEmpty()) TonalButton(shape = Corner, onClick = { deleted = emptySet(); Prefs.setTestsDeleted(ctx, deleted) }) {
                Text("Restore ${deleted.size} deleted")
            }
            if (note.isNotEmpty()) Text(note, color = RoninTheme.ext.bad)
        }
    }

    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Music and i-button test", fontWeight = FontWeight.Bold)
            Text("Play something in your music app first. Listen in the helmet.", fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TonalButton(shape = Corner, onClick = { Actions.media(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS) }) { Text("⏮") }
                TonalButton(shape = Corner, onClick = { Actions.playPause(ctx) }) { Text("⏯") }
                TonalButton(shape = Corner, onClick = { Actions.nextTrack(ctx) }) { Text("⏭") }
                TonalButton(shape = Corner, enabled = ready, onClick = { svc?.labShowSong() }) { Text("Show song") }
            }
            Text("Now playing: ${track ?: "–"}", fontSize = 12.sp, color = muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(shape = Corner, onClick = { svc?.onIButtonLong(simulated = true) }) { Text("Simulate long press") }
                TonalButton(shape = Corner, onClick = { svc?.runAction(IAction.STATUS) }) { Text("Speak status") }
            }
        }
    }
    // character test removed in 0.22.3 (rider 5 Dec 2026)
}


/** MODE button gestures (rider's picks M1 M2 M3 M5, 3 Dec 2026). Every MODE press also switches Urban/Rain. */
@Composable
private fun ModeButtonSettings() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(Prefs.modeGestures(ctx)) }
    var dbl by remember { mutableStateOf(Prefs.modeDouble(ctx)) }
    Text("MODE button", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
            Text(
            "Each press still switches Urban/Rain. Menu open: press = next item. Parked: press = next info (range, trip, " +
                "engine, battery, ETA). Double press = shortcut below (mode ends as before). Hold 4 s = back / close.",
            fontSize = 12.sp, color = muted,
        )
        }
        Switch(checked = on, onCheckedChange = { on = it; Prefs.setModeGestures(ctx, it) })
    }
    var back by remember { mutableStateOf(Prefs.modeMenuBack(ctx)) }
    var cues by remember { mutableStateOf(Prefs.buttonCues(ctx)) }
    var learnOn by remember { mutableStateOf(Prefs.menuLearning(ctx)) }
    if (on) {
        Text("MODE while the menu shows", fontSize = 13.sp)
        Choice("Back one item (the menu moves forward by itself)", back) { back = true; Prefs.setModeMenuBack(ctx, true) }
        Choice("Next item", !back) { back = false; Prefs.setModeMenuBack(ctx, false) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
            Text(
            "Beeps in the helmet. i-button: hold ~1 s until the beep, let go; wait for the \"ready\" chime (5–6 s) before " +
                "the next press. MODE: a short pip = press seen; keep holding ~3 s until the double beep = back / close.",
            fontSize = 12.sp, color = muted,
        )
        }
        Switch(checked = cues, onCheckedChange = { cues = it; Prefs.setButtonCues(ctx, it) })
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
            Column {
            Text("Learn menu order", fontSize = 14.sp)
            Text("What you pick at this time of day comes first (e.g. WORK in the morning, HOME after 6 pm).", fontSize = 12.sp, color = muted)
        }
        }
        Switch(checked = learnOn, onCheckedChange = { learnOn = it; Prefs.setMenuLearning(ctx, it) })
    }
    if (learnOn) TonalButton(shape = Corner, onClick = { Prefs.setMenuLearn(ctx, null) }) { Text("Forget learned order") }
    if (on) {
        Dropdown("Double press does", listOf(IAction.NAV_INFO, IAction.STATUS, IAction.DASH, IAction.ENGINE, IAction.SHARE_ETA,
            IAction.NEXT, IAction.PLAY_PAUSE, IAction.MARK, IAction.REPORT, IAction.MENU, IAction.OFF).map { it.name to it.label }, dbl.name) {
            dbl = IAction.valueOf(it); Prefs.setModeDouble(ctx, dbl)
        }
    }
}

/** Permissions and the contact for the 0.17 items: ANSWER/REJECT, SHARE ETA (SMS + location). */
@Composable
private fun NewItemPermissions(favs: List<Prefs.Entry>) {
    val ctx = LocalContext.current
    var answer by remember { mutableStateOf(Actions.canAnswer(ctx)) }
    var sms by remember { mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    var loc by remember { mutableStateOf(Actions.canLocate(ctx)) }
    var to by remember { mutableStateOf(Prefs.shareEtaTo(ctx)) }
    val askAnswer = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { answer = it }
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { sms = it }
    val askLoc = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { loc = Actions.canLocate(ctx) }
    Text("ANSWER / REJECT and SHARE ETA", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    Text(
        "While the phone rings, a long press opens the menu with ANSWER and REJECT first. SHARE ETA texts your ETA " +
            "(and where you are, if allowed) to the contact below.", fontSize = 12.sp, color = muted,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!answer) TonalButton(shape = Corner, onClick = { askAnswer.launch(Manifest.permission.ANSWER_PHONE_CALLS) }) { Text("Allow answering") }
        if (!sms) TonalButton(shape = Corner, onClick = { askSms.launch(Manifest.permission.SEND_SMS) }) { Text("Allow SMS") }
        if (!loc) TonalButton(shape = Corner, onClick = {
            askLoc.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }) { Text("Allow location") }
    }
    if (favs.isEmpty()) Text("Add a favourite contact below for SHARE ETA.", fontSize = 12.sp, color = accent)
    else if (favs.size > 1) {
        Dropdown("SHARE ETA goes to", favs.map { it.value to it.name }, to.ifBlank { favs.first().value }) { to = it; Prefs.setShareEtaTo(ctx, it) }
    }
}


/** Ride tab: choose the picture for each Coach hint and i-menu item (rider 3 Dec 2026). */
@Composable
fun IconSettings() {
    val ctx = LocalContext.current
    val cfg by RideHub.config.collectAsState()
    var open by remember { mutableStateOf<String?>(null) }
    var ver by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf<String?>(null) }
    val coach = listOf(
        Triple("COACH_SHIFT_UP", "Coach: shift up", dev.roninlink.protocol.Coach.Kind.SHIFT_UP.code),
        Triple("COACH_SHIFT_DOWN", "Coach: shift down", dev.roninlink.protocol.Coach.Kind.SHIFT_DOWN.code),
        Triple("COACH_SWEET", "Coach: sweet spot", dev.roninlink.protocol.Coach.Kind.SWEET.code),
        Triple("COACH_EASE", "Coach: ease off", dev.roninlink.protocol.Coach.Kind.EASE.code),
        Triple("COACH_BREAK", "Coach: take a break", 0x4E),
    )
    val menu = listOf("PLACE" to "Menu: places (HOME, WORK…)") + IAction.entries.filter { it.inMenu || it == IAction.ANSWER }
        .map { it.name to "Menu: ${it.menu}" }
    val rows = coach + menu.map { (k, l) -> Triple("MENU_$k", l, cfg.menuIcons[k] ?: dev.roninlink.protocol.TurnCodes.BLANK) }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Cluster icons", fontWeight = FontWeight.Bold)
            Text("Picture in the arrow area for each Coach hint and menu item (only when not navigating). Tap one to change it; " +
                "\"Show on bike\" works parked.", fontSize = 12.sp, color = muted)
            msg?.let { Text(it, fontSize = 12.sp, color = accent) }
            rows.forEach { (key, label, def) ->
                val mine = remember(ver) { Prefs.icon(ctx, key) }
                val now = mine ?: def
                Row(Modifier.fillMaxWidth().clickable { open = if (open == key) null else key }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconThumb(now); Spacer(Modifier.padding(4.dp))
                    Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(dev.roninlink.protocol.Icons.name(now) + if (mine == null) " (default)" else "", fontSize = 12.sp, color = muted)
                }
                if (open == key) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TonalButton(shape = Corner, enabled = now != dev.roninlink.protocol.TurnCodes.BLANK, onClick = { msg = RideService.instance?.previewIcon(now) }) { Text("Show on bike") }
                        TonalButton(shape = Corner, onClick = { Prefs.setIcon(ctx, key, null); ver++ }) { Text("Default") }
                    }
                    Dropdown("Picture", listOf(dev.roninlink.protocol.TurnCodes.BLANK.toString() to "Blank (no picture)") +
                        dev.roninlink.protocol.Icons.all.map { it.code.toString() to "%02X · %s".format(it.code, it.name) }, now.toString(),
                        leading = { v -> v.toIntOrNull()?.let { IconThumb(it, 24.dp) } }) { v ->
                        val code = v.toInt()
                        Prefs.setIcon(ctx, key, code); ver++
                        if (code != dev.roninlink.protocol.TurnCodes.BLANK) msg = RideService.instance?.previewIcon(code)
                    }
                }
            }
        }
    }
}
