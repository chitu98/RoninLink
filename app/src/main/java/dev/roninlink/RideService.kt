package dev.roninlink

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.roninlink.protocol.ClusterSlots
import dev.roninlink.protocol.DistanceProbe
import dev.roninlink.protocol.Frame
import dev.roninlink.protocol.HealthAlerts
import dev.roninlink.protocol.Maintenance
import dev.roninlink.protocol.NavState
import dev.roninlink.protocol.StreetText
import dev.roninlink.protocol.MapsParser
import dev.roninlink.protocol.RevMatch
import dev.roninlink.protocol.RideSummary
import dev.roninlink.protocol.Sample
import dev.roninlink.protocol.SmoothScore
import dev.roninlink.protocol.RoninTx
import dev.roninlink.protocol.TurnCodes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Keeps the bike link alive in the background and drives the cluster. */
class RideService : Service() {

    companion object {
        const val ACTION_SCAN = "scan"
        const val ACTION_CONNECT = "connect"
        const val ACTION_DISCONNECT = "disconnect"
        const val ACTION_STOP = "stop"
        const val ACTION_SHARE = "share"
        const val ACTION_CHAIN_DONE = "chainDone"
        private const val KEEPALIVE_MS = 3_000L
        /** Characters the message line shows ("HELLO RONIN" fitted, 30 Nov 2026). */
        private const val MESSAGE_WIDTH = 11
        private const val CHAIN_NOTIF_ID = 2
        const val EXTRA_ADDRESS = "address"
        private const val CHANNEL = "ride"
        private const val NOTIF_ID = 1

        @Volatile var instance: RideService? = null
            private set

        fun start(context: Context, action: String, address: String? = null) {
            val i = Intent(context, RideService::class.java).setAction(action)
            if (address != null) i.putExtra(EXTRA_ADDRESS, address)
            ContextCompat.startForegroundService(context, i)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var ble: RoninBle
    private var statusJob: Job? = null
    private var labJob: Job? = null
    private var revJob: Job? = null
    private var revGame: RevMatch? = null
    private val smooth = SmoothScore()
    private val health = HealthAlerts()
    private val speaker by lazy { Speaker(this) }

    /** An alert: spoken in the helmet (if on), shown on the cluster and logged. */
    fun alert(spoken: String, cluster: String, log: String) {
        RideHub.log(log)
        if (Prefs.spokenAlerts(this)) speaker.say(spoken)
        flashText(cluster, seconds = 6)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        RideHub.init(this)
        ble = RoninBle(this) { onBikeReady() }
        createChannel()
        goForeground("Starting")
        scope.launch { navLoop() }
        scope.launch { gameFeed() }
        scope.launch { stallWatch() }
        RideHub.rides.value = Rides.load(this)
        scope.launch {
            combine(RideHub.link, RideHub.nav, LiveShare.status) { l, n, sh -> Triple(l, n, sh.on) }.collect { (l, n, sharing) ->
                val line = when (l) {
                    Link.READY -> n?.let { "${it.maneuver.label} in ${it.distanceM ?: 0} m" } ?: "Connected to bike"
                    Link.CONNECTED, Link.CONNECTING -> "Connecting to bike"
                    Link.DISCONNECTED -> "Waiting for bike (switch ignition on)"
                    Link.SCANNING -> "Scanning"
                    Link.IDLE -> "Idle"
                }
                notifyText(line + if (sharing) " · live log on" else "")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SCAN -> ble.startScan()
            ACTION_CONNECT -> {
                val addr = intent.getStringExtra(EXTRA_ADDRESS) ?: Prefs.address(this)
                if (addr != null) ble.connect(addr)
            }
            ACTION_DISCONNECT -> ble.disconnect()
            ACTION_STOP -> { ble.disconnect(); stopSelf() }
            ACTION_CHAIN_DONE -> {
                RideHub.telemetry.value.odometerKm?.let { Prefs.chainCleaned(this, it); RideHub.log("CHAIN cleaned at %.1f km (notification)".format(it)) }
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(CHAIN_NOTIF_ID)
            }
            ACTION_SHARE -> if (LiveShare.status.value.on) LiveShare.stop(this) else LiveShare.start(this)
            null -> Prefs.address(this)?.let { ble.connect(it) }   // restarted by the system
        }
        return START_STICKY
    }

    // ---------- chain reminder ----------

    /** After connecting: wait for the odometer, then remind on the cluster (and phone when due). */
    private suspend fun chainCheck() {
        var odo: Double? = null
        repeat(20) { if (odo == null) { odo = RideHub.telemetry.value.odometerKm; if (odo == null) delay(1_000) } }
        val km = odo ?: return
        if (Prefs.chainDoneAt(this) < 0) {
            Prefs.setChainDoneAt(this, km)
            RideHub.log("CHAIN counting from %.1f km".format(km))
            return
        }
        val st = Maintenance.chain(km, Prefs.chainDoneAt(this), Prefs.chainInterval(this))
        RideHub.log("CHAIN %.0f km since clean, due=%s".format(st.sinceKm, st.due))
        val text = st.clusterText() ?: return
        delay(3_000)                      // after the rider greeting
        repeat(4) { send(RoninTx.message(text)); delay(1_500) }
        if (st.due) {
            notifyChainDue(st.sinceKm)
            if (Prefs.spokenAlerts(this)) speaker.say("Chain cleaning is due. %.0f kilometres since the last clean.".format(st.sinceKm))
        }
    }

    private fun notifyChainDue(sinceKm: Double) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("maint", "Maintenance", NotificationManager.IMPORTANCE_DEFAULT))
        val done = PendingIntent.getService(
            this, 3, Intent(this, RideService::class.java).setAction(ACTION_CHAIN_DONE), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, "maint")
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Clean and lube the chain")
            .setContentText("%.0f km since the last clean".format(sinceKm))
            .setAutoCancel(true)
            .addAction(0, "Done", done)
            .build()
        nm.notify(CHAIN_NOTIF_ID, n)
    }

    // ---------- games ----------

    /** Turn each speed/rpm frame (about 1/s) into a Sample for Smooth Rider and Rev Match. */
    /**
     * On 1 Dec the bike's Bluetooth froze after navigation ended: it repeated one 5A 11 frame 4 times a second and sent
     * no speed frames until the link dropped 90 s later. If frames keep coming but no speed frame for 10 s, reconnect.
     */
    private suspend fun stallWatch() {
        while (true) {
            delay(2_000)
            val t = RideHub.telemetry.value
            val now = System.currentTimeMillis()
            if (RideHub.link.value != Link.READY) continue
            val framesFlowing = now - t.lastFrameAt < 3_000
            // frozen: the bike repeats one identical frame (any type, including speed) instead of its normal mix
            val repeating = ble.repeatStartAt > 0 && now - ble.repeatStartAt > 8_000 && framesFlowing
            val noSpeed = t.lastSpeedFrameAt != 0L && framesFlowing && now - t.lastSpeedFrameAt > 12_000
            if (repeating || noSpeed) {
                ble.reconnect(
                    if (repeating) "bike stream frozen (same frame repeated for ${(now - ble.repeatStartAt) / 1000} s)"
                    else "bike stream frozen (no speed data for ${(now - t.lastSpeedFrameAt) / 1000} s)",
                )
                RideHub.telemetry.value = t.copy(lastSpeedFrameAt = 0L)
            }
        }
    }

    private suspend fun gameFeed() {
        var lastAt = 0L
        var lastLink = RideHub.link.value
        combine(RideHub.telemetry, RideHub.link) { t, l -> t to l }.collect { (t, l) ->
            if (lastLink == Link.READY && l != Link.READY) endRide("link lost")
            lastLink = l
            if (l != Link.READY || t.lastSpeedFrameAt == 0L || t.lastSpeedFrameAt == lastAt) return@collect
            lastAt = t.lastSpeedFrameAt
            val sample = Sample(
                t.lastSpeedFrameAt, t.speedKmh ?: 0, t.rpm ?: 0, t.throttleRaw ?: 0, t.gear, t.odometerKm, t.fuelCounter,
                t.rainMode, t.baroHpa,
            )
            if ((t.speedKmh ?: 0) > 0) RideHub.lastMovingAt = t.lastSpeedFrameAt
            for (k in health.check(t, t.lastSpeedFrameAt)) alert(k.spoken, k.cluster, "HEALTH ${k.name}")
            smooth.feed(sample)?.let { saveRide(it) }
            RideHub.smoothLive.value = smooth.liveScore()
            RideHub.fuelLive.value = smooth.liveFuel()
            revGame?.let { g -> RideHub.rev.value = g.feed(sample, t.engineC) }
        }
    }

    private fun endRide(why: String) {
        smooth.finish()?.let { saveRide(it); RideHub.log("RIDE ended ($why)") }
        RideHub.smoothLive.value = null
        RideHub.fuelLive.value = null
    }

    private fun saveRide(r: RideSummary) {
        if (r.distanceKm < 0.5) { RideHub.log("RIDE too short to score (${r.distanceKm} km)"); return }
        val best = RideHub.rides.value.maxOfOrNull { it.score } ?: -1
        Rides.save(this, r)
        RideHub.rides.value = RideHub.rides.value + r
        RideHub.log("RIDE score=${r.score} km=${r.distanceKm} brakes=${r.harshBrakes} accels=${r.harshAccels} jerks=${r.throttleJerks} " +
            "fuel=%.0fml idle=%.0fml kmpl=%s".format(r.fuelMl, r.idleMl, r.kmPerL?.let { "%.1f".format(it) } ?: "-"))
        if (RideHub.link.value == Link.READY) {
            scope.launch {
                val text = if (r.score > best) "BEST ${r.score}" else "SMOOTH ${r.score}"
                repeat(5) { send(RoninTx.message(text)); delay(1000) }
            }
        }
    }

    /** Rev Match: parked only. The cluster message line shows the target and hints, once a second. */
    fun startRevMatch() {
        if (RideHub.link.value != Link.READY) return
        revJob?.cancel()
        val g = RevMatch()
        revGame = g
        RideHub.rev.value = g.start(System.currentTimeMillis())
        RideHub.log("GAME rev match start")
        revJob = scope.launch {
            try {
                while (isActive) {
                    val st = g.state
                    send(RoninTx.message(st.message))
                    when (st.phase) {
                        RevMatch.Phase.ROUND_WON, RevMatch.Phase.ROUND_MISSED -> {
                            repeat(2) { delay(1000); send(RoninTx.message(st.message)) }
                            RideHub.rev.value = g.advance(System.currentTimeMillis())
                        }
                        RevMatch.Phase.FINISHED -> {
                            if (st.total > Prefs.revBest(this@RideService)) Prefs.setRevBest(this@RideService, st.total)
                            RideHub.log("GAME rev match end total=${st.total} (${st.hint})")
                            repeat(4) { delay(1000); send(RoninTx.message(st.message)) }
                            break
                        }
                        else -> delay(1000)
                    }
                }
            } finally {
                revGame = null
            }
        }
    }

    fun stopRevMatch() {
        revJob?.cancel(); revGame = null
        RideHub.rev.value = null
        RideHub.log("GAME rev match stopped")
    }

    /** A call was missed (from the notification reader): auto-reply if riding and switched on. */
    fun onMissedCall() {
        if (!Prefs.autoReply(this)) return
        val riding = System.currentTimeMillis() - RideHub.lastMovingAt < 120_000
        if (!riding) { RideHub.log("AUTOREPLY skipped: not riding"); return }
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { AutoReply.replyToLatestMissed(this@RideService) }
    }

    override fun onDestroy() {
        endRide("app stopped")
        instance = null
        scope.cancel()
        ble.disconnect()
        super.onDestroy()
    }

    // ---------- what the stock app does on connect ----------

    private fun onBikeReady() {
        RideHub.log("READY")
        Prefs.setLastConnectedAt(this, System.currentTimeMillis())
        scope.launch { chainCheck() }
        statusJob?.cancel()
        statusJob = scope.launch {
            val name = Prefs.riderName(this@RideService)
            if (name.isNotBlank()) {
                val steps = RoninTx.marquee(name, RoninTx.CALLER_WIDTH)
                if (steps.size == 1) repeat(3) { send(RoninTx.riderName(name)); delay(400) }
                else repeat(2) {                                  // long welcome: scroll it twice
                    steps.forEachIndexed { i, w ->
                        send(RoninTx.riderName(w))
                        delay(if (i == 0) 1500L else if (i == steps.lastIndex) 1000L else 350L)
                    }
                }
            }
            delay(400)
            // The bike's Bluetooth freezes 9-10 s after the phone's last write (13 of 13 cases, 1 Dec 2026), so never
            // let 3 s pass without one. The status frame doubles as the keep-alive and keeps the clock right.
            var lastStatus = 0L
            while (isActive) {
                val now = System.currentTimeMillis()
                if (now - ble.lastWriteAt >= KEEPALIVE_MS || now - lastStatus >= statusIntervalMs()) {
                    sendStatus(); lastStatus = now
                }
                delay(1_000)
            }
        }
    }

    fun sendStatus(force24h: Boolean? = null) {
        val use24 = force24h ?: Prefs.use24h(this, DateFormat.is24HourFormat(this))
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val phoneBatt = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 } ?: 100
        val t = RideHub.telemetry.value
        val battLevel = when (Prefs.batterySource(this)) {
            ClusterSlots.BatterySource.PHONE -> when {
                phoneBatt <= 20 -> 0; phoneBatt <= 40 -> 1; phoneBatt <= 60 -> 2; phoneBatt <= 80 -> 3; else -> 4
            }
            ClusterSlots.BatterySource.BIKE -> ClusterSlots.bikeBatteryLevel(t.batteryV)
            ClusterSlots.BatterySource.EMPTY -> 0
            ClusterSlots.BatterySource.HIDE -> ClusterSlots.HIDE_ICONS_VALUE
        }
        val signal = when (Prefs.signalSource(this)) {
            ClusterSlots.SignalSource.PHONE -> 4
            ClusterSlots.SignalSource.COUNTDOWN -> ClusterSlots.countdownBars(RideHub.nav.value?.distanceM) ?: 4
            ClusterSlots.SignalSource.EMPTY -> 0
        }
        val extra = HashMap<Int, Int>()
        if (RideHub.probing.value) extra.putAll(ClusterSlots.PROBE)
        else {
            val smooth = RideHub.smoothLive.value
            Prefs.missedByte(this).takeIf { it >= 2 }?.let {
                extra[it] = ClusterSlots.value(Prefs.slotMissed(this), RideHub.phoneMissed.value, smooth, t)
            }
            Prefs.msgByte(this).takeIf { it >= 2 }?.let {
                extra[it] = ClusterSlots.value(Prefs.slotMsg(this), RideHub.phoneUnread.value, smooth, t)
            }
        }
        val icons = RideHub.iconOverride.value
        send(
            RoninTx.status(
                use24h = use24,
                signalBars = icons?.first ?: signal,
                batteryRaw = icons?.second ?: battLevel,
                voiceAssist = RideHub.voiceFlag.value,
                extra = extra,
            ),
        )
    }

