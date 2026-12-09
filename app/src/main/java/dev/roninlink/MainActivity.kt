package dev.roninlink

import dev.roninlink.ui.theme.SoftField
import dev.roninlink.ui.theme.PillButton
import dev.roninlink.ui.theme.TonalButton
import dev.roninlink.ui.theme.Corner
import dev.roninlink.ui.theme.RoninTheme
import dev.roninlink.ui.theme.accent
import dev.roninlink.ui.theme.muted
import dev.roninlink.ui.theme.cardColors
import dev.roninlink.ui.theme.cardBorder
import dev.roninlink.ui.theme.LiveValue
import dev.roninlink.protocol.Fuel
import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.roninlink.protocol.Frame
import dev.roninlink.protocol.Maintenance
import dev.roninlink.protocol.RevMatch
import dev.roninlink.protocol.RoninTx
import dev.roninlink.protocol.Telemetry
import dev.roninlink.protocol.TurnCodes


class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dev.roninlink.ui.theme.Look.load(this)
        // 0.22.5: after 3 crashes in 10 min the app opens in safe mode (no bike service) instead of crashing again
        if (CrashGuard.safeMode(this)) { SafeOpen.open(this, Intent(this, SafeActivity::class.java), "safe mode"); finish(); return }
        RideHub.init(this)
        handleShortcut(intent)
        // open the app = connect to the starred bike (if set up and not already connected)
        val addr = Prefs.address(this)
        if (addr != null && hasPermissions(this) && RideHub.link.value in setOf(Link.IDLE, Link.DISCONNECTED)) {
            RideService.start(this, RideService.ACTION_CONNECT, addr)
        }
        setContent {
            RoninTheme {
                Surface(Modifier.fillMaxSize()) { RoninApp() }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        RideHub.appVisible = false
        FrameWatch.stop(this)
    }

    override fun onResume() {
        super.onResume()
        RideHub.appVisible = true
        FrameWatch.topRefresh(this)     // 0.24.0: 120 Hz while the app is on screen
        FrameWatch.start(this)
        // the app often stays open in the background: look for an update when it comes back, at most every 30 min
        if (System.currentTimeMillis() - Updater.lastCheck > 30 * 60_000L) Thread { Updater.check() }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShortcut(intent)
    }

    /** Home-screen shortcut "Ride home": open Maps navigation straight away. */
    private fun handleShortcut(i: Intent?) {
        if (i?.action == Actions.ACTION_NAV_HOME && Actions.navigateHome(this)) finish()
    }
}

private fun neededPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= 31) {
        add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT)
    } else add(Manifest.permission.ACCESS_FINE_LOCATION)
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

private fun hasPermissions(c: Context) = neededPermissions().all {
    ContextCompat.checkSelfPermission(c, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
}

private fun hasNotificationAccess(c: Context) =
    NotificationManagerCompat.getEnabledListenerPackages(c).contains(c.packageName)

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun RoninApp() {
    // 0.18: four tabs; live riding on Ride, everything to change in Settings (rider 3 Dec 2026: "too cluttered")
    val tabs = listOf("Ride", "Bike", "Settings", "Tools")
    val pager = rememberPagerState(pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    // release notes once after each update
    val notes = remember { ReleaseNotes.current()?.takeIf { it.version != Prefs.notesSeen(ctx) } }
    var showNotes by remember { mutableStateOf(notes != null) }
    if (showNotes && notes != null) androidx.compose.material3.AlertDialog(
        onDismissRequest = { showNotes = false; Prefs.setNotesSeen(ctx, notes.version) },
        title = { Text("What's new in ${notes.version}") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { notes.items.forEach { Text("• $it", fontSize = 14.sp) } } },
        confirmButton = { PillButton(shape = Corner, onClick = { showNotes = false; Prefs.setNotesSeen(ctx, notes.version) }) { Text("OK") } },
    )
    // 0.22.2: Lab "To run" opens a bench test on Bike → Cluster
    val goTo by RideHub.goTo.collectAsState()
    LaunchedEffect(goTo) {
        if (goTo?.startsWith("bench:") == true) pager.animateScrollToPage(1)
        if (goTo == "settings:perms") pager.animateScrollToPage(2)      // 0.22.6: Ride tab permission notice → Settings
        if (goTo == "settings") { pager.animateScrollToPage(2); RideHub.goTo.value = null }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // 0.23.0: tabs in a bottom bar (reference design); swipe left / right still works
        HorizontalPager(state = pager, modifier = Modifier.weight(1f), beyondViewportPageCount = 1) { page ->
            when (page) {
                0 -> RideTab()
                1 -> BikeTab()
                2 -> SettingsTab()
                else -> ToolsTab()
            }
        }
        BottomBar(tabs, pager.currentPage) { i -> scope.launch { pager.animateScrollToPage(i) } }
        LaunchedEffect(pager.currentPage) { FrameWatch.tab = tabs[pager.currentPage] }
    }
}

// ---------------------------------------------------------------- Ride

private val RIDE_CARDS = listOf("update", "ride", "fuel", "trips", "coach")

/** Bike tab: the bike's data and chain, or the cluster view with the test bench (one page at a time). */
@Composable
internal fun BikeTab() {
    // 0.23.1: new look (mockup "Bike"): live values, chain bar, rows to the cluster view and all data
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val t by RideHub.telemetry.collectAsState()
    val goTo by RideHub.goTo.collectAsState()
    val ctx = LocalContext.current
    LaunchedEffect(goTo) { if (goTo?.startsWith("bench:") == true) page = "cluster" }
    androidx.activity.compose.BackHandler(enabled = page.isNotEmpty()) { page = "" }
    when (page) {
        "cluster" -> Column(Modifier.fillMaxSize()) {
            Box(Modifier.padding(horizontal = 16.dp)) { PageTitle("Cluster & test bench", onBack = { page = "" }) }
            ClusterTab()
        }
        "data" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PageTitle("All bike data", onBack = { page = "" })
            TelemetryCard(t)
            Spacer(Modifier.height(16.dp))
        }
        else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BikeLive(t)
            ChainCard(t.odometerKm ?: Prefs.lastOdo(ctx))
            RowsCard(listOf<@Composable () -> Unit>(
                { ListRow(dev.roninlink.ui.theme.LineIcons.Screen, "Cluster view & test bench") { page = "cluster" } },
                { ListRow(dev.roninlink.ui.theme.LineIcons.ListLines, "All bike data") { page = "data" } },
            ))
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Tools tab: Lab tests, games and logs (one page at a time). */
@Composable
internal fun ToolsTab(start: String = "Log") {
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(start) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 16.dp)) { PageTitle("Tools") }
        ToolsSwitch(page) { page = it }      // 0.23.1: three icons, the open one outlined
        when (page) {
            "Lab" -> LabTab()
            "Games" -> PlayTab()
            else -> LogTab()
        }
    }
}

@Composable
internal fun RideTab(start: String = "") {
    // 0.23.0: home screen (mockup v4 C) and a details page per icon; Back returns home ([start]: screenshot tests)
    var detail by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(start) }
    androidx.activity.compose.BackHandler(enabled = detail.isNotEmpty()) { detail = "" }
    LaunchedEffect(detail) { FrameWatch.pages["Ride"] = detail }
    // 0.25.0: a page slides in from the right and back out to the right on Back
    PageSwitch(detail) { d -> RidePage(d, onDetail = { detail = it }) }
}

@Composable
private fun RidePage(detail: String, onDetail: (String) -> Unit) {
    val ctx = LocalContext.current
    val t by RideHub.telemetry.collectAsState()
    if (detail.isNotEmpty()) {
        val title = mapOf("connection" to "Bike connection", "rides" to "My rides", "fuel" to "Fuel", "trips" to "Trips", "chain" to "Chain")[detail] ?: ""
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PageTitle(title, onBack = { onDetail("") })
            when (detail) {
                "connection" -> ConnectionDetail()
                "rides" -> { WarmUpLine(); ThisRideCard(); RidesList(); CoachLive() }
                "fuel" -> FuelPage(t.odometerKm)
                "trips" -> TripsCard(t)
                "chain" -> ChainCard(t.odometerKm ?: Prefs.lastOdo(ctx))
            }
            Spacer(Modifier.height(16.dp))
        }
        return
    }
    val perms = remember { hasPermissions(ctx) }
    val notif = remember { hasNotificationAccess(ctx) }
    HomeTab(
        onOpen = { onDetail(it) },
        top = {
            if (!perms || !notif) Card(Modifier.fillMaxWidth().padding(top = 8.dp).clickable { onDetail("connection") }, colors = cardColors(), border = cardBorder()) {
                Text("Setup needed: Bluetooth and notification access · tap", modifier = Modifier.padding(14.dp), color = accent)
            } else PermissionNotice { RideHub.goTo.value = "settings:perms" }
        },
        bottom = { UpdateCard() },
    )
}

