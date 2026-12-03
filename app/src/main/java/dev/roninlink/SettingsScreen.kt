package dev.roninlink

import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.accent
import dev.roninlink.ui.theme.cardBorder
import dev.roninlink.ui.theme.cardColors
import dev.roninlink.ui.theme.muted

/**
 * Every simple on/off option, described once (0.18 restructure, rider 3 Dec 2026: "the app is too cluttered").
 * The Settings tab draws, searches and saves these; the feature reads them with [Prefs.bool] or its named getter
 * (same key). A new option = one line here.
 */
object SettingsRegistry {
    const val FEATURES = "Voice & features"

    data class Toggle(val key: String, val title: String, val help: String, val default: Boolean, val group: String)

    val toggles = listOf(
        Toggle("songOnCluster", "Song title on cluster", "10 s when the track changes (not near a turn)", true, FEATURES),
        Toggle("warmUpGuide", "Warm-up guide", "After a cold start: WARMING UP, then EASY <4000 until 70 °C, NO REDLINE until 80 °C", true, FEATURES),
        Toggle("spokenAlerts", "Spoken alerts in helmet", "Low fuel, battery, engine hot, chain due", true, FEATURES),
    )

    fun matches(t: Toggle, q: String) = q.isBlank() || q.lowercase().split(' ').filter { it.isNotBlank() }
        .all { w -> (t.title + " " + t.help + " " + t.group).lowercase().contains(w) }
}

/** One settings section: a title, words to find it by, and its content. */
private class Section(val title: String, val keywords: String, val content: @Composable (query: String) -> Unit)

/** Settings tab: grouped sections, collapsed, with a search box. */
@Composable
fun SettingsTab() {
    var query by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf("") }
    val sections = listOf(
        Section("Bike & cluster", "rider name welcome text 24 hour clock forget bike") { BikeBasics() },
        Section("Navigation & places", "street names text line side hints turn coach brightness places home work office ride to") {
            NavigationSettings(); PlacesCard()
        },
        Section("i-button, menu & MODE", "menu items order favourites contacts call music app timing mode double press hold beeps cues learn smart answer reject share eta assistant") {
            IButtonSettings()
        },
        Section("Cluster icons", "icons pictures arrow coach menu flag fuel") { IconSettings() },
        Section(SettingsRegistry.FEATURES, "voice song title warm-up spoken alerts auto-reply sms missed calls") { q -> FeatureToggles(q) },
        Section("Fuel", "petrol price cost litre") { FuelSettings() },
    )
    val words = query.lowercase().split(' ').filter { it.isNotBlank() }
    fun hit(s: Section) = words.all { w -> (s.title + " " + s.keywords).lowercase().contains(w) } ||
        (s.title == SettingsRegistry.FEATURES && SettingsRegistry.toggles.any { SettingsRegistry.matches(it, query) })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            query, { query = it.take(40) }, label = { Text("Search settings") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        val shown = sections.filter { words.isEmpty() || hit(it) }
        if (shown.isEmpty()) Text("Nothing found for \"$query\".", fontSize = 13.sp, color = muted)
        shown.forEach { s ->
            val expanded = words.isNotEmpty() || open == s.title
            Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                Row(
                    Modifier.fillMaxWidth().clickable { open = if (open == s.title) "" else s.title }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(s.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(if (expanded) "▲" else "▼", color = muted)
                }
            }
            if (expanded) s.content(query)
        }
    }
}

/** Welcome text, 24-hour clock, forget the bike. */
@Composable
private fun BikeBasics() {
    val ctx = LocalContext.current
    var rider by remember { mutableStateOf(Prefs.riderName(ctx)) }
    var use24 by remember { mutableStateOf(Prefs.use24h(ctx, DateFormat.is24HourFormat(ctx))) }
    var saved by remember { mutableStateOf(Prefs.address(ctx)) }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = rider, onValueChange = { rider = it.take(40); Prefs.setRiderName(ctx, rider) },
                label = { Text("Welcome text on cluster (up to 40, long text scrolls)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Text("Long-press the app icon for a \"Ride home\" shortcut.", fontSize = 12.sp, color = muted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = use24, onCheckedChange = { use24 = it; Prefs.setUse24h(ctx, it) })
                Spacer(Modifier.padding(4.dp))
                Text("24-hour clock on cluster")
            }
            if (saved != null) OutlinedButton(shape = Corner, onClick = {
                RideService.start(ctx, RideService.ACTION_DISCONNECT)
                Prefs.forgetBike(ctx); saved = null; RideHub.prefsVersion.value++
            }) { Text("Forget this bike") }
        }
    }
}

@Composable
private fun FuelSettings() {
    val ctx = LocalContext.current
    var petrol by remember { mutableStateOf(Prefs.petrolPrice(ctx).toString()) }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = petrol, onValueChange = { v -> petrol = v.filter { it.isDigit() || it == '.' }.take(6); petrol.toDoubleOrNull()?.let { Prefs.setPetrolPrice(ctx, it) } },
                label = { Text("Petrol price ₹/litre (for ride cost)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
    }
}

/** The registry's toggles (filtered by the search) plus the ones that need a permission or a text. */
@Composable
private fun FeatureToggles(query: String) {
    val ctx = LocalContext.current
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SettingsRegistry.toggles.filter { SettingsRegistry.matches(it, query) }.forEach { t ->
                var on by remember(t.key) { mutableStateOf(Prefs.bool(ctx, t.key, t.default)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = on, onCheckedChange = { on = it; Prefs.setBool(ctx, t.key, it) })
                    Spacer(Modifier.padding(4.dp))
                    Column {
                        Text(t.title)
                        Text(t.help, fontSize = 12.sp, color = muted)
                    }
                }
            }
            if (Prefs.spokenAlerts(ctx)) OutlinedButton(shape = Corner, onClick = { RideService.instance?.alert("RoninLink voice check.", "VOICE OK", "ALERT test") }) { Text("Test voice") }
            AutoReplySetting()
        }
    }
}

@Composable
private fun AutoReplySetting() {
    val ctx = LocalContext.current
    var reply by remember { mutableStateOf(Prefs.autoReply(ctx)) }
    var replyText by remember { mutableStateOf(Prefs.autoReplyText(ctx)) }
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        reply = AutoReply.hasPermissions(ctx); Prefs.setAutoReply(ctx, reply)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = reply, onCheckedChange = { on ->
            if (on && !AutoReply.hasPermissions(ctx)) askSms.launch(AutoReply.PERMISSIONS)
            else { reply = on; Prefs.setAutoReply(ctx, on) }
        })
        Spacer(Modifier.padding(4.dp))
        Column {
            Text("Auto-reply to missed calls while riding")
            Text("Sends an SMS once per caller per 30 min", fontSize = 12.sp, color = muted)
        }
    }
    if (reply) OutlinedTextField(
        replyText, { replyText = it.take(140); Prefs.setAutoReplyText(ctx, replyText) },
        label = { Text("Auto-reply text") }, modifier = Modifier.fillMaxWidth(),
    )
}

/** A row of choices at the top of a tab that holds several pages (Bike, Tools). */
@Composable
fun SubTabs(items: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { name ->
            if (name == selected) androidx.compose.material3.Button(shape = Corner, onClick = { onSelect(name) }) { Text(name) }
            else OutlinedButton(shape = Corner, onClick = { onSelect(name) }) { Text(name, color = accent) }
        }
    }
}