    /** Status updates every 10 s when a display shows live data, otherwise every minute. */
    private fun statusIntervalMs(): Long {
        val live = setOf(ClusterSlots.Source.SMOOTH, ClusterSlots.Source.ENGINE_C, ClusterSlots.Source.FUEL, ClusterSlots.Source.BIKE_VOLTS)
        val dynamic = RideHub.probing.value ||
            (Prefs.missedByte(this) >= 2 && Prefs.slotMissed(this) in live) ||
            (Prefs.msgByte(this) >= 2 && Prefs.slotMsg(this) in live) ||
            Prefs.batterySource(this) == ClusterSlots.BatterySource.BIKE
        return if (dynamic) 10_000 else 60_000
    }

    /** Show 11/22/33/44 in the candidate bytes for [seconds] so the rider can read which number lands where. */
    fun startProbe(seconds: Int = 30) {
        scope.launch {
            RideHub.probing.value = true
            RideHub.log("PROBE status bytes ${ClusterSlots.PROBE}")
            repeat(seconds / 3) { sendStatus(); delay(3_000) }
            RideHub.probing.value = false
            sendStatus()
            RideHub.log("PROBE done")
        }
    }

    /** Lab: show fixed values in the signal and battery icons (kept through the minute clock updates). Null = phone values. */
    fun setIcons(signal: Int?, battery: Int?) {
        RideHub.iconOverride.value = if (signal == null || battery == null) null else signal.coerceIn(0, 15) to battery.coerceIn(0, 15)
        RideHub.log("ICONS ${RideHub.iconOverride.value ?: "phone values"}")
        sendStatus()
    }