@Composable
private fun ConnectionDetail() {
    val ctx = LocalContext.current
    val link by RideHub.link.collectAsState()
    val t by RideHub.telemetry.collectAsState()
    val nav by RideHub.nav.collectAsState()
    val found by RideHub.found.collectAsState()
    var perms by remember { mutableStateOf(hasPermissions(ctx)) }
    var notifAccess by remember { mutableStateOf(hasNotificationAccess(ctx)) }
    val prefsVersion by RideHub.prefsVersion.collectAsState()
    var savedName by remember(prefsVersion) { mutableStateOf(Prefs.bikeName(ctx)) }
    var savedAddr by remember(prefsVersion) { mutableStateOf(Prefs.address(ctx)) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        perms = hasPermissions(ctx)
    }

    // 0.23.0: shown inside the details page, which scrolls (a second vertical scroll inside would crash)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (perms && notifAccess) PermissionNotice { RideHub.goTo.value = "settings:perms" }
        if (!perms || !notifAccess) {
            Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Setup", fontWeight = FontWeight.Bold)
                    if (!perms) PillButton(shape = Corner, onClick = { launcher.launch(neededPermissions()) }) { Text("Allow Bluetooth and notifications") }
                    if (!notifAccess) {
                        Text("Notification access lets the app read Google Maps turns and incoming callers.", fontSize = 13.sp)
                        PillButton(shape = Corner, onClick = { SafeOpen.open(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "notification access") }) {
                            Text("Open notification access")
                        }
                        TonalButton(shape = Corner, onClick = { notifAccess = hasNotificationAccess(ctx) }) { Text("I have allowed it") }
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // which bike, and is it really connected (data arriving)?
                val receiving = link == Link.READY && System.currentTimeMillis() - t.lastFrameAt < 5_000
                val (statusText, statusColor) = when {
                    savedAddr == null -> "No bike chosen yet: tap Scan" to RoninTheme.ext.stopped
                    receiving -> "Connected · receiving data (${t.framesOk} frames)" to RoninTheme.ext.good
                    link == Link.READY -> "Connected · waiting for data" to RoninTheme.ext.ok
                    link == Link.CONNECTING || link == Link.CONNECTED -> "Connecting… (switch ignition on)" to RoninTheme.ext.ok
                    link == Link.SCANNING -> "Scanning…" to RoninTheme.ext.ok
                    else -> "Not connected" to RoninTheme.ext.bad
                }
                if (savedAddr != null) {
                    Text("★ ${savedName ?: "My bike"}", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = accent, style = LiveValue)
                    Text(
                        "$savedAddr" + Prefs.lastConnectedAt(ctx).takeIf { it > 0 }?.let {
                            " · last connected " + java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it))
                        }.orEmpty(),
                        fontSize = 12.sp, color = muted, fontFamily = FontFamily.Monospace,
                    )
                }
                Text("● $statusText", color = statusColor, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(shape = Corner, enabled = perms, onClick = { RideService.start(ctx, RideService.ACTION_SCAN) }) { Text("Scan") }
                    if (savedAddr != null) {
                        PillButton(shape = Corner, enabled = perms, onClick = { RideService.start(ctx, RideService.ACTION_CONNECT, savedAddr) }) { Text("Connect") }
                        TonalButton(shape = Corner, onClick = { RideService.start(ctx, RideService.ACTION_DISCONNECT) }) { Text("Stop") }
                    }
                }
                if (found.isNotEmpty()) {
                    Text("Tap your bike. ★ = the bike you saved before.", fontSize = 13.sp)
                    found.sortedByDescending { it.address == savedAddr }.forEach { b ->
                        val mine = b.address == savedAddr
                        Text(
                            (if (mine) "★ " else "   ") + "${b.name}   ${b.address}   ${b.rssi} dBm" + if (mine) "  (your bike)" else "",
                            fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                            color = if (mine) accent else muted,
                            fontWeight = if (mine) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth().clickable {
                                Prefs.saveBike(ctx, b.name, b.address)
                                savedName = b.name; savedAddr = b.address
                                RideService.start(ctx, RideService.ACTION_CONNECT, b.address)
                            }.padding(vertical = 6.dp),
                        )
                    }
                }
            }
        }

        val places = Prefs.places(ctx)
        if (places.isEmpty()) Text("Save places (Home, Office …) in Settings → Navigation & places to get \"Ride to\" buttons.", fontSize = 13.sp, color = muted)
        places.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { pl -> PillButton(shape = Corner, modifier = Modifier.weight(1f), onClick = { Actions.navigateTo(ctx, pl) }) { Text("Ride to ${pl.name}") } }
            }
        }

        nav?.let { n ->
            Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Navigation", fontWeight = FontWeight.Bold)
                    Text("${n.maneuver.label}  ${n.distanceM?.let { "in $it m" } ?: "now"}", fontSize = 22.sp, color = accent, style = LiveValue)
                    Text("code 0x%02X · stage %d · ETA %s min".format(TurnCodes.of(n.maneuver), n.stage(), n.etaMin ?: "-"), fontSize = 13.sp)
                    if (n.street.isNotBlank()) Text(n.street, fontSize = 13.sp)
                    n.remainingM?.let { Text("%.1f km to go".format(it / 1000.0), fontSize = 13.sp, color = muted) }
                }
            }
        }

    }
}

@Composable
internal fun FeatureSwitches() {
    val ctx = LocalContext.current
    var song by remember { mutableStateOf(Prefs.songOnCluster(ctx)) }
    var spoken by remember { mutableStateOf(Prefs.spokenAlerts(ctx)) }
    var reply by remember { mutableStateOf(Prefs.autoReply(ctx)) }
    var replyText by remember { mutableStateOf(Prefs.autoReplyText(ctx)) }
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        reply = AutoReply.hasPermissions(ctx); Prefs.setAutoReply(ctx, reply)
    }
    @Composable
    fun Toggle(label: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                Column {
                Text(label)
                Text(sub, fontSize = 12.sp, color = muted)
            }
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
    Toggle("Song title on cluster", "10 s when the track changes (not near a turn)", song) { song = it; Prefs.setSongOnCluster(ctx, it) }
    var warmGuide by remember { mutableStateOf(Prefs.warmUpGuide(ctx)) }
    Toggle("Warm-up guide", "After a cold start: WARMING UP, then EASY <4000 until 70 °C, NO REDLINE until 80 °C", warmGuide) { warmGuide = it; Prefs.setWarmUpGuide(ctx, it) }
    Toggle("Spoken alerts in helmet", "Low fuel, battery, engine hot, chain due", spoken) { spoken = it; Prefs.setSpokenAlerts(ctx, it) }
    if (spoken) TonalButton(shape = Corner, onClick = { RideService.instance?.alert("RoninLink voice check.", "VOICE OK", "ALERT test") }) { Text("Test voice") }
    Toggle("Auto-reply to missed calls while riding", "Sends an SMS once per caller per 30 min", reply) { on ->
        if (on && !AutoReply.hasPermissions(ctx)) askSms.launch(AutoReply.PERMISSIONS)
        else { reply = on; Prefs.setAutoReply(ctx, on) }
    }
    if (reply) SoftField(
        replyText, { replyText = it.take(140); Prefs.setAutoReplyText(ctx, replyText) },
        label = { Text("Auto-reply text") }, modifier = Modifier.fillMaxWidth(),
    )
}

/** Trips: bike Trip A/B + ODO, saved snapshots, and the app's own long-ride / since-refuel meters (rider 3 Dec 2026). */
@Composable
private fun TripsCard(t: dev.roninlink.protocol.Telemetry) {
    val ctx = LocalContext.current
    remember { Trips.load(ctx); 0 }
    val ride by Trips.ride.collectAsState()
    val fuel by Trips.fuel.collectAsState()
    val ver by Trips.snapsVersion.collectAsState()
    val snaps = remember(ver) { Trips.snaps(ctx).reversed() }
    var note by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(false) }
    val fmt = remember { java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()) }
    fun km(v: Double?) = v?.let { "%.1f".format(it) } ?: "–"
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Trips", fontWeight = FontWeight.Bold)
            Text("Bike: Trip A ${km(t.tripAKm)} · Trip B ${km(t.tripBKm)} · ODO ${t.odometerKm?.toInt() ?: "–"} km", style = dev.roninlink.ui.theme.LiveValue)
            Text(
                "The bike's own trips can't be set from the phone. The app saves them and keeps its own meters below. " +
                    "If a bike trip drops (reset by you or another app), a snapshot of the old value is saved.",
                fontSize = 12.sp, color = muted,
            )
            // long ride
            Text("Long ride: " + (ride?.let { "${km(it.km)} km since ${fmt.format(java.util.Date(it.startMs))}" } ?: "not started"), fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(shape = Corner, onClick = { Trips.startRide(ctx, t.odometerKm) }) { Text(if (ride == null) "Start long ride" else "Start new") }
                if (ride != null) TonalButton(shape = Corner, onClick = { Trips.endRide(ctx, t.odometerKm) }) { Text("End") }
            }
            // since refuel
            Text(
                "Since refuel: " + (fuel?.let { "${km(it.km)} km since ${fmt.format(java.util.Date(it.startMs))}" + (it.why.takeIf { w -> w.isNotBlank() }?.let { w -> " ($w)" } ?: "") } ?: "–"),
                fontSize = 14.sp,
            )
            Text("Resets by itself when you log a fill-up or the fuel gauge goes up 2+ bars while stopped.", fontSize = 12.sp, color = muted)
            TonalButton(shape = Corner, onClick = { Trips.resetFuel(ctx, t.odometerKm, "reset by hand") }) { Text("Reset since refuel") }
            // snapshots
            Text("Saved Trip A / B", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftField(note, { note = it.take(40) }, label = { Text("Note (optional)") }, modifier = Modifier.weight(1f), singleLine = true)
                PillButton(shape = Corner, enabled = t.odometerKm != null || t.tripAKm != null, onClick = { Trips.snapshot(ctx, t, note.trim()); note = "" }) { Text("Save now") }
            }
            if (snaps.isEmpty()) Text("Nothing saved yet (one is saved each day when the bike connects).", fontSize = 12.sp, color = muted)
            (if (all) snaps else snaps.take(5)).forEach { s ->
                Text(
                    fmt.format(java.util.Date(s.t)) + " · ODO ${s.odo?.toInt() ?: "–"}" +
                        (s.a?.let { " · A %.1f".format(it) } ?: "") + (s.b?.let { " · B %.1f".format(it) } ?: "") + " · ${s.note}",
                    fontSize = 12.sp,
                )
            }
            if (snaps.size > 5) TextButton(onClick = { all = !all }) { Text(if (all) "Show fewer" else "Show all ${snaps.size}") }
        }
    }
}

