package dev.roninlink

import dev.roninlink.ui.theme.SoftField
import dev.roninlink.ui.theme.TonalButton
import kotlinx.coroutines.launch
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.collectAsState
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
        Toggle("warmUpVoice", "Speak the warm-up stages", "Once per stage in the helmet: ready to ride gently, no redline yet, engine warm after 6 minutes 56", true, FEATURES),
        Toggle("hotEngineAlert", "Hot engine alert", "ENGINE HOT on the cluster and spoken once when the running engine reaches 110 °C; again after it cooled below 100 °C", true, FEATURES),
        Toggle("spokenAlerts", "Spoken alerts in helmet", "Low fuel, battery, engine hot, chain due", true, FEATURES),
        Toggle("modeOnlyStopped", "MODE gestures only when stopped", "While moving the app ignores MODE (menu steps, double press, hold). The kill switch sits next to MODE", true, FEATURES),
        Toggle("refuelReminder", "Refuel reminder", "\"Refuel soon\" when the tank has less than 3 rides + 2 L (spoken, on the cluster, notification)", true, FEATURES),
        Toggle("warmIconCue", "Engine warm-up on the battery icon", "0 bars cold, 1 ready to ride gently (38 °C), 3 at 70 °C, 4 bars warm (80 °C); then the icon is normal again", true, FEATURES),
        Toggle("brightPulse", "Brightness pulse alerts", "The cluster dims and brightens for: turn now, incoming call, refuel soon", true, FEATURES),
        Toggle("shareEtaNoNav", "SHARE ETA without navigation", "Off: SHARE ETA only shows while Maps navigates (it has the arrival time). On: it can also send \"On my way\"", false, FEATURES),
        Toggle("connectNotice", "Notice when the bike connects", "A notification \"Bike connected · tap to open\" when the app is not open", true, FEATURES),
        Toggle("dashIdle", "Dash when the text line is free", "Ride km, ride km/l, live km/l, fuel used and cost (and engine °C while warming) and the Smooth score whenever nothing else shows. DASH in the menu shows one round at once and speaks it", true, FEATURES),
        Toggle("dashOverRoad", "Dash over the road name", "While navigating with the next turn more than 1 km away: one Dash page every 20 s over the road name", true, FEATURES),
        Toggle("devTools", "Developer tools in Lab", "Older experiments: button finder, clock and text, icon, arrow and distance tests", false, FEATURES),
        Toggle("spokenMenu", "Read the menu in the helmet", "Each i-menu item is spoken as it shows (\"Home… Work…\"), and the pick is confirmed", true, FEATURES),
    )

    fun matches(t: Toggle, q: String) = q.isBlank() || q.lowercase().split(' ').filter { it.isNotBlank() }
        .all { w -> (t.title + " " + t.help + " " + t.group).lowercase().contains(w) }
}

private const val PERMS = "Permissions"

/** One settings section: a title, words to find it by, and its content. */
private class Section(val title: String, val keywords: String, val content: @Composable (query: String) -> Unit)