    /** Send a PLAIN frame; checksum and scrambling follow the current Lab options. */
    fun send(plain: ByteArray, needsChecksum: Boolean = false): Boolean =
        ble.send(RideHub.tx.value.encode(plain, needsChecksum))

    /** Send bytes exactly as given (Lab raw mode). */
    fun sendRaw(wire: ByteArray): Boolean = ble.send(wire)

    private var callerJob: Job? = null

    /**
     * Show an incoming caller. Names wider than the cluster scroll (marquee): hold the start 1.5 s, move one character
     * every 350 ms, hold the end 1 s, repeat, until the call notification goes away or [maxSeconds] pass.
     */
    fun sendCaller(name: String, maxSeconds: Int = 45) {
        callerJob?.cancel()
        val steps = RoninTx.marquee(name, RoninTx.CALLER_WIDTH)
        RideHub.log("CALLER $name (${steps.size} step(s))")
        callerJob = scope.launch {
            val end = System.currentTimeMillis() + maxSeconds * 1000L
            while (isActive && System.currentTimeMillis() < end) {
                steps.forEachIndexed { i, window ->
                    send(RoninTx.caller(window))
                    delay(
                        when {
                            steps.size == 1 -> 1000L
                            i == 0 -> 1500L
                            i == steps.lastIndex -> 1000L
                            else -> 350L
                        },
                    )
                }
            }
        }
    }