/** Warm-up advice while the guide runs. */
@Composable
private fun WarmUpLine() {
    val w by RideHub.warmUp.collectAsState()
    val t by RideHub.telemetry.collectAsState()
    val text = w ?: return
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp)) {
            Text("Warm-up" + (t.engineC?.let { " · engine $it °C" } ?: ""), fontWeight = FontWeight.Bold)
            Text(text, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ThisRideCard() {
    val ctx = LocalContext.current
    val fuel by RideHub.fuelLive.collectAsState()
    val f = fuel ?: return
    val price = Prefs.petrolPrice(ctx)
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp)) {
            Text("This ride", fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Mileage", fontSize = 12.sp, color = muted)
                    Text(f.rideKmPerL?.let { "%.1f km/l".format(it) } ?: "measuring…", fontSize = 20.sp, color = accent, style = LiveValue)
                }
                Column(Modifier.weight(1f)) {
                    Text("Right now", fontSize = 12.sp, color = muted)
                    Text(f.instantKmPerL?.let { "%.0f km/l".format(it) } ?: "–", fontSize = 20.sp)
                }
            }
            Text(
                "Fuel %.0f ml (₹%.1f) · idling %.0f ml".format(f.usedMl, f.usedMl / 1000 * price, f.idleMl),
                fontSize = 13.sp, color = muted,
            )
        }
    }
}

/** Mileage per ride, since the last fill-up and per fuel type; the Refuel form records fill-ups (rider 2 Dec 2026). */
/**
 * 0.25.1 (Fuel mockup, rider 8 Dec: "doesn't match"): range + gauge, three tiles, the REFUELS list, Add refuel and the
 * fuel price; the long accuracy text sits behind one row.
 */