/** Settings tab: grouped sections, collapsed, with a search box. */
@Composable
fun SettingsTab(start: String = "") {
    var query by rememberSaveable { mutableStateOf("") }
    val ctx0 = LocalContext.current
    // 0.22.6: Permissions opens by itself when something the menu needs is missing
    var open by rememberSaveable { mutableStateOf(start) }      // 0.23.1: the list first; Permissions shows "2 missing"
    @Suppress("UNUSED_VARIABLE") val unusedCtx = ctx0
    val goTo by RideHub.goTo.collectAsState()
    androidx.compose.runtime.LaunchedEffect(goTo) { if (goTo == "settings:perms") { open = PERMS; RideHub.goTo.value = null } }
    androidx.compose.runtime.LaunchedEffect(open) { FrameWatch.pages["Settings"] = open }
    val sections = listOf(
        Section(PERMS, "permissions allow call phone sms microphone overlay notification access bluetooth location unlock") { PermissionsSection() },
        Section("Look", "accent colour color theme background grey dark light numbers home icons bike photo picture") { LookSettings() },
        Section("Bike & cluster", "rider name welcome text 24 hour clock forget bike stop looking search minutes") { BikeBasics(); StopLookingSetting() },
        Section("Navigation & places", "street names text line side hints turn coach brightness places home work office ride to") {
            NavigationSettings(); PlacesCard()
        },
        Section("i-button, menu & MODE", "menu items order favourites contacts call music app timing mode double press hold beeps cues learn smart answer reject share eta assistant") {
            MenuSlotsSettings(); IButtonSettings(); IconSettings()
        },
        // 0.22.6: one voice section (was "Voice in the helmet" + "Voice & features"); cluster icons sit with the menu
        Section(SettingsRegistry.FEATURES, "voice speed pitch accent helmet device cues beep song title warm-up spoken alerts auto-reply sms missed calls dash developer") { q ->
            VoiceSettings(); FeatureToggles(q)
        },
        Section("Fuel", "petrol price cost litre refuel reminder rides reserve") { FuelSettings() },
        Section("What's new", "release notes changes version update") { WhatsNewList() },
        Section("Reports", "voice reports report issues") { ReportsList() },
    )
    val words = query.lowercase().split(' ').filter { it.isNotBlank() }
    fun hit(s: Section) = words.all { w -> (s.title + " " + s.keywords).lowercase().contains(w) } ||
        (s.title == SettingsRegistry.FEATURES && SettingsRegistry.toggles.any { SettingsRegistry.matches(it, query) })
    val ctx = LocalContext.current
    // 0.23.1: one list of rows (reference design); a row opens its section as a page, Back returns
    androidx.activity.compose.BackHandler(enabled = open.isNotEmpty() && words.isEmpty()) { open = "" }
    // 0.25.0: a section page slides in from the right, Back slides it out
    PageSwitch(if (words.isEmpty()) open else "") { shownPage ->
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val page = sections.firstOrNull { it.title == shownPage }
        if (page != null) {
            PageTitle(page.title, onBack = { open = "" })
            page.content(query)
            Spacer(Modifier.height(16.dp))
            return@Column
        }
        PageTitle("Settings")
        SoftField(
            query, { query = it.take(40) }, label = { Text("Search settings") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            leading = { androidx.compose.material3.Icon(dev.roninlink.ui.theme.LineIcons.Search, null, Modifier.size(20.dp)) },
        )
        val shown = sections.filter { words.isEmpty() || hit(it) }
        if (shown.isEmpty()) Text("Nothing found for \"$query\".", fontSize = 13.sp, color = muted)
        if (words.isNotEmpty()) shown.forEach { s ->
            Text(s.title, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
            s.content(query)
        } else {
            val missing = Perms.missing(ctx).size
            fun icon(t: String) = when (t) {
                PERMS -> dev.roninlink.ui.theme.LineIcons.Shield
                "Look" -> dev.roninlink.ui.theme.LineIcons.Palette
                "Bike & cluster" -> dev.roninlink.ui.theme.LineIcons.Bike
                "Navigation & places" -> dev.roninlink.ui.theme.LineIcons.Place
                "i-button, menu & MODE" -> dev.roninlink.ui.theme.LineIcons.Info
                SettingsRegistry.FEATURES -> dev.roninlink.ui.theme.LineIcons.Mic
                "Fuel" -> dev.roninlink.ui.theme.LineIcons.Fuel
                "What's new" -> dev.roninlink.ui.theme.LineIcons.Up
                else -> dev.roninlink.ui.theme.LineIcons.ListLines
            }
            fun right(t: String): Pair<String?, Boolean> = when (t) {
                PERMS -> (if (missing > 0) "$missing missing" else "all set") to (missing > 0)
                "Look" -> dev.roninlink.ui.theme.Look.accentName(dev.roninlink.ui.theme.Look.accent.value) to false
                "Fuel" -> "₹%.0f/L".format(Prefs.petrolPrice(ctx)) to false
                "What's new" -> ReleaseNotes.all.firstOrNull()?.version to false
                else -> null to false
            }
            RowsCard(sections.map<Section, @Composable () -> Unit> { s -> {
                val (r, warn) = right(s.title)
                ListRow(icon(s.title), s.title, r, if (warn) accent else null) { open = s.title }
            } })
            Spacer(Modifier.height(16.dp))
        }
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
            SoftField(
                value = rider, onValueChange = { rider = it.take(40); Prefs.setRiderName(ctx, rider) },
                label = { Text("Welcome text on cluster (up to 40, long text scrolls)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Text("Long-press the app icon for a \"Ride home\" shortcut.", fontSize = 12.sp, color = muted)
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    Text("24-hour clock on cluster")
                }
                Switch(checked = use24, onCheckedChange = { use24 = it; Prefs.setUse24h(ctx, it) })
            }
            if (saved != null && BikePresence.supported) NearBike()
            if (saved != null) TonalButton(shape = Corner, onClick = {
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
            SoftField(
                value = petrol, onValueChange = { v -> petrol = v.filter { it.isDigit() || it == '.' }.take(6); petrol.toDoubleOrNull()?.let { Prefs.setPetrolPrice(ctx, it) } },
                label = { Text("Petrol price ₹/litre (for ride cost)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            var rides by remember { mutableStateOf(Prefs.refuelRides(ctx).toString()) }
            var reserve by remember { mutableStateOf(Prefs.refuelReserveL(ctx).toString()) }
            Text("Refuel reminder: keep fuel for", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftField(rides, { v -> rides = v.filter { it.isDigit() }.take(2); rides.toIntOrNull()?.takeIf { it in 1..20 }?.let { Prefs.setRefuelRides(ctx, it) } },
                    label = { Text("rides") }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                SoftField(reserve, { v -> reserve = v.filter { it.isDigit() || it == '.' }.take(4); reserve.toFloatOrNull()?.takeIf { it in 0f..10f }?.let { Prefs.setRefuelReserveL(ctx, it) } },
                    label = { Text("+ litres") }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        }
    }
}

/** The registry's toggles (filtered by the search) plus the ones that need a permission or a text. */
@Composable
private fun FeatureToggles(query: String) {
    val ctx = LocalContext.current
    // 0.25.1 (page mockup): grouped under small grey labels, one row per option, switch on the right
    val groups = linkedMapOf(
        "Warm-up & engine" to setOf("warmUpGuide", "warmUpVoice", "hotEngineAlert", "warmIconCue"),
        "On the cluster" to setOf("songOnCluster", "dashIdle", "dashOverRoad", "brightPulse"),
        "Helmet voice" to setOf("spokenMenu", "spokenAlerts", "refuelReminder"),
        "Menu & MODE" to setOf("modeOnlyStopped", "shareEtaNoNav"),
    )
    val shown = SettingsRegistry.toggles.filter { SettingsRegistry.matches(it, query) }
    val other = shown.filter { t -> groups.values.none { t.key in it } }
    (groups.map { (label, keys) -> label to shown.filter { it.key in keys } } + ("Other" to other)).forEach { (label, list) ->
        if (list.isEmpty()) return@forEach
        SectionLabel(label)
        Card(Modifier.fillMaxWidth(), colors = cardColors()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                list.forEachIndexed { i, t ->
                    if (i > 0) androidx.compose.material3.HorizontalDivider(color = androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant)
                    var on by remember(t.key) { mutableStateOf(Prefs.bool(ctx, t.key, t.default)) }
                    ToggleRow(t.title, t.help, on) { on = it; Prefs.setBool(ctx, t.key, it) }
                }
            }
        }
    }
    if (query.isBlank() || "auto reply sms missed calls".contains(query.lowercase().trim())) {
        SectionLabel("Missed calls")
        Card(Modifier.fillMaxWidth(), colors = cardColors()) { Column(Modifier.padding(16.dp)) { AutoReplySetting() } }
    }
}

/** One option: title, grey help line, switch on the right; the whole row toggles. */
@Composable
internal fun ToggleRow(title: String, help: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 15.sp)
            if (!help.isNullOrBlank()) Text(help, fontSize = 12.5.sp, color = muted, lineHeight = 17.sp)
        }
        Switch(checked = on, onCheckedChange = onChange)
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
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
            Column {
            Text("Auto-reply to missed calls while riding")
            Text("Sends an SMS once per caller per 30 min", fontSize = 12.sp, color = muted)
        }
        }
        Switch(checked = reply, onCheckedChange = { on ->
            if (on && !AutoReply.hasPermissions(ctx)) askSms.launch(AutoReply.PERMISSIONS)
            else { reply = on; Prefs.setAutoReply(ctx, on) }
        })
    }
    if (reply) SoftField(
        replyText, { replyText = it.take(140); Prefs.setAutoReplyText(ctx, replyText) },
        label = { Text("Auto-reply text") }, modifier = Modifier.fillMaxWidth(),
    )
}

/** A row of choices at the top of a tab that holds several pages (Bike, Tools). */
@Composable
fun SubTabs(items: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { name ->
            if (name == selected) dev.roninlink.ui.theme.PillButton(shape = Corner, onClick = { onSelect(name) }) { Text(name) }
            else TonalButton(shape = Corner, onClick = { onSelect(name) }) { Text(name, color = accent) }
        }
    }
}


/** Voice, speed, pitch, press cues (0.19, rider 3 Dec 2026). */
@Composable
private fun VoiceSettings() {
    val ctx = LocalContext.current
    val svc = RideService.instance
    // 0.25.1: voices are read in the background and again until the voice engine is ready (8 Dec: "0 on this phone",
    // and listing them while drawing made the page open with a 100 ms stutter)
    val voices by androidx.compose.runtime.produceState(emptyList<Pair<String, String>>(), svc) {
        repeat(10) {
            val v = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { svc?.voices().orEmpty() }.getOrDefault(emptyList()) }
            if (v.isNotEmpty()) { value = v; return@produceState }
            kotlinx.coroutines.delay(1_000)
        }
    }
    var voice by remember { mutableStateOf(Prefs.voiceName(ctx)) }
    var rate by remember { mutableStateOf(Prefs.voiceRate(ctx)) }
    var pitch by remember { mutableStateOf(Prefs.voicePitch(ctx)) }
    var cue by remember { mutableStateOf(Prefs.cueStyle(ctx)) }
    // 0.25.1 (page mockup): HELMET VOICE and PRESS CUES groups, test buttons at the bottom
    SectionLabel("Helmet voice")
    Card(Modifier.fillMaxWidth(), colors = cardColors()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            VoiceDevices()
            val pick = { id: String -> voice = id; Prefs.setVoiceName(ctx, id); svc?.applyVoice(sample = true) }
            Dropdown(if (voices.isEmpty()) "Voice" else "Voice (${voices.size} on this phone)", listOf("" to "Phone default") + voices, voice) { pick(it) }
            Text(if (svc == null) "Connect the bike once (the ride service runs) to list the voices."
                else "More voices: phone Settings → Text-to-speech → Google → Install voice data.", fontSize = 12.sp, color = muted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Speed", fontSize = 15.sp, modifier = Modifier.weight(1f)); Text("%.1f×".format(rate), fontSize = 13.sp, color = muted)
            }
            dev.roninlink.ui.theme.AppSlider(value = rate, onValueChange = { rate = it }, valueRange = 0.7f..1.6f,
                onValueChangeFinished = { Prefs.setVoiceRate(ctx, rate); svc?.applyVoice(sample = true) })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Pitch", fontSize = 15.sp, modifier = Modifier.weight(1f)); Text("%.1f".format(pitch), fontSize = 13.sp, color = muted)
            }
            dev.roninlink.ui.theme.AppSlider(value = pitch, onValueChange = { pitch = it }, valueRange = 0.7f..1.4f,
                onValueChangeFinished = { Prefs.setVoicePitch(ctx, pitch); svc?.applyVoice(sample = true) })
        }
    }
    SectionLabel("Press cues")
    Card(Modifier.fillMaxWidth(), colors = cardColors()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Voice", cue == "voice") { cue = "voice"; Prefs.setCueStyle(ctx, "voice") }
                Chip("Beep", cue == "beep") { cue = "beep"; Prefs.setCueStyle(ctx, "beep") }
            }
            Text(if (cue == "voice") "\"ok\" when the bike registers a press, \"ready\" when it accepts the next one."
                else "A longer beep on the voice's audio path.", fontSize = 12.5.sp, color = muted)
            Text("Used when \"Beeps in the helmet\" is on (i-button, menu & MODE).", fontSize = 12.sp, color = muted)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TonalButton(modifier = Modifier.weight(1f), enabled = svc != null, onClick = { svc?.applyVoice(sample = true) }) { Text("Test voice") }
        dev.roninlink.ui.theme.PillButton(modifier = Modifier.weight(1f), enabled = svc != null,
            onClick = { RideService.instance?.alert("RoninLink voice check.", "VOICE OK", "ALERT test") }) { Text("Test alert") }
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 14.sp)
    }
}