    private var flashJob: Job? = null

    /** Show [text] on the message line for [seconds], scrolling if it is longer than the line. */
    fun flashText(text: String, seconds: Int = 10) {
        if (RideHub.link.value != Link.READY) return
        if (callerJob?.isActive == true) return                 // the caller has the line
        flashJob?.cancel()
        val steps = RoninTx.marquee(text, MESSAGE_WIDTH)
        flashJob = scope.launch {
            val end = System.currentTimeMillis() + seconds * 1000L
            while (isActive && System.currentTimeMillis() < end) {
                steps.forEachIndexed { i, window ->
                    send(RoninTx.message(window))
                    delay(if (steps.size == 1) 1000L else if (i == 0) 1500L else if (i == steps.lastIndex) 1000L else 350L)
                }
            }
        }
    }

    /** Song changed (from the music app's notification). */
    fun onTrack(title: String, artist: String?) {
        if (!Prefs.songOnCluster(this)) return
        val n = RideHub.nav.value
        if (n != null && (n.distanceM ?: 0) < 300) return       // never cover the arrow close to a turn
        val text = RoninTx.englishOnly(title).ifBlank { return }
        RideHub.log("SONG $text")
        flashText(text, seconds = 10)
    }

    fun callEnded() {
        if (callerJob?.isActive == true) RideHub.log("CALLER ended")
        callerJob?.cancel()
    }