@Composable
private fun FuelPage(bikeOdo: Double?) {
    val ctx = LocalContext.current
    bikeOdo?.takeIf { it > 0 }?.let { o -> androidx.compose.runtime.SideEffect { Prefs.setLastOdo(ctx, o) } }
    val odo = bikeOdo ?: Prefs.lastOdo(ctx)
    var version by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var details by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var priceOpen by remember { mutableStateOf(false) }
    var editRow by remember { mutableStateOf<Fuel.Refuel?>(null) }
    val redo = remember(version) { FuelModel.redoAvailable(ctx) }
    var price by remember { mutableStateOf(Prefs.petrolPrice(ctx)) }
    val refuels = remember(version) { Refuels.load(ctx) }
    FuelHero()
    SectionLabel("Refuels")
    Card(Modifier.fillMaxWidth(), colors = cardColors()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            if (refuels.isEmpty()) Text("No fill-ups yet. Tap Add refuel at the pump.", fontSize = 13.sp, color = muted, modifier = Modifier.padding(vertical = 14.dp))
            val periods = remember(refuels) { Fuel.periods(refuels).associateBy { it.to.timeMs } }
            val day = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault())
            refuels.sortedByDescending { it.timeMs }.take(5).forEachIndexed { i, r ->
                if (i > 0) androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (editRow?.timeMs == r.timeMs) {
                    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RefuelForm(r.odoKm, initial = r, onDone = { editRow = null; version++ })
                    }
                    return@forEachIndexed
                }
                // 0.25.2: tap a fill-up to correct or delete it
                Row(Modifier.fillMaxWidth().clickable { editRow = r }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(day.format(java.util.Date(r.timeMs)) + if (r.full) " · full" else " · top-up", fontSize = 15.sp)
                        Text("ODO %,.0f km".format(r.odoKm), fontSize = 12.5.sp, color = muted)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(r.litres?.let { "%.1f L".format(it) } ?: if (r.full) "Full" else "Top-up", fontSize = 15.sp)
                        val cost = r.litres?.let { l -> (r.pricePerL ?: price).takeIf { it > 0 }?.let { "₹%.0f".format(l * it) } }
                        val kmpl = periods[r.timeMs]?.let { "%.0f km/l".format(it.kmPerL) }
                        Text(listOfNotNull(cost, kmpl).joinToString(" · ").ifBlank { r.type }, fontSize = 12.5.sp, color = muted)
                    }
                }
            }
        }
    }
    if (editing) Card(Modifier.fillMaxWidth(), colors = cardColors()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { RefuelForm(odo, onDone = { editing = false; version++ }) }
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton(modifier = Modifier.weight(1f), enabled = odo != null, onClick = { editing = true }) { Text("Add refuel") }
        TonalButton(modifier = Modifier.weight(1f), onClick = { priceOpen = true }) { Text("Fuel price ₹%.0f".format(price)) }
    }
    if (odo == null) Text("Connect the bike once to record a fill-up (it needs the odometer).", fontSize = 12.sp, color = muted)
    else if (bikeOdo == null) Text("Bike not connected: a fill-up uses the last odometer reading, %,.0f km.".format(odo), fontSize = 12.sp, color = muted)
    RowsCard(buildList<@Composable () -> Unit> {
        add { ListRow(dev.roninlink.ui.theme.LineIcons.Info, "Accuracy & details", if (details) "hide" else null) { details = !details } }
        refuels.maxByOrNull { it.timeMs }?.let { lastR -> add { ListRow(dev.roninlink.ui.theme.LineIcons.ChevronLeft, "Undo the last refuel", null) { FuelModel.deleteRefuel(ctx, lastR); version++ } } }
        redo?.let { r -> add { ListRow(dev.roninlink.ui.theme.LineIcons.Up, "Redo the refuel of " + java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(r.timeMs)), null) { FuelModel.redoRefuel(ctx); version++ } } }
    })
    if (details) FuelCard(bikeOdo, showActions = false)
    if (priceOpen) {
        var text by remember { mutableStateOf("%.1f".format(price)) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { priceOpen = false },
            title = { Text("Fuel price") },
            text = {
                SoftField(text, { v -> text = v.filter { it.isDigit() || it == '.' }.take(6) }, label = { Text("₹ per litre") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
            },
            confirmButton = {
                PillButton(enabled = (text.toDoubleOrNull() ?: 0.0) > 0, onClick = {
                    text.toDoubleOrNull()?.let { Prefs.setPetrolPrice(ctx, it); price = it }; priceOpen = false
                }) { Text("Save") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { priceOpen = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun FuelCard(bikeOdo: Double?, showActions: Boolean = true) {
    val ctx = LocalContext.current
    // the last odometer reading counts when the bike is not connected (filling up with the app closed)
    bikeOdo?.takeIf { it > 0 }?.let { o -> androidx.compose.runtime.SideEffect { Prefs.setLastOdo(ctx, o) } }
    val odo = bikeOdo ?: Prefs.lastOdo(ctx)
    val live by RideHub.fuelLive.collectAsState()
    var version by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    val refuels = remember(version) { Refuels.load(ctx) }
    val saved = remember(version, live == null) { Rides.load(ctx) }
    val rides = saved.map { Fuel.RideFuel(it.startMs, it.distanceKm, it.fuelMl) } +
        listOfNotNull(live?.takeIf { it.km > 0 }?.let { Fuel.RideFuel(System.currentTimeMillis(), it.km, it.usedMl) })
    val measured = saved.filter { it.fuelMl > 0 }.takeLast(10)
    val avg = measured.sumOf { it.fuelMl }.takeIf { it > 20 }?.let { ml -> measured.sumOf { it.distanceKm } / (ml / 1000) }
    val since = Fuel.since(refuels, rides, odo, avg)
    val lastRide = saved.lastOrNull { it.kmPerL != null }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Fuel efficiency", fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(if (live != null) "This ride" else "Last ride", fontSize = 12.sp, color = muted)
                    Text((if (live != null) live?.rideKmPerL else lastRide?.kmPerL)?.let { "%.1f km/l".format(it) } ?: "–", fontSize = 20.sp, color = accent, style = LiveValue)
                }
                Column(Modifier.weight(1f)) {
                    Text("Since refuel", fontSize = 12.sp, color = muted)
                    Text(since?.kmPerL?.let { "%.1f km/l".format(it) } ?: "–", fontSize = 20.sp)
                }
            }
            if (since == null) Text("Tap Refuel at your next fill-up to start tracking the tank.", fontSize = 13.sp, color = muted)
            else {
                val r = since.refuel
                val day = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(r.timeMs))
                Text(
                    "%s on %s · %.0f km · %.2f L used%s".format(
                        r.type, day, since.km, since.usedL, if (since.estimatedL > 0.01) " (%.2f L estimated)".format(since.estimatedL) else "",
                    ), fontSize = 13.sp,
                )
                if (since.leftL != null) Text(
                    "About %.1f L left%s".format(since.leftL, since.rangeKm?.let { " · range %.0f km".format(it) } ?: ""),
                    fontSize = 13.sp, color = if (since.leftL < 3) RoninTheme.ext.bad else Color.Unspecified,
                )
            }
            // the app's own range vs the bike's DTE (rider 2 Dec 2026: to see how accurate the bike is)
            val range = remember(version, live?.km?.toInt(), odo?.toInt()) { FuelModel.range(ctx) }
            val dte = RideHub.telemetry.value.dteKm
            Text(
                "Range: app %s · bike DTE %s".format(range?.let { "%.0f km".format(it.km) } ?: "–", dte?.let { "$it km" } ?: "–"),
                fontSize = 14.sp, fontWeight = FontWeight.Bold,
            )
            range?.let { r ->
                Text(
                    "%.1f L left (%s) × %.1f km/l recent".format(r.leftL, if (r.fromTracking) "tracked since the ${FuelModel.tank(ctx).fixedBy ?: "fill-up"}" else "from the gauge bars: one full fill-up makes it exact", r.kmPerL),
                    fontSize = 12.sp, color = muted,
                )
            }
            FuelModel.dteRatio()?.let { k ->
                Text(
                    "Bike DTE drops %.2f km per km ridden (%s)".format(k, when {
                        k > 1.1 -> "pessimistic: shows less than you can ride"
                        k < 0.9 -> "optimistic: shows more than you can ride"
                        else -> "about right"
                    }), fontSize = 12.sp, color = muted,
                )
            }
            // truth checks at full fill-ups and the low-fuel blink
            val checks = remember(version) { FuelModel.checks(ctx) }
            if (checks.isNotEmpty()) {
                Text("Range checks (true range = fuel left × your km/l)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                val fmt = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault())
                checks.takeLast(5).reversed().forEach { (t, k) ->
                    Text(
                        "%s %s: true %s · bike %s%s · app %s%s".format(
                            fmt.format(java.util.Date(t)), k.kind, k.trueRangeKm?.let { "%.0f km".format(it) } ?: "–",
                            k.bikeDteKm?.let { "$it" } ?: "–", k.bikeErrorPct?.let { " (%+.0f%%)".format(it) } ?: "",
                            k.appRangeKm?.let { "%.0f".format(it) } ?: "–", k.appErrorPct?.let { " (%+.0f%%)".format(it) } ?: "",
                        ), fontSize = 12.sp,
                    )
                }
            } else Text("Range checks come at a full fill-up (tick Full) or when the low-fuel light starts blinking.", fontSize = 12.sp, color = muted)
            val cal = FuelModel.calibration(ctx)
            if (cal.fills > 0) Text("Fuel counter correction %.1f %% (learnt from %d full fills)".format((cal.counterScale - 1) * 100, cal.fills), fontSize = 12.sp, color = muted)
            val types = Fuel.byType(refuels, rides)
            if (types.size > 1 || (types.isNotEmpty() && refuels.size > 1)) Text(
                "By fuel: " + types.entries.sortedByDescending { it.value }.joinToString(" · ") { "%s %.1f".format(it.key, it.value) } + " km/l",
                fontSize = 12.sp, color = muted,
            )
            Fuel.periods(refuels).lastOrNull()?.let { Text("Last tank to tank: %.1f km/l (%.0f km)".format(it.kmPerL, it.km), fontSize = 12.sp, color = muted) }
            if (!showActions) Unit
            else if (!editing) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(shape = Corner, enabled = odo != null, onClick = { editing = true }) { Text("Refuel") }
                refuels.maxByOrNull { it.timeMs }?.let { lastR -> TonalButton(shape = Corner, onClick = { FuelModel.deleteRefuel(ctx, lastR); version++ }) { Text("Undo last") } }
            } else RefuelForm(odo, onDone = { editing = false; version++ })
            if (odo == null) Text("Connect the bike once to record a fill-up (it needs the odometer).", fontSize = 12.sp, color = muted)
            else if (bikeOdo == null) Text("Bike not connected: uses the last odometer reading, %.0f km.".format(odo), fontSize = 12.sp, color = muted)
        }
    }
}

@Composable
private fun RefuelForm(odo: Double?, initial: Fuel.Refuel? = null, onDone: () -> Unit) {
    // 0.25.2 (rider 9 Dec): with [initial] the form corrects that fill-up (Save) or deletes it; calculations follow
    val ctx = LocalContext.current
    var full by remember { mutableStateOf(initial?.full ?: true) }
    var litres by remember { mutableStateOf(initial?.litres?.let { "%.2f".format(java.util.Locale.US, it) } ?: "") }
    var type by remember { mutableStateOf(initial?.type ?: Prefs.fuelType(ctx)) }
    var price by remember { mutableStateOf((initial?.pricePerL ?: Prefs.petrolPrice(ctx)).toString()) }
    var odoText by remember { mutableStateOf(initial?.odoKm?.let { "%.0f".format(java.util.Locale.US, it) } ?: "") }
    if (initial != null) Text("Correct the fill-up of " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(initial.timeMs)),
        fontWeight = FontWeight.Medium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (full) PillButton(shape = Corner, onClick = {}) { Text("Filled to full") } else TonalButton(shape = Corner, onClick = { full = true }) { Text("Filled to full") }
        if (!full) PillButton(shape = Corner, onClick = {}) { Text("Added some") } else TonalButton(shape = Corner, onClick = { full = false }) { Text("Added some") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Petrol", "Power", "E20").forEach { t ->
            if (type.equals(t, true)) PillButton(shape = Corner, onClick = {}) { Text(t) } else TonalButton(shape = Corner, onClick = { type = t }) { Text(t) }
        }
    }
    SoftField(type, { type = it.take(16) }, label = { Text("Fuel type") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SoftField(
            litres, { v -> litres = v.filter { it.isDigit() || it == '.' }.take(5) },
            label = { Text(if (full) "Litres (optional)" else "Litres added") }, singleLine = true, modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        SoftField(
            price, { v -> price = v.filter { it.isDigit() || it == '.' }.take(6) },
            label = { Text("₹ per litre") }, singleLine = true, modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
    }
    if (initial != null) SoftField(odoText, { v -> odoText = v.filter { it.isDigit() || it == '.' }.take(8) }, label = { Text("Odometer km") },
        singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
    val l = litres.toDoubleOrNull()?.takeIf { it in 0.1..20.0 }
    val odoKm = if (initial != null) odoText.toDoubleOrNull()?.takeIf { it > 0 } else odo
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(shape = Corner, enabled = odoKm != null && type.isNotBlank() && (full || l != null), onClick = {
            val p = price.toDoubleOrNull()?.takeIf { it > 0 }
            runCatching {
                if (initial != null) FuelModel.editRefuel(ctx, initial, Fuel.Refuel(initial.timeMs, odoKm!!, full, l, type.trim(), p))
                else {
                    FuelModel.logRefuel(ctx, Fuel.Refuel(System.currentTimeMillis(), odoKm!!, full, l, type.trim(), p))
                    Trips.resetFuel(ctx, odoKm, "fill-up logged")
                }
            }.onFailure { RideHub.log("REFUEL save failed: ${it.javaClass.simpleName} ${it.message}") }
            Prefs.setFuelType(ctx, type.trim()); if (initial == null) p?.let { Prefs.setPetrolPrice(ctx, it) }
            onDone()
        }) { Text("Save") }
        if (initial != null) TonalButton(shape = Corner, onClick = {
            runCatching { FuelModel.deleteRefuel(ctx, initial) }.onFailure { RideHub.log("REFUEL delete failed: ${it.message}") }
            onDone()
        }) { Text("Delete") }
        TonalButton(shape = Corner, onClick = onDone) { Text("Cancel") }
    }
}

@Composable
internal fun ChainCard(odo: Double?) {
    val ctx = LocalContext.current
    var done by remember { mutableStateOf(Prefs.chainDoneAt(ctx)) }
    var interval by remember { mutableStateOf(Prefs.chainInterval(ctx).toString()) }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Chain cleaning", fontWeight = FontWeight.Bold)
            if (odo == null || done < 0) {
                Text("Starts counting when the bike first connects.", fontSize = 13.sp, color = muted)
            } else {
                val st = Maintenance.chain(odo, done, Prefs.chainInterval(ctx))
                ThinBar((st.sinceKm / Prefs.chainInterval(ctx)).toFloat())      // 0.23.1
                Text(
                    if (st.due) "Due now: %.0f km since last clean".format(st.sinceKm)
                    else "%.0f / %d km · next in %.0f km".format(st.sinceKm, Prefs.chainInterval(ctx), st.remainingKm),
                    color = if (st.due) RoninTheme.ext.bad else if (st.soon) RoninTheme.ext.ok else Color.Unspecified,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(shape = Corner, enabled = odo != null, onClick = {
                    odo?.let { Prefs.chainCleaned(ctx, it); done = it; RideHub.log("CHAIN cleaned at %.1f km".format(it)) }
                }) { Text("Cleaned it now") }
                SoftField(
                    interval, { v -> interval = v.filter { it.isDigit() }.take(4); interval.toIntOrNull()?.takeIf { it >= 50 }?.let { Prefs.setChainInterval(ctx, it) } },
                    label = { Text("Every km") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            val history = Prefs.chainHistory(ctx)
            if (history.isNotEmpty()) Text("Last cleaned: " + history.takeLast(3).reversed().joinToString(" · "), fontSize = 12.sp, color = muted)
        }
    }
}

@Composable
internal fun UpdateCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by Updater.state.collectAsState()
    // checked from MainActivity.onResume (app start and coming back, at most every 30 min)
    // only take space when there is something to say
    if (st is Updater.State.Idle || st is Updater.State.Checking || st is Updater.State.UpToDate) {
        Text(
            "RoninLink ${BuildConfig.VERSION_NAME}" + when (st) {
                is Updater.State.UpToDate -> " · up to date · tap to check again"
                is Updater.State.Checking -> " · checking…"
                else -> ""
            },
            fontSize = 12.sp, color = muted,
            modifier = Modifier.clickable { scope.launch { withContext(Dispatchers.IO) { Updater.check() } } }.padding(vertical = 6.dp),
        )
        return
    }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (val s = st) {
                is Updater.State.Found -> {
                    Text("Update available: ${s.update.versionName}", fontWeight = FontWeight.Bold, color = accent)
                    Text("Installed: ${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = muted)
                    if (!Updater.canInstall(ctx)) {
                        Text("Allow RoninLink to install updates (one time), then come back.", fontSize = 13.sp)
                        TonalButton(shape = Corner, onClick = { SafeOpen.open(ctx, Updater.installPermissionIntent(ctx), "install permission") }) { Text("Allow installs") }
                    }
                    PillButton(shape = Corner, onClick = {
                        scope.launch { withContext(Dispatchers.IO) { Updater.downloadAndInstall(ctx, s.update) } }
                    }) { Text("Download and install") }
                }
                is Updater.State.Downloading -> Text("Downloading update… ${s.percent}%")
                is Updater.State.Installing -> Text("Confirm the install on the Android screen.")
                is Updater.State.Failed -> {
                    Text(s.reason, fontSize = 13.sp, color = RoninTheme.ext.bad)
                    TonalButton(shape = Corner, onClick = { scope.launch { withContext(Dispatchers.IO) { Updater.check() } } }) { Text("Try again") }
                }
                else -> {}
            }
        }
    }
}

@Composable
internal fun TelemetryCard(t: Telemetry) {
    fun <T> v(x: T?, unit: String = "") = x?.let { "$it$unit" } ?: "–"
    val rows = listOf(
        "Speed" to v(t.speedKmh, " km/h"), "RPM" to v(t.rpm),
        "Gear" to (t.gear?.let { if (it == 0) "N" else "$it" } ?: "–"), "Odometer" to v(t.odometerKm, " km"),
        "Fuel (raw)" to v(t.fuelRaw), "Battery" to v(t.batteryV, " V"),
        "Engine" to v(t.engineC, " °C"), "Intake" to v(t.intakeC, " °C"),
        "Trip A" to v(t.tripAKm, " km"), "Trip B" to v(t.tripBKm, " km"),
        "Avg speed" to v(t.avgSpeedKmh, " km/h"), "Top speed" to v(t.topSpeedKmh, " km/h"),
        "Ride mode" to when (t.rainMode) { true -> "Rain"; false -> "Urban"; null -> "–" },
        "Range (DTE)" to v(t.dteKm, " km"),
        "Fuel counter" to v(t.fuelCounter),
    )
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(16.dp)) {
            Text("Bike data", fontWeight = FontWeight.Bold)
            rows.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    pair.forEach { (k, value) ->
                        Column(Modifier.weight(1f)) {
                            Text(k, fontSize = 12.sp, color = muted)
                            Text(value, fontSize = 18.sp)
                        }
                    }
                }
            }
            Text("frames ok ${t.framesOk} · bad ${t.framesBad}", fontSize = 12.sp, color = muted)
        }
    }
}

