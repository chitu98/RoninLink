package dev.roninlink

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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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

private val Amber = Color(0xFFE8A33D)

@Composable
private fun SwitchRow(label: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.padding(4.dp))
        Column { Text(label); Text(sub, fontSize = 12.sp, color = Color.Gray) }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 14.sp)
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
    var bright by remember { mutableFloatStateOf(Prefs.brightness(ctx).takeIf { it > 0 }?.toFloat() ?: 6f) }
    val link by RideHub.link.collectAsState()
    Card(Modifier.fillMaxWidth()) {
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
            Text("Cluster brightness: ${bright.toInt() * 10} %", fontSize = 14.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(value = bright, onValueChange = { bright = it }, valueRange = 1f..10f, steps = 8, modifier = Modifier.weight(1f))
                Spacer(Modifier.padding(4.dp))
                Button(enabled = link == Link.READY, onClick = { RideService.instance?.setBrightness(bright.toInt()) }) { Text("Set") }
            }
            Text("Applied again at every connection once set. Check each step really dims the screen.", fontSize = 12.sp, color = Color.Gray)
        }
    }
}

/** Ride tab: what a long press of the i-button does. */
@Composable
fun IButtonSettings() {
    val ctx = LocalContext.current
    var action by remember { mutableStateOf(Prefs.iAction(ctx)) }
    var items by remember { mutableStateOf(Prefs.menuItems(ctx)) }
    var fav by remember { mutableStateOf(Prefs.favName(ctx)) }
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
                        Prefs.setFavourite(ctx, name, number); fav = name
                        RideHub.log("FAVOURITE set to $name")
                    }
                }
            }
            if (!Actions.canCall(ctx)) askCall.launch(Manifest.permission.CALL_PHONE)
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("i-button (long press)", fontWeight = FontWeight.Bold)
            Text(
                "The bike only reports a long press (about 1 s). A second long press within 5 s opens the menu: items show " +
                    "on the text line one by one, every 2 s; long-press again to pick the one showing.",
                fontSize = 12.sp, color = Color.Gray,
            )
            IAction.entries.filter { it != IAction.OFF }.forEach { a ->
                Choice(a.label, action == a) { action = a; Prefs.setIAction(ctx, a) }
            }
            Text("Menu items", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            IAction.entries.filter { it.inMenu }.forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = a in items, onCheckedChange = { on ->
                        items = if (on) IAction.entries.filter { it in items || it == a } else items - a
                        Prefs.setMenuItems(ctx, items)
                    })
                    Text("${a.menu} · ${a.label}", fontSize = 14.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                }) { Text(if (fav.isBlank()) "Pick favourite contact" else "Favourite: $fav") }
                if (fav.isNotBlank() && !canCall) OutlinedButton(onClick = { askCall.launch(Manifest.permission.CALL_PHONE) }) { Text("Allow calls") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { RideService.instance?.onIButtonLong(simulated = true) }) { Text("Try it (as a long press)") }
            }
            val marks = Prefs.marks(ctx)
            if (marks.isNotEmpty()) Text("Marked: " + marks.takeLast(3).reversed().joinToString(" · "), fontSize = 12.sp, color = Color.Gray)
            Text("Intercom button: not in this build (it would take over your music's play/pause).", fontSize = 12.sp, color = Color.Gray)
        }
    }
}

/** Ride tab: live coach state while it is on. */
@Composable
fun CoachLive() {
    val kind by RideHub.coachKind.collectAsState()
    val score by RideHub.coachScore.collectAsState()
    val k = kind ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Coach", fontWeight = FontWeight.Bold)
            Text(k.label, fontSize = 22.sp, color = Amber)
            score?.let { Text("Sweet spot $it % of this ride", fontSize = 13.sp, color = Color.Gray) }
        }
    }
}

/** Lab: tests downloaded without an APK update, music test, character test. */
@Composable
fun LabExtras(ready: Boolean, busy: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val recipes by RideHub.recipes.collectAsState()
    val track by RideHub.track.collectAsState()
    var result by remember { mutableStateOf(Remote.lastResult) }
    var note by remember { mutableStateOf("") }
    val svc = RideService.instance

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Downloaded tests", fontWeight = FontWeight.Bold)
            Text("New tests arrive here without an app update. They run only when the bike is stopped.", fontSize = 13.sp)
            OutlinedButton(onClick = { scope.launch { result = withContext(Dispatchers.IO) { Remote.refresh(ctx) } } }) { Text("Check for tests") }
            Text("Last check: $result", fontSize = 12.sp, color = Color.Gray)
            recipes.forEach { r ->
                Column(Modifier.padding(top = 6.dp)) {
                    Text(r.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    if (r.help.isNotBlank()) Text(r.help, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = ready && !busy, onClick = { note = svc?.runRecipe(r) ?: "" }) { Text("Run (${r.steps.size} steps)") }
                        OutlinedButton(enabled = busy, onClick = { svc?.labStop() }) { Text("Stop") }
                    }
                }
            }
            if (note.isNotEmpty()) Text(note, color = Color(0xFFFF6B6B))
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Music and i-button test", fontWeight = FontWeight.Bold)
            Text("Play something in your music app first. Listen in the helmet.", fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { Actions.media(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS) }) { Text("⏮") }
                OutlinedButton(onClick = { Actions.media(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }) { Text("⏯") }
                OutlinedButton(onClick = { Actions.media(ctx, KeyEvent.KEYCODE_MEDIA_NEXT) }) { Text("⏭") }
                OutlinedButton(enabled = ready, onClick = { svc?.labShowSong() }) { Text("Show song") }
            }
            Text("Now playing: ${track ?: "–"}", fontSize = 12.sp, color = Color.Gray)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { svc?.onIButtonLong(simulated = true) }) { Text("Simulate long press") }
                OutlinedButton(onClick = { svc?.runAction(IAction.STATUS) }) { Text("Speak status") }
            }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Character test", fontWeight = FontWeight.Bold)
            Text(
                "Looks for hidden symbols in the cluster font: 20 screens, 4 s each (80 s). Each screen starts with its code, " +
                    "e.g. \"80\" then 8 characters. Film the text line.",
                fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = ready && !busy, onClick = { svc?.labCharTest() }) { Text("Start") }
                OutlinedButton(enabled = busy, onClick = { svc?.labStop() }) { Text("Stop") }
            }
        }
    }
}