    // ---------- navigation ----------

    private var lastBars: Int? = null

    private suspend fun navLoop() {
        while (true) {
            delay(500)                                   // stock app resends every 500 ms
            val n = RideHub.nav.value ?: continue
            if (RideHub.link.value != Link.READY || RideHub.labBusy.value) continue
            if (ble.pending() > 4) continue              // do not pile up behind a slow link
            if (Prefs.signalSource(this) == ClusterSlots.SignalSource.COUNTDOWN) {
                val bars = ClusterSlots.countdownBars(n.distanceM)
                if (bars != lastBars) { lastBars = bars; sendStatus() }
            }
            // Only the arrow frame: the Ronin has no turn-text area, and 4 acknowledged writes/s made the bike pause its
            // speed data for 7-12 s at a time (1 Dec 2026). Send on change, and repeat every 2 s.
            val frame = RoninTx.nav(n.wireDistance(), n.etaMin ?: 0, TurnCodes.of(n.maneuver), n.stage())
            val now = System.currentTimeMillis()
            if (!frame.contentEquals(lastNavFrame) || now - lastNavSentAt >= 2_000) {
                send(frame, needsChecksum = true); lastNavFrame = frame; lastNavSentAt = now
            }
            maybeFlashStreet(n)
        }
    }

    private var lastNavFrame: ByteArray? = null
    private var lastNavSentAt = 0L
    private var flashedFor: String? = null

