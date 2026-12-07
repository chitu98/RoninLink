package dev.roninlink

import android.content.Context
import android.util.Log
import dev.roninlink.protocol.Frame
import dev.roninlink.protocol.NavState
import dev.roninlink.protocol.Telemetry
import dev.roninlink.protocol.TxOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Link { IDLE, SCANNING, CONNECTING, CONNECTED, READY, DISCONNECTED }

data class FoundBike(val name: String, val address: String, val rssi: Int)

/** Shared state between the service, the notification reader and the UI, plus the session log. */
object RideHub {
    const val TAG = "RoninLink"

    val link = MutableStateFlow(Link.IDLE)
    val telemetry = MutableStateFlow(Telemetry())
    /** What the cluster shows because of what we sent (Cluster tab replica). */
    val mirror = MutableStateFlow(dev.roninlink.protocol.Mirror())
    /** True while the app's screen is open (activity started). */
    @Volatile var appVisible = false
    val nav = MutableStateFlow<NavState?>(null)
    val found = MutableStateFlow<List<FoundBike>>(emptyList())
    val tx = MutableStateFlow(TxOptions())
    /** Lab is driving the cluster: automatic nav frames pause. */
    val labBusy = MutableStateFlow(false)
    /** A screen to open ("bench:<scenario id>"), set by Lab's To run card; cleared by whoever opens it. */
    val goTo = MutableStateFlow<String?>(null)
    /** DASH picked in the menu for this ride (null = Settings decide). */
    val dashSession = MutableStateFlow<Boolean?>(null)
    /** Button finder: log every change of the bike's switch bytes. */
    val buttonWatch = MutableStateFlow(false)
    val watchLines = MutableStateFlow<List<String>>(emptyList())
    val watcher = dev.roninlink.protocol.FieldWatcher()
    /** Lab bike finder (switches and values the cluster shows). */
    val finder = dev.roninlink.protocol.BikeFinder()
    /** Status frame [16]: tell the bike a voice assistant is available (i-button experiment). */
    val voiceFlag = MutableStateFlow(false)

    /** Cluster: probe running (status frame carries ClusterSlots.PROBE), phone counts for the number displays. */
    val probing = MutableStateFlow(false)
    val phoneMissed = MutableStateFlow(0)
    val phoneUnread = MutableStateFlow(0)

    /** When the bike last reported speed > 0 (for "riding" decisions such as auto-reply). */
    @Volatile var lastMovingAt = 0L

    /** Fuel used on the current ride (from the bike's fuel counter). */
    val fuelLive = MutableStateFlow<dev.roninlink.protocol.SmoothScore.LiveFuel?>(null)

    /** Games. */
    val rev = MutableStateFlow<dev.roninlink.protocol.RevMatch.State?>(null)
    val smoothLive = MutableStateFlow<Int?>(null)
    val rides = MutableStateFlow<List<dev.roninlink.protocol.RideSummary>>(emptyList())

    /** Fixed (signal, battery) icon values instead of the phone's; null = phone values. */
    val iconOverride = MutableStateFlow<Pair<Int, Int>?>(null)
    /** What a running Lab test is sending right now, shown large on the Lab tab. */
    val labShowing = MutableStateFlow<String?>(null)
    /** Extra detail in the log: every Maps notification field, GATT callbacks. */
    val verbose = MutableStateFlow(false)
    /** Settings and Lab tests downloaded without an APK update (see Remote). */
    val config = MutableStateFlow(dev.roninlink.protocol.RemoteConfig())
    val recipes = MutableStateFlow<List<Remote.Recipe>>(emptyList())
    /** Bumped when a downloaded test finishes, so the Lab list refreshes its "Ran …" marks. */
    val recipeRuns = MutableStateFlow(0)
    /** Status [16] answer to the i-button: 0x20 busy, 0x50 done, null = normal. */
    val iFlag = MutableStateFlow<Int?>(null)
    /** Coach mode hint now showing, and the ride's sweet-spot share. */
    val coachKind = MutableStateFlow<dev.roninlink.protocol.Coach.Kind?>(null)
    val coachScore = MutableStateFlow<Int?>(null)
    /** Latest song title from the music app's notification. */
    val track = MutableStateFlow<String?>(null)
    /** Item the one-button menu shows on the cluster right now. */
    val menuShowing = MutableStateFlow<String?>(null)
    /** Bumped when a setting changes that another screen shows (e.g. the saved bike is forgotten in Settings). */
    val prefsVersion = MutableStateFlow(0)
    /** Warm-up advice for the phone while the guide runs (null = none). */
    val warmUp = MutableStateFlow<String?>(null)
    /** Services and characteristics found on the bike at the last connection. */
    @Volatile var gattDump: String = "(not connected yet)"

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    var logDir: File? = null
        private set
    private val day = SimpleDateFormat("dd-MM-yyyy", Locale.US)
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun init(context: Context) {
        if (logDir != null) return
        logDir = File(context.filesDir, "logs").apply { mkdirs() }
        verbose.value = Prefs.verbose(context)
        val app = context.applicationContext
        // Verbose while navigating (rider 2 Dec 2026): every Maps field is in the log for each ride. Back to the
        // rider's own setting 2 min after navigation ends (a reroute can drop the notification for a moment).
        hubScope.launch {
            nav.map { it != null }.distinctUntilChanged().collectLatest { on ->
                if (on && !verbose.value) { autoVerbose = true; verbose.value = true; log("VERBOSE on (navigation started)") }
                if (!on && autoVerbose) {
                    delay(120_000)
                    autoVerbose = false
                    if (!Prefs.verbose(app)) { verbose.value = false; log("VERBOSE off (navigation ended)") }
                }
            }
        }
    }
    private val hubScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default +
        kotlinx.coroutines.CoroutineExceptionHandler { _, e -> log("ERROR in hub: ${e.javaClass.simpleName}: ${e.message?.take(120)}") })
    @Volatile private var autoVerbose = false

    /** One line in the on-screen log, in today's file and in logcat. Same format as Disha ("HH:mm:ss FROM BIKE ..."). */
    @Synchronized
    fun log(line: String) {
        val now = Date()
        val full = "${clock.format(now)} $line"
        _log.update { (it + full).takeLast(400) }
        Log.i(TAG, line)
        logDir?.let { dir -> runCatching { File(dir, "${day.format(now)}.txt").appendText(full + "\n") } }
    }

    fun debug(line: String) { if (verbose.value) log("DBG $line") }

    fun logRx(raw: ByteArray) = log("FROM BIKE ${Frame.hex(raw)}")
    fun logTx(wire: ByteArray) = log("TO BIKE ${Frame.hex(wire)}")

    /** What the rider saw, typed in during a test ("clock shows 03:45"), lined up with the frames around it. */
    fun note(text: String) { if (text.isNotBlank()) log("NOTE $text") }

    fun foundBike(b: FoundBike) = found.update { list -> (list.filter { it.address != b.address } + b).sortedByDescending { it.rssi } }

    fun recentLines(n: Int): List<String> = _log.value.takeLast(n)

    fun clearLogs() {
        logDir?.listFiles()?.forEach { it.delete() }
        _log.value = emptyList()
    }
}

object BuildInfo { val VERSION: String get() = BuildConfig.VERSION_NAME }