/** Speak only when the helmet (or another chosen Bluetooth device) is connected; mic permission for REPORT. */
@Composable
private fun VoiceDevices() {
    val ctx = LocalContext.current
    var chosen by remember { mutableStateOf(Prefs.voiceDevices(ctx)) }
    var mic by remember { mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mic = it }
    // 0.25.1: 37 paired devices were listed while drawing (page stutter); now in the background
    val paired by androidx.compose.runtime.produceState(emptyList<String>()) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val bm = ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)
            @Suppress("MissingPermission")
            bm.adapter.bondedDevices.filter { d ->
                d.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO
            }.mapNotNull { it.name?.trim() }.distinct().sorted()
        }.getOrDefault(emptyList())
    } }
    // 0.22.3 (rider 5 Dec 2026): one choice, made once, so a dropdown instead of tick boxes
    val options = listOf("" to "Any (also the phone speaker)") + (paired + chosen).distinct().map { it to it }
    Dropdown("Speak only when connected to", options, chosen.firstOrNull().orEmpty()) { pick ->
        chosen = if (pick.isEmpty()) emptySet() else setOf(pick); Prefs.setVoiceDevices(ctx, chosen)
        RideHub.log("VOICE device: ${pick.ifEmpty { "any" }}")
    }
    Text("Pick your helmet intercom to keep the phone quiet without it. Any = always, also on the phone speaker.", fontSize = 12.sp, color = muted)
    if (paired.isEmpty()) Text("No paired Bluetooth audio devices found.", fontSize = 12.sp, color = muted)
    if (!mic) TonalButton(shape = Corner, onClick = { askMic.launch(android.Manifest.permission.RECORD_AUDIO) }) { Text("Allow microphone (menu REPORT)") }
}