    /** Optional: show the street briefly on the text line ~300 m before a turn (once per turn). */
    private fun maybeFlashStreet(n: NavState) {
        if (!Prefs.streetFlash(this) || n.street.isBlank()) return
        val d = n.distanceM ?: return
        val key = "${n.maneuver}|${n.street}"
        if (d in 120..320 && key != flashedFor) {
            flashedFor = key
            val text = StreetText.short(n.street)
            RideHub.log("FLASH street $text")
            flashText(text, seconds = 3)
        }
    }

    // ---------- Lab ----------

    /** Hold one turn code on the cluster for [seconds]. */
    fun labNav(code: Int, distanceM: Int, stage: Int, text: String, seconds: Int) {
        labJob?.cancel()
        labJob = scope.launch {
            RideHub.labBusy.value = true
            RideHub.log("LAB nav code=0x%02X dist=%d stage=%d text=%s".format(code, distanceM, stage, text))
            val end = System.currentTimeMillis() + seconds * 1000L
            while (isActive && System.currentTimeMillis() < end) {
                send(RoninTx.nav(distanceM, 5, code, stage), needsChecksum = true)
                sendNavText(text)
                delay(500)
            }
            RideHub.labBusy.value = false
        }
    }

    /** Step through turn codes so you can film the cluster and note which arrow each code draws. */
    fun labSweep(from: Int, to: Int, secondsEach: Double) {
        labJob?.cancel()
        labJob = scope.launch {
            RideHub.labBusy.value = true
            try {
                for (code in from..to) {
                    val label = "CODE %02X".format(code)
                    RideHub.labShowing.value = "$label  (cluster distance = $code m)"
                    RideHub.log("SWEEP code=0x%02X".format(code))
                    val end = System.currentTimeMillis() + (secondsEach * 1000).toLong()
                    while (isActive && System.currentTimeMillis() < end) {
                        // distance carries the code in decimal, so the cluster itself shows which code it is
                        send(RoninTx.nav(code, 5, code, 1), needsChecksum = true)
                        sendNavText(label)
                        delay(500)
                    }
                }
            } finally {
                RideHub.labBusy.value = false
                RideHub.labShowing.value = null
            }
        }
    }

    /** One way of sending the turn text; the variant test tries each. Frames are wire-ready. */
    private class TextVariant(val id: String, val what: String, val frames: () -> List<ByteArray>)

    private fun wire(plain: ByteArray, checksum: Boolean, keepByte18: Boolean = false) =
        RideHub.tx.value.encode(plain, checksum, keepByte18)