// ---------------------------------------------------------------- Play

@Composable
internal fun PlayTab() {
    val ctx = LocalContext.current
    val link by RideHub.link.collectAsState()
    val rev by RideHub.rev.collectAsState()
    val live by RideHub.smoothLive.collectAsState()
    val rides by RideHub.rides.collectAsState()
    val t by RideHub.telemetry.collectAsState()
    val svc = RideService.instance
    val ready = link == Link.READY && svc != null
    val best = remember(rev?.phase) { Prefs.revBest(ctx) }
    val running = rev != null && rev?.phase != RevMatch.Phase.FINISHED
    val fmt = remember { java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault()) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Rev Match", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    "Bike stopped, in neutral, engine warm. The cluster shows a target like REV 4500: " +
                        "rev to it and hold within ±${RevMatch.TOLERANCE} rpm. 5 rounds, faster and steadier = more points. " +
                        "The game stops if the bike moves.",
                    fontSize = 13.sp,
                )
                rev?.let { r ->
                    Text(r.message, fontSize = 30.sp, color = accent, style = LiveValue, fontWeight = FontWeight.Bold)
                    Text("Round ${r.round}/5 · now ${t.rpm ?: 0} rpm · total ${r.total}", fontSize = 14.sp)
                    if (r.hint.isNotBlank()) Text(r.hint, fontSize = 13.sp, color = muted)
                }
                Text("Best: $best", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(shape = Corner, enabled = ready && !running, onClick = { svc?.startRevMatch() }) { Text(if (rev == null) "Start" else "Play again") }
                    TonalButton(shape = Corner, enabled = running, onClick = { svc?.stopRevMatch() }) { Text("Stop") }
                }
                if (!ready) Text("Connect to the bike first.", fontSize = 12.sp, color = muted)
            }
        }

        Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Smooth Rider", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    "Scores every ride from 0 to 100 on its own: smooth throttle, gentle braking and acceleration, " +
                        "no over-revving (6500+) or lugging (gear 3+ below 2200 rpm). Nothing to press. " +
                        "A ride ends after 3 minutes stopped or ignition off; the score shows on the cluster if it is still on.",
                    fontSize = 13.sp,
                )
                Text(live?.let { "Riding now: $it" } ?: "Not riding", fontSize = 22.sp, color = if (live != null) accent else muted)
                val pb = rides.maxByOrNull { it.score }
                if (pb != null) Text("Personal best: ${pb.score} (${fmt.format(java.util.Date(pb.startMs))}, ${pb.distanceKm} km)", fontSize = 13.sp)
            }
        }

        if (rides.isNotEmpty()) {
            Text("Rides", fontWeight = FontWeight.Bold)
            rides.asReversed().take(30).forEach { r ->
                Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(fmt.format(java.util.Date(r.startMs)), fontWeight = FontWeight.Bold)
                            Text("${r.score}", color = accent, fontWeight = FontWeight.Bold, fontSize = 18.sp, style = LiveValue)
                        }
                        Text("${r.distanceKm} km · ${r.minutes} min · avg ${r.avgMovingKmh} · top ${r.topSpeedKmh} km/h · max ${r.maxRpm} rpm", fontSize = 12.sp)
                        RideTimelineView(r.timeline, r.startMs)
                        r.breakdown?.let { b -> RideBreakdownView(b) }
                        r.kmPerL?.let { kmpl ->
                            Text(
                                "%.1f km/l · %.0f ml fuel (₹%.0f) · %.0f ml idling".format(kmpl, r.fuelMl, r.fuelMl / 1000 * Prefs.petrolPrice(ctx), r.idleMl),
                                fontSize = 12.sp, color = accent,
                            )
                        }
                        Text(
                            "harsh brakes ${r.harshBrakes} · harsh accel ${r.harshAccels} · throttle jerks ${r.throttleJerks} · " +
                                "over-rev ${r.overRevSec}s · lugging ${r.luggingSec}s",
                            fontSize = 12.sp, color = muted,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Gear and RPM bars, Urban/Rain split, altitude for one ride. */
@Composable
internal fun RideBreakdownView(b: dev.roninlink.protocol.Breakdown) {
    @Composable
    fun Bars(labels: List<String>, secs: List<Int>) {
        val total = secs.sum().coerceAtLeast(1)
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            labels.zip(secs).forEach { (l, v) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${v * 100 / total}%", fontSize = 10.sp, color = muted)
                    androidx.compose.foundation.layout.Box(
                        Modifier.fillMaxWidth().height((4 + 36 * v / total).dp)
                            .background(accent.copy(alpha = 0.3f + 0.7f * v / total)),
                    )
                    Text(l, fontSize = 10.sp)
                }
            }
        }
    }
    Text("Gear use", fontSize = 11.sp, color = muted)
    Bars(listOf("N", "1", "2", "3", "4", "5"), b.gearSec.take(6))
    Text("RPM", fontSize = 11.sp, color = muted)
    Bars(dev.roninlink.protocol.RideBreakdown.RPM_LABELS, b.rpmBandSec)
    val modeTotal = (b.rainSec + b.urbanSec).coerceAtLeast(1)
    Text(
        "Urban ${b.urbanSec * 100 / modeTotal}% · Rain ${b.rainSec * 100 / modeTotal}% (${b.rainKm} km)" +
            (if (b.minAltM != null) " · altitude ${b.minAltM}–${b.maxAltM} m, climb ≈${b.climbM} m" else ""),
        fontSize = 12.sp,
    )
}

// ---------------------------------------------------------------- Lab