/** "Wake up when near the bike" (0.22): Android's companion-device presence for the saved bike. */
@Composable
private fun NearBike() {
    val ctx = LocalContext.current
    val act = ctx as? android.app.Activity
    var on by remember { mutableStateOf(BikePresence.isOn(ctx)) }
    var msg by remember { mutableStateOf<String?>(
        if (Prefs.bool(ctx, "presenceAutoOff", false)) "Turned off by the app after 2 crashes. Update, then try again." else null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // 0.22.3: the app lets go of the bike first (a connected bike stops advertising, so Android found nothing on
    // 5 Dec 19:31) and connects again when the dialog ends
    fun reconnect() { Prefs.address(ctx)?.let { RideService.start(ctx, RideService.ACTION_CONNECT, it) } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK && android.os.Build.VERSION.SDK_INT >= 31) {
            BikePresence.observe(ctx); on = BikePresence.isOn(ctx); msg = if (on) "On: Android now wakes the app when the bike appears." else "Not saved, try again."
            RideHub.log("PRESENCE dialog accepted, saved=$on"); if (on) Prefs.setBool(ctx, "presenceAutoOff", false)
        } else { msg = "Not changed."; RideHub.log("PRESENCE dialog closed without a choice (result ${r.resultCode})") }
        reconnect()
    }
    Text("Wake up when near the bike", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    Text(
        "Android itself watches for the bike's Bluetooth and starts the app when you switch the ignition on nearby. " +
            "At home nothing runs, so almost no battery is used. Switch the ignition on before tapping, so Android can find the bike.",
        fontSize = 12.sp, color = muted,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!on) dev.roninlink.ui.theme.PillButton(shape = Corner, enabled = act != null, onClick = {
            msg = "Letting go of the bike so Android can find it… (ignition on)"
            RideHub.log("PRESENCE pairing: app disconnects so the bike advertises again")
            RideService.start(ctx, RideService.ACTION_DISCONNECT)
            act?.let { a ->
                scope.launch {
                    kotlinx.coroutines.delay(2_000)
                    msg = "Looking for the bike…"
                    BikePresence.associate(a, { sender -> RideHub.log("PRESENCE bike found, showing Android's dialog"); launcher.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build()) }) { e ->
                        msg = e; RideHub.log("PRESENCE not found: $e"); reconnect()
                    }
                }
            }
        }) { Text("Turn on") }
        else TonalButton(shape = Corner, onClick = { BikePresence.off(ctx); on = false; msg = "Off: the app connects only when it runs." }) { Text("Turn off") }
    }
    Text(if (on) "On" else "Off", fontSize = 12.sp, color = if (on) dev.roninlink.ui.theme.RoninTheme.ext.good else muted)
    msg?.let { Text(it, fontSize = 12.sp, color = accent) }
}