    /**
     * Turn-text experiment: a right arrow at 300 m is held while the text is sent a different way in each step.
     * Note which letter shows text on the cluster.
     */
    fun labTextVariants(secondsEach: Int = 6) {
        val arrow = { wire(RoninTx.nav(300, 7, 0x03, 1), true) }
        val variants = listOf(
            TextVariant("A", "5B4F with checksum (old default)") { listOf(arrow(), wire(RoninTx.navText("A WITH CSUM"), true)) },
            TextVariant("B", "5B4F no checksum") { listOf(arrow(), wire(RoninTx.navText("B NO CSUM"), false)) },
            TextVariant("C", "5B4F 17 chars in bytes 2-18") {
                listOf(arrow(), wire(RoninTx.navText17("C SEVENTEEN CHARS"), false, keepByte18 = true))
            },
            TextVariant("D", "text sent before arrow") { listOf(wire(RoninTx.navText("D TEXT FIRST"), false), arrow()) },
            TextVariant("E", "text alone, no arrow") { listOf(wire(RoninTx.navText("E TEXT ALONE"), false)) },
            TextVariant("F", "arrow at 40 m, stage 4 (turn close)") {
                listOf(wire(RoninTx.nav(40, 7, 0x03, 4), true), wire(RoninTx.navText("F CLOSE"), false))
            },
            TextVariant("G", "arrow + remaining 123 in bytes 6-8") {
                listOf(wire(RoninTx.nav(300, 7, 0x03, 1, remaining = 123), true), wire(RoninTx.navText("G REMAIN"), false))
            },
            TextVariant("H", "arrow + message frame 5B4C") { listOf(arrow(), wire(RoninTx.message("H MESSAGE"), false)) },
        )
        labJob?.cancel()
        labJob = scope.launch {
            RideHub.labBusy.value = true
            try {
                for (v in variants) {
                    RideHub.labShowing.value = "${v.id}: ${v.what}"
                    RideHub.log("VARIANT ${v.id} ${v.what}")
                    val end = System.currentTimeMillis() + secondsEach * 1000L
                    while (isActive && System.currentTimeMillis() < end) {
                        v.frames().forEach { ble.send(it) }
                        delay(500)
                    }
                }
                RideHub.log("VARIANT done")
            } finally {
                RideHub.labBusy.value = false
                RideHub.labShowing.value = null
            }
        }
    }

    /** Turn text as currently configured (Lab switch "Checksum on turn text"). */
    private fun sendNavText(text: String) = send(RoninTx.navText(text), needsChecksum = RideHub.tx.value.navTextChecksum)

    /**
     * Short-distance test: the same distance sent 17 ways (A–Q), [secondsEach] each. The ETA is the variant number in
     * minutes, so the arrival time on the cluster steps by one minute per variant.
     */
    fun labDistanceVariants(distanceM: Int, secondsEach: Int = 5) {
        val variants = DistanceProbe.variants(distanceM)
        labJob?.cancel()
        labJob = scope.launch {
            RideHub.labBusy.value = true
            try {
                for ((i, v) in variants.withIndex()) {
                    RideHub.labShowing.value = "${v.id}: ${v.what}  (ETA +${i + 1} min)"
                    RideHub.log("DISTVAR ${v.id} ${v.what} eta=${i + 1} frame=${Frame.hex(v.frame)}")
                    val end = System.currentTimeMillis() + secondsEach * 1000L
                    while (isActive && System.currentTimeMillis() < end) {
                        send(v.frame, needsChecksum = true)
                        delay(1000)
                    }
                }
            } finally {
                RideHub.labBusy.value = false
                RideHub.labShowing.value = null
                RideHub.log("DISTVAR done")
            }
        }
    }

    fun labStop() {
        labJob?.cancel()
        RideHub.labBusy.value = false
        RideHub.labShowing.value = null
        RideHub.log("LAB stopped")
    }

    // ---------- notification ----------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, "Bike link", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
    }

    private fun build(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RideService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("RoninLink")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .apply {
                if (Prefs.shareToken(this@RideService).isNotBlank()) {
                    val share = PendingIntent.getService(
                        this@RideService, 2, Intent(this@RideService, RideService::class.java).setAction(ACTION_SHARE),
                        PendingIntent.FLAG_IMMUTABLE,
                    )
                    addAction(0, if (LiveShare.status.value.on) "Stop live log" else "Start live log", share)
                }
            }
            .build()
    }

    private fun goForeground(text: String) {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, build(text), type)
    }

    private fun notifyText(text: String) {
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, build(text))
    }
}