@Composable
internal fun LabTab() {
    val ctx = LocalContext.current
    val tx by RideHub.tx.collectAsState()
    val link by RideHub.link.collectAsState()
    val busy by RideHub.labBusy.collectAsState()
    var msg by remember { mutableStateOf("HELLO RONIN") }
    var code by remember { mutableStateOf("03") }
    var dist by remember { mutableStateOf("200") }
    var stage by remember { mutableStateOf("1") }
    var navText by remember { mutableStateOf("Turn right") }
    var from by remember { mutableStateOf("00") }
    var to by remember { mutableStateOf("50") }
    var secs by remember { mutableStateOf("2") }
    var shortDist by remember { mutableStateOf("45") }
    var raw by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val showing by RideHub.labShowing.collectAsState()
    var labNote by remember { mutableStateOf("") }
    var advanced by remember { mutableStateOf(false) }
    val watching by RideHub.buttonWatch.collectAsState()
    val voice by RideHub.voiceFlag.collectAsState()
    val watchLines by RideHub.watchLines.collectAsState()
    var sig by remember { mutableStateOf("0") }
    var bat by remember { mutableStateOf("0") }
    val icons by RideHub.iconOverride.collectAsState()
    val svc = RideService.instance
    val ready = link == Link.READY && svc != null

    /** Forgiving hex: spaces, 0x/0X and stray characters are ignored ("1A", "0x1a", "1A "). */
    fun hex(s: String) = s.trim().removePrefix("0x").removePrefix("0X").filter { it.isLetterOrDigit() }.ifEmpty { null }?.toIntOrNull(16)
    fun seconds(s: String) = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 1.0 }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            if (ready) "Connected. Watch the cluster after each test." else "Connect to the bike on the Ride tab first.",
            color = if (ready) accent else muted,
        )
        showing?.let {
            Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Sending now", fontSize = 12.sp, color = muted)
                    Text(it, fontSize = 22.sp, color = accent, style = LiveValue, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftField(
                labNote, { labNote = it }, label = { Text("Note: what the cluster shows") }, singleLine = true,
                modifier = Modifier.weight(1f),
            )
            PillButton(shape = Corner, enabled = labNote.isNotBlank(), onClick = { RideHub.note(labNote); labNote = "" }) { Text("Note") }
        }
        // 0.21: drag a card by its ≡ handle to move it (0.22.2) (order saved)
        // 0.22.6: finished experiments only with Settings → Developer tools in Lab
        val dev = remember { Prefs.bool(ctx, "devTools", false) }
        val labKeys = remember { Prefs.cardOrderFor(ctx, "lab", listOf("lab0", "lab1", "lab2", "lab3", "lab4", "lab5", "lab6", "lab7")).filter { dev || it in setOf("lab1", "lab2") } }
        ReorderColumn(labKeys, onOrder = { Prefs.setCardOrderFor(ctx, "lab", it) }) { k ->
            when (k) {
                "lab0" -> {
                Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Button finder", fontWeight = FontWeight.Bold)
                        Text(
                            "Bike stopped. Turn Watching on, add a note, then press the i-button once (short), wait 10 s, " +
                                "long-press it, wait 10 s, then add a note again. If nothing shows, turn on the voice assistant " +
                                "switch below and repeat.",
                            fontSize = 13.sp,
                        )
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                                Text(if (watching) "Watching" else "Off")
                            }
                            Switch(checked = watching, onCheckedChange = {
                                RideHub.watcher.reset(); RideHub.watchLines.value = emptyList()
                                RideHub.buttonWatch.value = it
                                RideHub.log(if (it) "FIELD watch on" else "FIELD watch off")
                            })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                                Text("Tell the bike a voice assistant is available", fontSize = 13.sp)
                            }
                            Switch(checked = voice, enabled = ready, onCheckedChange = {
                                RideHub.voiceFlag.value = it
                                RideHub.log("VOICE flag ${if (it) "on" else "off"}")
                                svc?.sendStatus()
                            })
                        }
                        watchLines.takeLast(12).asReversed().forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
                    }
                }
                }
                "lab1" -> {
                BikeFinderCard(ready)
                }
                "lab2" -> {
                LabExtras(ready, busy)

                }
                "lab3" -> {
                Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Clock and text", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton(shape = Corner, enabled = ready, onClick = { svc?.sendStatus(true) }) { Text("Time 24 h") }
                            PillButton(shape = Corner, enabled = ready, onClick = { svc?.sendStatus(false) }) { Text("Time 12 h") }
                        }
                        SoftField(msg, { msg = it.take(40) }, label = { Text("Text (caller scrolls if long)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TonalButton(shape = Corner, enabled = ready, onClick = { repeat(3) { svc?.send(RoninTx.riderName(msg)) } }) { Text("Rider") }
                            TonalButton(shape = Corner, enabled = ready, onClick = { svc?.sendCaller(msg, maxSeconds = 15) }) { Text("Caller") }
                            TonalButton(shape = Corner, enabled = ready, onClick = { svc?.flashText(msg, seconds = 15) }) { Text("Message") }
                        }
                    }
                }

                }
                "lab4" -> {
                Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Signal and battery icons", fontWeight = FontWeight.Bold)
                        Text("Normal range is 0–4 bars. Try 0 and 15 to see if the cluster hides an icon.", fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Field(sig, { sig = it }, "Signal 0–15", Modifier.weight(1f), number = true)
                            Field(bat, { bat = it }, "Battery 0–15", Modifier.weight(1f), number = true)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton(shape = Corner, enabled = ready, onClick = {
                                val a = sig.toIntOrNull(); val b = bat.toIntOrNull()
                                if (a == null || b == null) note = "Check the numbers" else { note = ""; svc?.setIcons(a, b) }
                            }) { Text("Send icons") }
                            TonalButton(shape = Corner, enabled = ready, onClick = { svc?.setIcons(null, null) }) { Text("Phone values") }
                        }
                        Text("Now: ${icons?.let { "signal ${it.first}, battery ${it.second}" } ?: "phone values"}", fontSize = 12.sp, color = muted)
                    }
                }

                }
                "lab5" -> {
                Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Turn arrow test", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Field(code, { code = it }, "Code (hex)", Modifier.weight(1f))
                            Field(dist, { dist = it }, "Metres", Modifier.weight(1f), number = true)
                            Field(stage, { stage = it }, "Stage", Modifier.weight(1f), number = true)
                        }
                        SoftField(navText, { navText = it.take(16) }, label = { Text("Text line") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton(shape = Corner, enabled = ready, onClick = {
                                val c = hex(code); val d = dist.toIntOrNull(); val s = stage.toIntOrNull()
                                if (c == null || d == null || s == null) note = "Check the numbers" else { note = ""; svc?.labNav(c, d, s, navText, 10) }
                            }) { Text("Hold 10 s") }
                            TonalButton(shape = Corner, enabled = busy, onClick = { svc?.labStop() }) { Text("Stop") }
                        }
                        Text("Stage: 1 turn ahead · 3 left close · 4 right close · 5 straight · 8 arrived", fontSize = 12.sp, color = muted)
                    }
                }

                }
                "lab6" -> {
                Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Short distance test", fontWeight = FontWeight.Bold)
                        Text(
                            "Below 100 m the cluster shows only the last digit. This sends the same distance 17 ways (A–Q), " +
                                "5 s each, about 90 s. Film the cluster: the arrival time moves by 1 minute for each letter, " +
                                "so A = now + 1 min, B = + 2 min … Note which letter shows the right metres.",
                            fontSize = 13.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Field(shortDist, { shortDist = it }, "Metres", Modifier.weight(1f), number = true)
                            PillButton(shape = Corner, enabled = ready && !busy, onClick = {
                                val d = shortDist.trim().toIntOrNull()
                                if (d == null || d !in 1..999) note = "Metres: 1 to 999" else { note = ""; svc?.labDistanceVariants(d) }
                            }) { Text("Start A–Q") }
                            TonalButton(shape = Corner, enabled = busy, onClick = { svc?.labStop() }) { Text("Stop") }
                        }
                    }
                }

                }
                "lab7" -> {
                Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Arrow code sweep", fontWeight = FontWeight.Bold)
                        Text("Film the cluster. The text line shows the code being tried.", fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Field(from, { from = it }, "From (hex)", Modifier.weight(1f))
                            Field(to, { to = it }, "To (hex)", Modifier.weight(1f))
                            Field(secs, { secs = it }, "Sec each", Modifier.weight(1f), number = true)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton(shape = Corner, enabled = ready && !busy, onClick = {
                                val a = hex(from); val b = hex(to); val s = seconds(secs)
                                note = when {
                                    a == null -> "From: type a hex code like 1A"
                                    b == null -> "To: type a hex code like 7F"
                                    s == null -> "Sec each: 1 or more (1.5 is fine)"
                                    a > b -> "From must be smaller than To"
                                    else -> { svc?.labSweep(a, b, s); "" }
                                }
                            }) { Text("Start sweep") }
                            TonalButton(shape = Corner, enabled = busy, onClick = { svc?.labStop() }) { Text("Stop") }
                        }
                    }
                }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                Text("Advanced (frame options, raw frames: developer use)", fontSize = 13.sp, color = muted)
            }
            Switch(checked = advanced, onCheckedChange = { advanced = it })
        }
        if (advanced) {
            Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Frame options", fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                            Text("Checksum on turn text")
                        }
                        Switch(checked = tx.navTextChecksum, onCheckedChange = { RideHub.tx.value = tx.copy(navTextChecksum = it) })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                            Text("Scramble with 0xEB")
                        }
                        Switch(checked = tx.scramble, onCheckedChange = { RideHub.tx.value = tx.copy(scramble = it) })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                            Text("Checksum on every frame")
                        }
                        Switch(checked = tx.checksumAll, onCheckedChange = { RideHub.tx.value = tx.copy(checksumAll = it) })
                    }
                }
            }
            Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Raw frame", fontWeight = FontWeight.Bold)
                    SoftField(raw, { raw = it }, label = { Text("20 bytes hex, plain") }, modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TonalButton(shape = Corner, enabled = ready, onClick = {
                            val b = Frame.parseHex(raw)
                            if (b == null || b.size != Frame.SIZE) note = "Need exactly 20 bytes" else { note = ""; svc?.send(b, needsChecksum = true) }
                        }) { Text("Checksum + options") }
                        TonalButton(shape = Corner, enabled = ready, onClick = {
                            val b = Frame.parseHex(raw)
                            if (b == null || b.size != Frame.SIZE) note = "Need exactly 20 bytes" else { note = ""; svc?.sendRaw(b) }
                        }) { Text("Send as-is") }
                    }
                }
            }
        }
        if (note.isNotEmpty()) Text(note, color = RoninTheme.ext.bad)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier, number: Boolean = false) {
    SoftField(
        value = value, onValueChange = onChange, label = { Text(label, fontSize = 11.sp) }, singleLine = true, modifier = modifier,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
    )
}

// ---------------------------------------------------------------- Log

@Composable
private fun WhatsNewCard() {
    var open by remember { mutableStateOf(false) }
    val notes = ReleaseNotes.all
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("What's new · ${notes.first().version}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TonalButton(shape = Corner, onClick = { open = !open }) { Text(if (open) "Hide" else "Show") }
            }
            if (open) notes.take(3).forEach { n ->
                Text(n.version, fontSize = 13.sp, color = accent)
                n.items.forEach { Text("• $it", fontSize = 13.sp) }
            }
        }
    }
}

@Composable
internal fun LogTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines by RideHub.log.collectAsState()
    val verbose by RideHub.verbose.collectAsState()
    val reportsVer by Reports.version.collectAsState()
    var note by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("All") }
    var crashTick by remember { mutableStateOf(0) }
    val crashes = remember(lines.size, crashTick) { Diagnostics.crashCount(ctx) }
    val sizeKb = remember(lines.size) { Diagnostics.logSizeKb() }
    val reports = remember(reportsVer) { Reports.load(ctx).asReversed() }
    // 0.25.1 (Log mockup, rider 8 Dec: "doesn't match"): live share card, Upload now / Export zip, chips, the newest
    // lines in one card, then rows for crash reports, notes, backup and advanced options
    val filters = linkedMapOf<String, (String) -> Boolean>(
        "All" to { _ -> true },
        "Bike" to { l -> Regex(" (CONNECT|STATUS|READY|DISCONNECT|GATT|PRESENCE|WARMUP|RIDE|STOP|HOT|REFUEL|CHAIN|BRIGHTNESS|LOOKING|HELMET) ").containsMatchIn(l) },
        "Nav" to { l -> Regex(" (NAV|MAPS|WAKE|LINE) ").containsMatchIn(l) },
        "Menu" to { l -> Regex(" (MENU|IBUTTON|ACTION|MODE|PAGES) ").containsMatchIn(l) },
        "Problems" to { l -> Regex("fail|error|rejected|could not|frozen| EXIT | CRASH", RegexOption.IGNORE_CASE).containsMatchIn(l) },
    )
    val active = if (filter in filters) filter else "All"      // older versions saved "Errors" / "MODE"
    var showAll by remember { mutableStateOf(false) }
    var openRow by remember { mutableStateOf("") }
    val shownAll = remember(lines.size, active, verbose) {
        val f = filters[active] ?: { _: String -> true }
        lines.asReversed().filter { l -> (verbose || !l.contains(" FROM BIKE ") && !l.contains(" TO BIKE ")) }.filter(f)
    }
    val shown = if (showAll) shownAll else shownAll.take(LOG_PREVIEW)
    val share by LiveShare.status.collectAsState()
    val hasToken = remember(share) { Prefs.shareToken(ctx).isNotBlank() }
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
    ) {
        // 0.22.4: the newest crash, readable and shareable without a GitHub token
        CrashGuard.lastCrash(ctx)?.takeIf { crashes > 0 && CrashGuard.showOnLogPage(ctx, it) }?.let { f ->
            item {
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth(), colors = cardColors()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Last crash · " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(f.lastModified())), fontWeight = FontWeight.Bold)
                        Text(runCatching { f.readLines().take(8).joinToString("\n") }.getOrDefault(""), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton(onClick = { shareFile(ctx, f, "text/plain", "Share RoninLink crash") }) { Text("Share crash") }
                            TonalButton(onClick = { CrashGuard.dismiss(ctx, f); crashTick++ }) { Text("Dismiss") }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)); LiveShareCard() }
        item {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(modifier = Modifier.weight(1f), enabled = hasToken, onClick = { LiveShare.uploadNow(ctx) }) { Text("Upload now") }
                TonalButton(modifier = Modifier.weight(1f), enabled = !exporting, onClick = {
                    exporting = true
                    scope.launch {
                        val zip = withContext(Dispatchers.IO) { runCatching { Diagnostics.exportBundle(ctx) }.getOrNull() }
                        exporting = false
                        if (zip != null) shareFile(ctx, zip)
                    }
                }) { Text(if (exporting) "Collecting…" else "Export zip") }
            }
        }
        item {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                filters.keys.forEach { k -> Chip(k, k == active) { filter = k; showAll = false } }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (shown.isEmpty()) item {
            Card(Modifier.fillMaxWidth(), colors = cardColors()) { Text("No lines for $active yet.", fontSize = 13.sp, color = muted, modifier = Modifier.padding(16.dp)) }
        }
        // the lines in one card: time grey, tag in its own column, important tags in the accent colour
        items(shown.size) { i ->
            val l = shown[i]
            val last = i == shown.lastIndex && shownAll.size <= LOG_PREVIEW
            val shape = when {
                i == 0 && last -> RoundedCornerShape(22.dp)
                i == 0 -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                last -> RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
                else -> androidx.compose.ui.graphics.RectangleShape
            }
            LogLine(l, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, shape)
                .padding(start = 16.dp, end = 16.dp, top = if (i == 0) 14.dp else 3.dp, bottom = if (last) 14.dp else 3.dp))
        }
        if (shownAll.size > LOG_PREVIEW) item {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp))
                .clickable { showAll = !showAll }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (showAll) "Show the newest $LOG_PREVIEW" else "Show all ${shownAll.size} lines", fontSize = 13.sp, color = accent, modifier = Modifier.weight(1f))
                Text(if (showAll) "⌃" else "›", color = muted)
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            RowsCard(listOf(
                { ListRow(dev.roninlink.ui.theme.LineIcons.Shield, "Crash reports", if (crashes == 0) "none" else "$crashes") { openRow = if (openRow == "crash") "" else "crash" } },
                { ListRow(dev.roninlink.ui.theme.LineIcons.ListLines, "Notes & reports", if (reports.isEmpty()) null else "${reports.size}") { openRow = if (openRow == "notes") "" else "notes" } },
                { ListRow(dev.roninlink.ui.theme.LineIcons.Up, "Backup & export", null) { openRow = if (openRow == "backup") "" else "backup" } },
                { ListRow(dev.roninlink.ui.theme.LineIcons.Flask, "Advanced", "$sizeKb KB") { openRow = if (openRow == "adv") "" else "adv" } },
            ))
        }
        item {
            Spacer(Modifier.height(10.dp))
            when (openRow) {
                "crash" -> Card(Modifier.fillMaxWidth(), colors = cardColors()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (crashes == 0) "No crash reports kept." else "$crashes crash report(s) kept 30 days; they upload by themselves when sharing is set up.", fontSize = 13.sp, color = muted)
                        CrashGuard.lastCrash(ctx)?.let { f -> PillButton(onClick = { shareFile(ctx, f, "text/plain", "Share RoninLink crash") }) { Text("Share the last one") } }
                    }
                }
                "notes" -> Card(Modifier.fillMaxWidth(), colors = cardColors()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftField(note, { note = it }, label = { Text("What did the cluster show?") }, singleLine = true, modifier = Modifier.weight(1f))
                            PillButton(enabled = note.isNotBlank(), onClick = { RideHub.note(note); note = "" }) { Text("Note") }
                        }
                        val fmt = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault())
                        reports.take(5).forEach { r -> Text("${fmt.format(java.util.Date(r.timeMs))} · ${r.text.ifBlank { "(marked, no words)" }}", fontSize = 13.sp) }
                    }
                }
                "backup" -> BackupCard(fromRow = true)     // 0.25.2: the row already opened it (rider 9 Dec: took two taps)
                "adv" -> Card(Modifier.fillMaxWidth(), colors = cardColors()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        dev.roninlink.ToggleRow("Verbose", "Every Maps field and Bluetooth frame in the log", verbose) { RideHub.verbose.value = it; Prefs.setVerbose(ctx, it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TonalButton(enabled = hasToken, onClick = { LiveShare.uploadBundle(ctx) }) { Text("Upload zip") }
                            TonalButton(onClick = { showReport = !showReport }) { Text(if (showReport) "Hide report" else "Report") }
                            TonalButton(onClick = { RideHub.clearLogs() }) { Text("Clear") }
                        }
                        Text("Logs $sizeKb KB · crash reports $crashes · kept 30 days", fontSize = 12.sp, color = muted)
                        if (showReport) {
                            val report = remember(lines.size) { Diagnostics.report(ctx) }
                            Text(report, fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                                modifier = Modifier.fillMaxWidth().height(260.dp).verticalScroll(rememberScrollState()))
                        }
                    }
                }
            }
        }
    }
}

private const val LOG_PREVIEW = 40

/** One log line: time in grey, the tag in its own column (accent for the important ones), the text. */
@Composable
private fun LogLine(l: String, modifier: Modifier) {
    val parts = l.split(' ', limit = 3)
    Row(modifier) {
        if (parts.size == 3 && parts[0].length == 8 && parts[0][2] == ':') {
            val tag = parts[1]
            val hot = tag in setOf("STOP", "RIDE", "FRAMES", "WARMUP", "HOT", "ALERT", "CRASH", "EXIT") ||
                Regex("fail|error|rejected|could not", RegexOption.IGNORE_CASE).containsMatchIn(l)
            Text(parts[0], fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = muted, lineHeight = 15.sp)
            Text(tag, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1,
                color = if (hot) accent else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 8.dp).width(64.dp))
            Text(parts[2], fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.weight(1f))
        } else Text(l, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

/** Backup and restore of settings, rides and fill-ups; rides as CSV (rider 2 Dec 2026). */
@Composable
private fun BackupCard(fromRow: Boolean = false) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by Backup.status.collectAsState()
    var open by remember { mutableStateOf(fromRow) }
    var auto by remember { mutableStateOf(Prefs.autoBackup(ctx)) }
    var confirmRestore by remember { mutableStateOf<(() -> Unit)?>(null) }
    val lastAt = remember(st) { Prefs.lastBackupAt(ctx) }
    fun io(block: () -> Unit) { scope.launch { withContext(Dispatchers.IO) { block() } } }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) io {
            Backup.status.value = runCatching {
                ctx.contentResolver.openOutputStream(uri)!!.use { it.write(Backup.snapshot(ctx).toByteArray()) }
                Prefs.setLastBackupAt(ctx, System.currentTimeMillis())
                Backup.Status(message = "Backup saved")
            }.getOrElse { Backup.Status(message = "Save failed: ${it.message}", ok = false) }
        }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirmRestore = {
            io {
                Backup.status.value = runCatching {
                    Backup.Status(message = Backup.restore(ctx, ctx.contentResolver.openInputStream(uri)!!.bufferedReader().readText()))
                }.getOrElse { Backup.Status(message = "Restore failed: ${it.message}", ok = false) }
            }
        }
    }
    confirmRestore?.let { go ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmRestore = null },
            title = { Text("Restore backup?") },
            text = { Text("Settings are replaced by the backup's. Rides and fill-ups are merged: nothing on this phone is deleted. The GitHub token stays as it is.") },
            confirmButton = { PillButton(shape = Corner, onClick = { confirmRestore = null; go() }) { Text("Restore") } },
            dismissButton = { TonalButton(shape = Corner, onClick = { confirmRestore = null }) { Text("Cancel") } },
        )
    }
    Card(Modifier.fillMaxWidth(), colors = cardColors(), border = cardBorder()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!fromRow) Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                Text("Backup and export", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(if (open) "▲" else "▼", color = muted)
            }
            if (!open) {
                Text(if (lastAt > 0) "Last backup: " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(lastAt)) else "No backup yet: tap to open", fontSize = 12.sp, color = muted)
                return@Column
            }
            Text("Settings, saved bike, places, chain, fuel calibration, rides and fill-ups. Never the GitHub token.", fontSize = 12.sp, color = muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(shape = Corner, enabled = !st.busy, onClick = { saveLauncher.launch(Backup.fileName()) }) { Text("Save backup") }
                TonalButton(shape = Corner, enabled = !st.busy, onClick = { openLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) { Text("Restore file") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(shape = Corner, enabled = !st.busy, onClick = { io { Backup.push(ctx, "manual") } }) { Text("Back up to GitHub") }
                TonalButton(shape = Corner, enabled = !st.busy, onClick = { confirmRestore = { io { Backup.pullLatest(ctx) } } }) { Text("Restore latest") }
            }
            TonalButton(shape = Corner, onClick = {
                io { val f = Backup.ridesCsv(ctx); scope.launch { shareFile(ctx, f, "text/csv", "Export RoninLink rides") } }
            }) { Text("Export rides (CSV)") }
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    Text("Back up to GitHub after every ride", fontSize = 13.sp)
                }
                Switch(checked = auto, onCheckedChange = { auto = it; Prefs.setAutoBackup(ctx, it) })
            }
            if (lastAt > 0) Text("Last backup: " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(lastAt)), fontSize = 12.sp, color = muted)
            st.message?.let { Text(it, fontSize = 12.sp, color = if (st.ok) RoninTheme.ext.good else RoninTheme.ext.bad) }
        }
    }
}

@Composable
private fun LiveShareCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by LiveShare.status.collectAsState()
    var open by remember { mutableStateOf(false) }
    var repo by remember { mutableStateOf(Prefs.shareRepo(ctx)) }
    var token by remember { mutableStateOf(Prefs.shareToken(ctx)) }
    var testResult by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth(), colors = cardColors()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // 0.25.1 (Log mockup): green dot + "Sharing live", how often, the last upload; switch on the right
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(if (st.on) RoninTheme.ext.good else muted, androidx.compose.foundation.shape.CircleShape))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(if (st.on) "Sharing live" else "Not sharing", fontSize = 15.sp)
                    Text(
                        when {
                            token.isBlank() -> "Set up the private repo and token below"
                            st.on -> "Last upload ${st.lastUpload ?: "–"} · ${st.chunks} files · private logs repo"
                            else -> st.lastUpload?.let { "Last upload $it" } ?: "Off"
                        },
                        fontSize = 12.5.sp, color = muted,
                    )
                }
                val every = dev.roninlink.protocol.ShareInterval.choices.firstOrNull { it.first == Prefs.shareEvery(ctx) }?.second ?: ""
                Text(every.replace("Every ", "every ").replace("Automatic", "auto"), fontSize = 12.sp, color = muted, modifier = Modifier.padding(horizontal = 8.dp))
                Switch(
                    checked = st.on, enabled = token.isNotBlank(),
                    onCheckedChange = { if (it) LiveShare.start(ctx) else LiveShare.stop(ctx) },
                )
            }
            // last attempt, result, countdown
            if (st.lastAttempt != null) {
                Text(
                    (if (st.lastOk == true) "✓ " else "✗ ") + "Last: ${st.lastWhat ?: "upload"} at ${st.lastAttempt}",
                    fontSize = 12.sp, color = if (st.lastOk == true) RoninTheme.ext.good else RoninTheme.ext.bad,
                )
            }
            if (st.error != null && st.lastOk == false) Text(st.error!!, fontSize = 12.sp, color = RoninTheme.ext.bad)
            st.failedParts?.let { Text("Not uploaded after 3 tries: $it. Tap Upload now again, or use Upload diagnostics zip.", fontSize = 12.sp, color = RoninTheme.ext.bad) }
            if (st.on) {
                var now by remember { mutableStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
                val secs = ((st.nextAtMs - now) / 1000).coerceAtLeast(0)
                Text(
                    "Next upload in ${secs}s" + (st.idleNote?.let { " · $it" } ?: ""),
                    fontSize = 12.sp, color = muted,
                )
            }
            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Setup: repo, token, how often", fontSize = 13.sp, color = muted, modifier = Modifier.weight(1f))
                Text(if (open) "⌃" else "›", fontSize = 16.sp, color = muted)
            }
            if (open) {
                Text("New log lines go to a private repo while this is on.", fontSize = 12.sp)
                var every by remember { mutableStateOf(Prefs.shareEvery(ctx)) }
                Dropdown("Upload every", dev.roninlink.protocol.ShareInterval.choices, every) { every = it; Prefs.setShareEvery(ctx, it) }
                if (every == dev.roninlink.protocol.ShareInterval.AUTO) Text("Automatic: 10 s while riding or navigating, 1 min parked, 5 min without the bike.", fontSize = 12.sp, color = muted)
                SoftField(
                    repo, { repo = it; Prefs.setShareRepo(ctx, it) }, label = { Text("Private repo (owner/name)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                SoftField(
                    token, { token = it; Prefs.setShareToken(ctx, it) }, label = { Text("Fine-grained token") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TonalButton(shape = Corner, enabled = token.isNotBlank(), onClick = {
                        testResult = "Testing…"
                        scope.launch { testResult = withContext(Dispatchers.IO) { LiveShare.test(ctx) } }
                    }) { Text("Test upload") }
                    Text(testResult, fontSize = 12.sp)
                }
            }
        }
    }
}

private fun shareFile(ctx: Context, zip: java.io.File, mime: String = "application/zip", title: String = "Share RoninLink diagnostics") {
    SafeOpen.share(ctx, zip, mime, title)       // 0.22.7: copies into the shareable folder, never crashes
}
