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
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.roninlink.protocol.ClusterSlots
import dev.roninlink.protocol.Coach
import dev.roninlink.protocol.Guidance
import dev.roninlink.protocol.RoadTracker
import dev.roninlink.protocol.TurnHints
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Keeps the bike link alive in the background and drives the cluster. */
class RideService : Service(), dev.roninlink.features.RideHost {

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
        private const val RIDE_NOTIF_ID = 3
        private const val STUCK_NOTIF_ID = 7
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

    // 0.22.7: an unexpected error in one job is logged and the ride goes on (before, it closed the whole app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        RideHub.log("ERROR in service: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
    })

    /** A loop that runs for the whole service: restarted 2 s after an unexpected error instead of stopping. */
    private fun keepRunning(name: String, block: suspend () -> Unit) = scope.launch {
        while (isActive) {
            try { block(); break } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                RideHub.log("ERROR in $name: ${e.javaClass.simpleName}: ${e.message?.take(120)} (restarting)"); delay(2_000)
            }
        }
    }
    private lateinit var ble: RoninBle
    private var statusJob: Job? = null
    private var labJob: Job? = null
    private var revJob: Job? = null
    private var revGame: RevMatch? = null
    private val smooth = SmoothScore()
    private val health = HealthAlerts()
    private val speaker by lazy { Speaker(this) }

    // ---------- features (0.18): each in its own file under features/, fed the same bike data ----------
    private val warmUp = dev.roninlink.features.WarmUpFeature()
    private val features: List<dev.roninlink.features.RideFeature> = listOf(warmUp, dev.roninlink.features.TripsFuelFeature(), dev.roninlink.features.IdleLineFeature(), dev.roninlink.features.HotEngineFeature())
    override val context: Context get() = this
    override fun say(text: String) = speaker.say(text)

    /** Settings: voices on this phone, apply a change, and a sample in the helmet. */
    fun voices(): List<Pair<String, String>> = speaker.voices()
    fun applyVoice(sample: Boolean) { speaker.applyPrefs(); if (sample) speaker.sayNow("This is how RoninLink sounds. Next turn: left in 200 metres.") }

    /** An alert: spoken in the helmet (if on), shown on the cluster and logged. */
    fun alert(spoken: String, cluster: String, log: String) {
        RideHub.log(log)
        if (Prefs.spokenAlerts(this)) speaker.say(spoken)
        flashText(cluster, seconds = 6, priority = dev.roninlink.protocol.LineArbiter.Priority.ALERT)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private var safe = false
    private var lastConnectAt = 0L

    override fun onCreate() {
        super.onCreate()
        if (CrashGuard.safeMode(this)) {
            safe = true
            createChannel()
            runCatching { goForeground("Safe mode") }
            RideHub.log("SERVICE not started: safe mode")
            stopSelf(); return
        }
        instance = this
        RideHub.init(this)
        ble = RoninBle(this) { onBikeReady() }
        ble.onStuck = { onLinkStuck() }
        // 0.22: with "Wake up when near the bike" on, stop after the quick tries; Android wakes us when the bike appears
        // 0.22.6: one rule for giving up: stop looking after Settings → "Stop looking for the bike after" (lookWatch)
        if (BikePresence.supported && BikePresence.isOn(this)) BikePresence.observe(this)
        createChannel()
        runCatching { goForeground("Starting") }.onFailure { RideHub.log("SERVICE foreground refused: ${it.javaClass.simpleName}") }
        keepRunning("navigation") { navLoop() }
        keepRunning("ride data") { gameFeed() }
        keepRunning("stall watch") { stallWatch() }
        keepRunning("look watch") { lookWatch() }
        keepRunning("buttons") { iButtonWatch() }
        Remote.loadCached(this)
        scope.launch(Dispatchers.IO) { Remote.refresh(this@RideService) }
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
        if (safe) { stopSelf(); return START_NOT_STICKY }
        // 0.22.4: every start request is answered with startForeground, and no start request can crash the app
        runCatching { goForeground("Starting") }.onFailure { RideHub.log("SERVICE foreground refused: ${it.javaClass.simpleName}") }
        runCatching { handleStart(intent) }.onFailure { RideHub.log("SERVICE start failed (${intent?.action}): ${it.javaClass.simpleName}: ${it.message}") }
        return START_STICKY
    }

    private fun handleStart(intent: Intent?) {
        when (intent?.action) {
            ACTION_SCAN -> ble.startScan()
            ACTION_CONNECT -> {
                val addr = intent.getStringExtra(EXTRA_ADDRESS) ?: Prefs.address(this)
                // 0.22.6: one connection at a time (7 Dec: 3 connects in one second after Android's double wake-up)
                val l = RideHub.link.value
                val now = System.currentTimeMillis()
                if (l == Link.READY || l == Link.CONNECTED || (l == Link.CONNECTING && now - lastConnectAt < 15_000)) {
                    RideHub.log("CONNECT ignored: already ${l.name.lowercase()}")
                } else if (addr != null) { lastConnectAt = now; ble.connect(addr) }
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

    /** 0.25.2: three freeze resets did not help; only an ignition off/on resets the bike's Bluetooth now. */
    private fun onLinkStuck() {
        speaker.say("Bike link stuck. Switch the ignition off and on.")
        runCatching {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("maint", "Maintenance", NotificationManager.IMPORTANCE_DEFAULT))
            val n = NotificationCompat.Builder(this, "maint")
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("Bike link stuck")
                .setContentText("The bike's Bluetooth froze. Switch the ignition off and on; the app reconnects by itself.")
                .setAutoCancel(true)
                .build()
            nm.notify(STUCK_NOTIF_ID, n)
        }.onFailure { RideHub.log("FREEZE notice failed: ${it.javaClass.simpleName}") }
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
        var readyAt = 0L
        while (true) {
            delay(2_000)
            val t = RideHub.telemetry.value
            val now = System.currentTimeMillis()
            if (RideHub.link.value != Link.READY) { readyAt = 0L; continue }
            if (readyAt == 0L) readyAt = now          // 0.22.3: 5 Dec 19:24 an old session's speed time ("20956 s") forced a reconnect
            val framesFlowing = now - t.lastFrameAt < 3_000
            // frozen: the bike repeats one identical frame (any type, including speed) instead of its normal mix
            val repeating = ble.repeatStartAt > 0 && now - ble.repeatStartAt > 8_000 && framesFlowing
            val noSpeed = t.lastSpeedFrameAt != 0L && framesFlowing && now - maxOf(t.lastSpeedFrameAt, readyAt) > 12_000
            if (repeating || noSpeed) {
                // 0.25.2: what the bike repeats and what happened just before, to find the trigger (9 Dec: refuel + move off, i-button STATUS)
                val f = ble.repeatedFrame
                val kind = if (f != null && f.size > 1) "%02X %02X".format(f[0].toInt() and 0xFF, f[1].toInt() and 0xFF) else "?"
                RideHub.log("FREEZE frame $kind repeated; last write ${ble.lastWriteKind} ${(now - ble.lastWriteAt) / 1000} s ago; " +
                    "speed ${t.speedKmh ?: "?"} rpm ${t.rpm ?: "?"} switch ${t.switchCode}; menu ${if (menuJob?.isActive == true) "open" else "closed"}; " +
                    "nav ${if (RideHub.nav.value != null) "on" else "off"}; last pick ${lastPickKey ?: "-"}")
                ble.recoverFreeze(
                    if (repeating) "bike stream frozen (same frame repeated for ${(now - ble.repeatStartAt) / 1000} s)"
                    else "bike stream frozen (no speed data for ${(now - t.lastSpeedFrameAt) / 1000} s)",
                )
                RideHub.telemetry.value = t.copy(lastSpeedFrameAt = 0L)
            }
        }
    }

    /**
     * 0.22.6 (rider 7 Dec 2026: "if the bike is not found for 3 min the app should stop looking, I may have finished
     * the ride"): looking without finding the bike for Settings → "Stop looking for the bike after" ends the service.
     * With "Wake up near the bike" on, Android starts it again when the bike appears.
     */
    private suspend fun lookWatch() {
        var since = 0L
        while (true) {
            delay(5_000)
            val l = RideHub.link.value
            if (l == Link.READY || l == Link.IDLE || l == Link.SCANNING) { since = 0L; continue }
            val now = System.currentTimeMillis()
            if (since == 0L) since = now
            val min = Prefs.stopLookingMin(this)
            if (min <= 0 || now - since < min * 60_000L) continue
            RideHub.log("LOOKING stopped: no bike for $min min" + if (BikePresence.isOn(this)) " (Android wakes the app when it appears)" else "")
            stoppedNotice(min)
            ble.disconnect("no bike for $min min")
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            return
        }
    }

    private fun stoppedNotice(min: Int) = runCatching {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("events", "Bike events", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(this, 6, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(6, NotificationCompat.Builder(this, "events").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Stopped looking for the bike").setContentText("Not found for $min min · Tap to connect")
            .setContentIntent(open).setAutoCancel(true).build())
    }

    private suspend fun gameFeed() {
        var lastAt = 0L
        var lastLink = RideHub.link.value
        combine(RideHub.telemetry, RideHub.link) { t, l -> t to l }.collect { (t, l) ->
            if (lastLink == Link.READY && l != Link.READY) { endRide("link lost"); features.forEach { it.onLinkLost(this) } }
            lastLink = l
            if (l != Link.READY || t.lastSpeedFrameAt == 0L || t.lastSpeedFrameAt == lastAt) return@collect
            lastAt = t.lastSpeedFrameAt
            val sample = Sample(
                t.lastSpeedFrameAt, t.speedKmh ?: 0, t.rpm ?: 0, t.throttleRaw ?: 0, t.gear, t.odometerKm, t.fuelCounter,
                t.rainMode, t.baroHpa, t.dteKm, t.tripBKm,
            )
            if ((t.speedKmh ?: 0) > 0) RideHub.lastMovingAt = t.lastSpeedFrameAt
            for (k in health.check(t, t.lastSpeedFrameAt)) alert(k.spoken, k.cluster, "HEALTH ${k.name}")
            smooth.feed(sample)?.let { saveRide(it) }
            RideHub.smoothLive.value = smooth.liveScore()
            RideHub.fuelLive.value = smooth.liveFuel()
            stopStats(t)
            for (f in features) runCatching { f.onSample(this, t, sample) }.onFailure { RideHub.log("FEATURE ${f.javaClass.simpleName} failed: ${it.javaClass.simpleName}") }
            revGame?.let { g -> RideHub.rev.value = g.feed(sample, t.engineC) }
            if (Prefs.coach(this) && RideHub.nav.value == null) {
                RideHub.coachKind.value = coach.feed(sample)
                RideHub.coachScore.value = coach.score()
            }
        }
    }

    private fun endRide(why: String) {
        smooth.finish()?.let { saveRide(it); RideHub.log("RIDE ended ($why)") }
        if (coach.meters > 500) RideHub.log("COACH ride: sweet spot ${coach.score()}%% of %.1f km, best streak %.1f km".format(coach.meters / 1000, coach.bestStreakMeters / 1000))
        coach = Coach(RideHub.config.value.coach); coachRideStart = 0L
        RideHub.coachKind.value = null; RideHub.coachScore.value = null
        RideHub.smoothLive.value = null
        RideHub.fuelLive.value = null
    }

    // ---------- stats at a stop (rider 2 Dec 2026: ride mileage + range at a signal or with the engine killed) ----------

    private var stoppedSince = 0L
    private var stopShown = false

    private fun stopStats(t: dev.roninlink.protocol.Telemetry) {
        val now = System.currentTimeMillis()
        if ((t.speedKmh ?: 0) > 0) { stoppedSince = 0L; stopShown = false; return }
        if (stoppedSince == 0L) stoppedSince = now
        val wait = if ((t.rpm ?: 0) == 0) 1_000L else RideHub.config.value.stopStatsAfterMs
        if (stopShown || wait <= 0 || now - stoppedSince < wait || !smooth.active) return
        val n = RideHub.nav.value
        if (n != null && n.maneuver.side != dev.roninlink.protocol.Side.NONE && (n.distanceM ?: 0) <= 300) return
        if (callerJob?.isActive == true || menuJob?.isActive == true) return
        stopShown = true
        val f = RideHub.fuelLive.value
        val range = rangeKm()
        // one name per number (3 Dec: RANGE showed the app's 255 here and the bike's 137 elsewhere)
        val lines = listOfNotNull(
            f?.rideKmPerL?.let { "RIDE %.0fKM/L".format(it) },
            f?.km?.takeIf { it >= 0.1 }?.let { "RIDE %.1fKM".format(it) },
            range?.let { "RANGE %.0fKM".format(it) },     // the app's range; the bike shows its own DTE itself (rider 3 Dec)
        )
        if (lines.isEmpty()) return
        RideHub.log("STOP stats ${lines.joinToString(" | ")}")
        scope.launch { for (l in lines) { flashText(l, 3); delay(3_000) } }
    }

    /** The app's own range (fill-ups + gauge bars + recent km/l, self-calibrating), not the bike's DTE. */
    private fun rangeKm(): Double? = runCatching { FuelModel.range(this)?.km }.getOrNull()

    private fun notifyRide(r: RideSummary) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("rides", "Ride summary", NotificationManager.IMPORTANCE_DEFAULT))
        val parts = listOfNotNull(
            "%.1f km".format(r.distanceKm), "${r.minutes} min",
            r.kmPerL?.let { "%.1f km/l".format(it) },
            r.kmPerL?.let { "₹%.0f".format(r.fuelMl / 1000 * Prefs.petrolPrice(this)) },
            "score ${r.score}",
        )
        val n = NotificationCompat.Builder(this, "rides")
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Ride done")
            .setContentText(parts.joinToString(" · "))
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(RIDE_NOTIF_ID, n) }
    }

    private fun saveRide(r: RideSummary) {
        if (r.distanceKm < 0.5) { RideHub.log("RIDE too short to score (${r.distanceKm} km)"); return }
        val best = RideHub.rides.value.maxOfOrNull { it.score } ?: -1
        Rides.save(this, r)
        RideHub.rides.value = RideHub.rides.value + r
        notifyRide(r)
        scope.launch { delay(2_000); refuelCheck("ride end") }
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
        if (safe) { super.onDestroy(); return }
        endRide("app stopped")
        instance = null
        scope.cancel()
        ble.disconnect()
        super.onDestroy()
    }

    // ---------- what the stock app does on connect ----------

    private fun onBikeReady() {
        RideHub.log("READY")
        scrolledRoad = null
        runCatching { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(STUCK_NOTIF_ID) }
        // 0.25.2 (9 Dec: the cluster kept its own 4 PM although the time went out 2 s after connect): send it again
        // once the cluster has settled
        clockBurst("connect", listOf(4_000L, 4_000L, 7_000L))
        connectNotice()
        Prefs.setLastConnectedAt(this, System.currentTimeMillis())
        scope.launch { chainCheck() }
        scope.launch { delay(20_000); refuelCheck("connect") }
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
            Prefs.brightness(this@RideService).takeIf { it in 1..10 }?.let { send(RoninTx.brightness(it)); RideHub.log("BRIGHTNESS $it applied at connect") }
            // The bike's Bluetooth freezes 9-10 s after the phone's last write (13 of 13 cases, 1 Dec 2026), so never
            // let 3 s pass without one. The status frame doubles as the keep-alive and keeps the clock right.
            var lastStatus = 0L
            var sentMinute = 0L
            while (isActive) {
                val now = System.currentTimeMillis()
                // 0.25.2: also at the start of every minute, while navigating too (nav writes kept the link alive, so the
                // time went out only once a minute at a random second, 9 Dec)
                val minute = now / 60_000
                if (now - ble.lastWriteAt >= KEEPALIVE_MS || now - lastStatus >= statusIntervalMs() || minute != sentMinute) {
                    sendStatus(); lastStatus = now; sentMinute = minute
                }
                delay(1_000)
            }
        }
    }

    private var clockJob: Job? = null

    /** Send the time a few times after [delays] (cumulative), e.g. once the cluster has started (0.25.2). */
    private fun clockBurst(why: String, delays: List<Long>) {
        clockJob?.cancel()
        clockJob = scope.launch {
            for (d in delays) { delay(d); if (RideHub.link.value == Link.READY) sendStatus() }
            RideHub.log("CLOCK sent ${delays.size}x after $why")
        }
    }

    fun sendStatus(force24h: Boolean? = null) {
        val use24 = force24h ?: Prefs.use24h(this, DateFormat.is24HourFormat(this))
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val phoneBatt = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 } ?: 100
        val t = RideHub.telemetry.value
        var battLevel = when (Prefs.batterySource(this)) {
            ClusterSlots.BatterySource.PHONE -> when {
                phoneBatt <= 20 -> 0; phoneBatt <= 40 -> 1; phoneBatt <= 60 -> 2; phoneBatt <= 80 -> 3; else -> 4
            }
            ClusterSlots.BatterySource.BIKE -> ClusterSlots.bikeBatteryLevel(t.batteryV)
            ClusterSlots.BatterySource.EMPTY -> 0
            ClusterSlots.BatterySource.HIDE -> ClusterSlots.HIDE_ICONS_VALUE
        }
        var signal = when (Prefs.signalSource(this)) {
            ClusterSlots.SignalSource.PHONE -> phoneSignalBars()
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
        // engine warm-up on the battery icon until warm (rider 4 Dec 2026: "cue of engine ready")
        if (Prefs.warmIconCue(this)) ClusterSlots.warmCue(System.currentTimeMillis(), warmUp.warm.active, t.engineC, warmUp.warm.warmAtMs())?.let { battLevel = it; signal = it }
        // navigation: the icons become turn hints (empty unless a turn is coming)
        // 0.22.6: while warming, turn hints use the icons only near a turn; far from it the warm-up blink stays
        val warmCueOn = Prefs.warmIconCue(this) && ClusterSlots.warmCue(System.currentTimeMillis(), warmUp.warm.active, t.engineC, warmUp.warm.warmAtMs()) != null
        val farFromTurn = RideHub.nav.value?.distanceM?.let { it > RideHub.config.value.hintWindowM } ?: false
        hints?.let { (sg, bt) -> if (!(warmCueOn && farFromTurn)) { signal = sg; battLevel = bt } }
        val icons = RideHub.iconOverride.value
        send(
            RoninTx.status(
                use24h = use24,
                signalBars = icons?.first ?: signal,
                batteryRaw = icons?.second ?: battLevel,
                voiceAssist = RideHub.voiceFlag.value,
                flags16 = RideHub.iFlag.value,
                extra = extra,
            ),
        )
    }

    /** Current turn hints (signal, battery), null = not navigating or switched off. */
    @Volatile private var hints: Pair<Int, Int>? = null
    private var signalLogged = false

    /** The phone's mobile signal, 0–4 bars (4 if Android does not tell us). */
    private fun phoneSignalBars(): Int = runCatching {
        if (Build.VERSION.SDK_INT < 28) return 4
        val tm = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        // 0.22.3: the strongest of the phone's cells (5 Dec: level said 0 while the phone showed full 4G); 0 = full
        // bars, the rider wants no empty "no signal" icon
        val ss = tm.signalStrength
        val best = (if (Build.VERSION.SDK_INT >= 29) ss?.cellSignalStrengths?.maxOfOrNull { it.level } else null) ?: ss?.level
        best?.coerceIn(0, 4)?.takeIf { it > 0 } ?: 4
    }.getOrElse {
        if (!signalLogged) { signalLogged = true; RideHub.log("SIGNAL not readable (${it.javaClass.simpleName}), showing 4 bars") }
        4
    }

    /** Status updates every 10 s when a display shows live data, otherwise every minute. */
    private fun statusIntervalMs(): Long {
        val live = setOf(ClusterSlots.Source.SMOOTH, ClusterSlots.Source.ENGINE_C, ClusterSlots.Source.FUEL, ClusterSlots.Source.BIKE_VOLTS)
        val dynamic = RideHub.probing.value ||
            (Prefs.missedByte(this) >= 2 && Prefs.slotMissed(this) in live) ||
            (Prefs.msgByte(this) >= 2 && Prefs.slotMsg(this) in live) ||
            Prefs.batterySource(this) == ClusterSlots.BatterySource.BIKE
        // warm-up blink on the battery icon: one status write every 2 s, only while it shows (0.22.3)
        if (Prefs.warmIconCue(this) && ClusterSlots.warmCue(System.currentTimeMillis(), warmUp.warm.active, RideHub.telemetry.value.engineC, warmUp.warm.warmAtMs()) != null) return 2_000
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
        ble.send(RideHub.tx.value.encode(plain, needsChecksum)).also { ok ->
            if (ok) RideHub.mirror.value = RideHub.mirror.value.onSent(plain, System.currentTimeMillis())
        }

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
        ringing = true
        pulse(3, "call")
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
    private val lineQueue = dev.roninlink.protocol.LineQueue()

    /** Nothing uses the text line now: no menu, caller, message, navigation text or turn close by (0.22.6). */
    override fun lineFree(): Boolean {
        if (RideHub.link.value != Link.READY) return false
        // 0.24.0: pagesJob too (a Dash page slipped in between the menu and the STATUS answer, 8 Dec 11:08:24)
        if (menuJob?.isActive == true || flashJob?.isActive == true || callerJob?.isActive == true || lineJob?.isActive == true || pagesJob?.isActive == true) return false
        val n = RideHub.nav.value
        if (n != null && Prefs.streetText(this)) return false     // navigation owns the line (road names); see roadNameOnly
        return !(n != null && n.maneuver.side != dev.roninlink.protocol.Side.NONE && (n.distanceM ?: 0) <= 300)
    }

    override fun roadNameOnly(): Boolean {
        if (RideHub.link.value != Link.READY || lineJob?.isActive != true) return false
        if (menuJob?.isActive == true || flashJob?.isActive == true || callerJob?.isActive == true || pagesJob?.isActive == true) return false
        val d = RideHub.nav.value?.distanceM ?: return false
        return d > maxOf(400, RideHub.config.value.switchDistanceM)
    }

    override fun takeQueued(now: Long) = lineQueue.take(now)
    override val warmingUp: Boolean get() = warmUp.warm.active && warmUp.warm.stage != dev.roninlink.protocol.WarmUp.Stage.WARM
    override fun dashEnabled(): Boolean = dashOn()

    private var flashPrio: dev.roninlink.protocol.LineArbiter.Priority? = null

    /**
     * Show [text] on the message line for [seconds], scrolling if it is longer than the line. [priority] decides
     * whether it may cover what is showing ([dev.roninlink.protocol.LineArbiter]): the menu wins over info, nothing
     * below an alert covers a turn under 300 m, and while a caller shows only alerts and the menu use the line.
     */
    override fun flashText(text: String, seconds: Int, priority: dev.roninlink.protocol.LineArbiter.Priority) {
        if (RideHub.link.value != Link.READY) return
        val current = when {
            menuJob?.isActive == true -> dev.roninlink.protocol.LineArbiter.Priority.MENU
            flashJob?.isActive == true -> flashPrio
            else -> null
        }
        val n = RideHub.nav.value
        val nearTurn = n != null && n.maneuver.side != dev.roninlink.protocol.Side.NONE && (n.distanceM ?: 0) <= 300
        if (!dev.roninlink.protocol.LineArbiter.canShow(priority, current, nearTurn, callerJob?.isActive == true)) {
            // 0.22.6: warm-up stages and alerts wait for a free line instead of being dropped
            val keep = priority == dev.roninlink.protocol.LineArbiter.Priority.GUIDE || priority == dev.roninlink.protocol.LineArbiter.Priority.ALERT
            if (keep) lineQueue.add(text, seconds, priority, System.currentTimeMillis())
            if (RideHub.verbose.value || keep) RideHub.log("LINE ${if (keep) "waits" else "skipped"} $priority \"$text\" (showing ${current ?: "turn/caller"})")
            return
        }
        flashJob?.cancel()
        stopLine()      // 0.24.0: the road name pauses while a message covers it (it came back between the steps before)
        flashPrio = priority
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
        RideHub.track.value = title
        if (!Prefs.songOnCluster(this)) return
        val n = RideHub.nav.value
        if (n != null && (n.distanceM ?: 0) < 300) return       // never cover the arrow close to a turn
        val text = RoninTx.englishOnly(title).ifBlank { return }
        RideHub.log("SONG $text")
        flashText(text, seconds = 10, priority = dev.roninlink.protocol.LineArbiter.Priority.SONG)
    }

    fun callEnded() {
        if (callerJob?.isActive == true) RideHub.log("CALLER ended")
        callerJob?.cancel()
        ringing = false
    }

    /** An incoming call is showing (from its notification until it goes away). */
    @Volatile private var ringing = false

    // ---------- navigation ----------

    private val roads = RoadTracker()
    private var lastNavFrame: ByteArray? = null
    private var lastNavSentAt = 0L
    private var wasNavigating = false

    private suspend fun navLoop() {
        while (true) {
            delay(500)
            if (RideHub.link.value != Link.READY || RideHub.labBusy.value) continue
            val n = RideHub.nav.value
            val cfg = RideHub.config.value
            if (n == null) {
                if (wasNavigating) {
                    wasNavigating = false; roads.update(null); stopLine()
                    if (hints != null) { hints = null; sendStatus() }
                }
                coachTick()
                continue
            }
            wasNavigating = true
            if (ble.pending() > 4) continue              // do not pile up behind a slow link
            roads.update(n, System.currentTimeMillis())
            // Arrow frame on change and every 2 s. 4 acknowledged writes/s made the bike pause its speed data for
            // 7-12 s (1 Dec 2026), so text and icons below stay at about one write a second.
            val frame = RoninTx.nav(n.wireDistance(cfg.shortDistanceMode), n.etaMin ?: 0, TurnCodes.of(n.maneuver), n.stage(), n.remainingM ?: 0)
            val now = System.currentTimeMillis()
            if (!frame.contentEquals(lastNavFrame) || now - lastNavSentAt >= 2_000) {
                send(frame, needsChecksum = true); lastNavFrame = frame; lastNavSentAt = now
            }
            // side icons: empty unless a turn is coming, then that side counts down and blinks
            val h = if (Prefs.sideHints(this)) TurnHints.icons(n, now, cfg.hintWindowM) else null
            if (h != hints) { hints = h; sendStatus() }
            // turn now: one brightness pulse per turn (0.20)
            val stepKey = "${n.maneuver}|${n.street}"
            val atTurn = n.distanceM?.let { it <= 50 } ?: (roads.stepAgeMs(now) <= dev.roninlink.protocol.NOW_MAX_MS)
            if (n.maneuver.side != dev.roninlink.protocol.Side.NONE && atTurn && stepKey != pulsedStep) {
                pulsedStep = stepKey; pulse(2, "turn now")
            }
            // text line: the road you are on, then the road you turn onto
            if (Prefs.streetText(this)) {
                showLine(Guidance.line(Prefs.textMode(this), roads.current, n, RideHub.telemetry.value.speedKmh, cfg, now, roads.stepAgeMs(now)))
            } else stopLine()
        }
    }

    // ---------- text line during navigation ----------

    private var lineJob: Job? = null
    private var lineNow: Guidance.Line? = null
    /** Road name that already scrolled once (0.24.0); reset at connect. */
    private var scrolledRoad: String? = null

    /** Keep [l] on the message line: long text scrolls slowly, short text is resent every few seconds. */
    private fun showLine(l: Guidance.Line?) {
        val busy = callerJob?.isActive == true || flashJob?.isActive == true || menuJob?.isActive == true || pagesJob?.isActive == true
        if (busy) { if (lineJob != null) { lineJob?.cancel(); lineJob = null; lineNow = null }; return }
        if (l == null) { stopLine(); return }
        if (l == lineNow && lineJob?.isActive == true) return
        lineJob?.cancel()
        lineNow = l
        RideHub.log("LINE ${if (l.scroll) "scroll" else "hold"} ${l.text}")
        val cfg = RideHub.config.value
        lineJob = scope.launch {
            if (!l.scroll) {
                while (isActive) { send(RoninTx.message(l.text)); delay(cfg.textRefreshMs) }
            } else {
                // 0.24.0: a long road name scrolls once, then holds its short form (8 Dec: HAL OLD AIRPORT RD scrolled
                // for 11 minutes). It scrolls again only for a new road, not when it comes back after a flash or the menu.
                if (scrolledRoad != l.text) {
                    scrolledRoad = l.text
                    val steps = RoninTx.marquee(l.text, MESSAGE_WIDTH)
                    steps.forEachIndexed { i, w ->
                        send(RoninTx.message(w))
                        delay(if (i == 0) cfg.scrollPauseMs else if (i == steps.lastIndex) 1000L else cfg.scrollStepMs)
                    }
                }
                val short = dev.roninlink.protocol.StreetText.short(l.text)
                while (isActive) { send(RoninTx.message(short)); delay(cfg.textRefreshMs) }
            }
        }
    }

    private fun stopLine() { lineJob?.cancel(); lineJob = null; lineNow = null }

    // ---------- coach mode (no navigation) ----------

    private var coach = Coach()
    private var coachSentKind: Coach.Kind? = null
    private var coachSentAt = 0L
    private var coachLastKmplAt = 0L
    private var coachRideStart = 0L
    private var coachBreakAt = 0L

    /** Without navigation, the arrow area shows the coach's hint while riding (switch on the Ride tab). */
    private fun coachTick() {
        val kind = RideHub.coachKind.value
        val now = System.currentTimeMillis()
        val riding = now - RideHub.lastMovingAt < 30_000
        if (!Prefs.coach(this) || kind == null || !riding) {
            if (coachSentKind != null) { coachSentKind = null; RideHub.log("COACH idle") }
            return
        }
        if (coachRideStart == 0L) coachRideStart = now
        // a break after 2 hours of riding, then every hour
        val showBreak = now - coachRideStart > 2 * 3600_000L && now - coachBreakAt > 3600_000L
        if (showBreak) { coachBreakAt = now; flashText("TAKE A BREAK", 8, dev.roninlink.protocol.LineArbiter.Priority.GUIDE); RideHub.log("COACH break reminder") }
        val code = if (now - coachBreakAt < 8_000) Prefs.icon(this, "COACH_BREAK") ?: 0x4E
            else Prefs.icon(this, "COACH_${kind.name}") ?: kind.code
        if (kind != coachSentKind || now - coachSentAt >= 2_000) {
            send(RoninTx.nav(0, 0, code, 5), needsChecksum = true)
            if (kind != coachSentKind) RideHub.log("COACH ${kind.label}")
            coachSentKind = kind; coachSentAt = now
        }
        // live mileage on the text line every 3 minutes
        if (now - coachLastKmplAt > 180_000) {
            coachLastKmplAt = now
            RideHub.fuelLive.value?.rideKmPerL?.let { flashText("%.0f KM/L".format(it), 5, dev.roninlink.protocol.LineArbiter.Priority.COACH) }
        }
    }

    // ---------- i-button ----------

    private var menuJob: Job? = null
    private var menuIndex = 0
    private var menuPrev = -1                // item shown before the current one (-1: none yet)
    private var menuIndexAt = 0L
    private var menuNow: List<MenuItem> = emptyList()
    private var menuTitle = ""
    /** MODE pressed in the menu: -1 = back one item (default), +1 = next item. */
    @Volatile private var menuStep = 0
    private var iconShown = false
    private var learnCache: dev.roninlink.protocol.MenuLearn? = null
    private var learnSrc: String? = "\u0000"
    /** Reloaded when the saved data changes ("Forget learned order" on the Ride tab). */
    private val learn: dev.roninlink.protocol.MenuLearn
        get() {
            val s = Prefs.menuLearn(this)
            if (s != learnSrc || learnCache == null) { learnCache = dev.roninlink.protocol.MenuLearn.decode(s); learnSrc = s }
            return learnCache!!
        }
    private var lastLongAt = 0L

    /** A menu line: picking it runs [run], or opens [sub] (CALL with several favourites, NAV with several places). */
    private class MenuItem(val label: String, val sub: List<MenuItem>? = null, val key: String = label, val spoken: String = label.lowercase(), val run: (() -> Unit)? = null)

    /** The bike reports a long press as 5A10[11] = 4 and holds it until the phone answers (status [16] 0x20, 0x50). */
    private suspend fun iButtonWatch() {
        var last = 0
        var lastRain: Boolean? = null
        var pressAt = 0L
        var settleUntil = 0L
        var holdAt = 0L
        val ticker = scope.launch { while (isActive) { delay(250); onModeEvents(modeGestures.tick(System.currentTimeMillis())) } }
        try { RideHub.telemetry.collect { t ->
            val now = System.currentTimeMillis()
            // 0.22.3: the first readings after a connect may still be the old session's (5 Dec 19:24: Rain from 13:29,
            // then the bike's Urban counted as a MODE press). Take 3 s of readings as the starting point, not as presses.
            if (RideHub.link.value != Link.READY) { settleUntil = 0L; return@collect }
            if (settleUntil == 0L) settleUntil = now + 3_000
            if (now < settleUntil) { last = t.switchCode; lastRain = t.rainMode ?: lastRain; modeGestures.reset(t.rainMode); return@collect }
            // 0.25.2: ignition off and on while still connected restarts the cluster with its own clock (9 Dec 11:14)
            if (last == 128 && t.switchCode != 128) clockBurst("ignition on again", listOf(3_000L, 3_000L, 6_000L))
            if (t.switchCode == 4 && last != 4) { holdAt = now; cue(android.media.ToneGenerator.TONE_PROP_BEEP, 150); onIButtonLong(simulated = false) }
            if (t.switchCode != 4 && last == 4) {
                cue(android.media.ToneGenerator.TONE_PROP_ACK, 200)     // bike ready for the next press
                if (holdAt > 0) RideHub.log("IBUTTON hold %.1f s (answer %s)".format((now - holdAt) / 1000.0, RideHub.config.value.iAnswer))
            }
            if (t.switchCode == 3 && last != 3) { pressAt = now; RideHub.log("MODE button pressed (speed ${t.speedKmh ?: 0})") }
            if (t.switchCode != 3 && last == 3) RideHub.log("MODE button released after ${now - pressAt} ms")
            if (t.rainMode != null && lastRain != null && t.rainMode != lastRain) RideHub.log("RIDE MODE now ${if (t.rainMode == true) "Rain" else "Urban"}")
            if (t.rainMode != null) lastRain = t.rainMode
            last = t.switchCode
            RideHub.config.value.let { c -> modeGestures.idleMs = c.modeIdleMs; modeGestures.longMs = c.modeLongMs }
            onModeEvents(modeGestures.onSample(now, t.switchCode, t.rainMode))
        } } finally { ticker.cancel() }     // 0.22.7: no second ticker after a restart
    }

    // ---------- press cues (rider 3 Dec: "I am doing guess work") ----------

    /**
     * Beeps through the phone's media audio (the helmet intercom when connected):
     *  i-button: one beep = long press registered (let go), "ack" = the bike is ready for the next press.
     *  MODE: short pip = press seen, double beep = long hold registered (let go).
     */

    private fun cue(tone: Int, ms: Int) {
        if (!Prefs.buttonCues(this)) return
        // 0.19: the short ToneGenerator beeps were not heard in the helmet (3 Dec). Words or a longer beep on the
        // voice's audio path, with a short silence first so the headset wakes up.
        val voice = Prefs.cueStyle(this) == "voice"
        when (tone) {
            android.media.ToneGenerator.TONE_PROP_BEEP -> if (ms >= 150) { if (voice) speaker.sayNow("ok") else speaker.beep() }
            android.media.ToneGenerator.TONE_PROP_ACK -> if (!(Prefs.spokenMenu(this) && menuJob?.isActive == true)) { if (voice) speaker.say("ready") else speaker.beep(900, 180) }
            android.media.ToneGenerator.TONE_PROP_BEEP2 -> if (voice) speaker.sayNow("back") else speaker.beep(1200, 160, count = 2)
        }
    }

    // ---------- MODE button (rider's picks M1 M2 M3 M5, 3 Dec 2026) ----------

    private val modeGestures = dev.roninlink.protocol.ModeGestures()
    /** Ride mode when the menu opened: told to the rider if MODE presses in the menu leave it changed. */
    private var menuStartRain: Boolean? = null
    private var infoIndex = 0
    private var modeUsedByMenu = false

    private fun onModeEvents(events: List<dev.roninlink.protocol.ModeGestures.Event>) {
        for (e in events) {
            if (e !is dev.roninlink.protocol.ModeGestures.Event.Press) RideHub.log("MODE gesture $e")
            if (e is dev.roninlink.protocol.ModeGestures.Event.Press) cue(android.media.ToneGenerator.TONE_PROP_BEEP, 80)
            if (e is dev.roninlink.protocol.ModeGestures.Event.Long) cue(android.media.ToneGenerator.TONE_PROP_BEEP2, 300)
            if (e is dev.roninlink.protocol.ModeGestures.Event.Press && cancelPendingCall()) { modeUsedByMenu = true; continue }
            if (!Prefs.modeGestures(this)) continue
            // the kill switch sits next to MODE (3 Dec stall): while moving, MODE does nothing in the app
            if (Prefs.modeOnlyStopped(this) && (RideHub.telemetry.value.speedKmh ?: 0) > 0) {
                if (e !is dev.roninlink.protocol.ModeGestures.Event.Press) RideHub.log("MODE ignored while moving")
                continue
            }
            val inMenu = menuJob?.isActive == true
            // a gesture that started in the menu only moves the menu (or goes back on a long hold)
            val used = modeUsedByMenu
            if (e !is dev.roninlink.protocol.ModeGestures.Event.Press && e !is dev.roninlink.protocol.ModeGestures.Event.Long) {
                modeUsedByMenu = false
                if (used) continue
            }
            when (e) {
                // M2: in the menu each press shows the next item at once
                is dev.roninlink.protocol.ModeGestures.Event.Press -> if (inMenu) { menuStep = if (Prefs.modeMenuBack(this)) -1 else 1; modeUsedByMenu = true }
                // M5: long hold = back / cancel
                is dev.roninlink.protocol.ModeGestures.Event.Long -> {
                    RideHub.log("MODE long hold ${e.heldMs} ms: back (mode ${if (e.modeChanged) "changed" else "unchanged"})")
                    modeUsedByMenu = false
                    modeBack()
                }
                // M1: double press = the rider's shortcut (two switches = ride mode as before)
                is dev.roninlink.protocol.ModeGestures.Event.Double -> if (!inMenu) {
                    val a = Prefs.modeDouble(this)
                    if (a == IAction.MENU) openMenu(topMenu(), "MENU") else runAction(a)
                }
                // M3: parked single press = next info line
                is dev.roninlink.protocol.ModeGestures.Event.Single -> {
                    val speed = RideHub.telemetry.value.speedKmh ?: 0
                    if (!inMenu && speed == 0) showInfo()
                }
                is dev.roninlink.protocol.ModeGestures.Event.Many -> Unit
            }
        }
    }

    /** Long hold: close a submenu to the top menu, else close the menu, else clear the text line and stop speech. */
    private fun modeBack() {
        if (menuJob?.isActive == true) {
            val inSub = menuTitle != "MENU"
            menuJob?.cancel(); RideHub.menuShowing.value = null
            if (inSub) openMenu(topMenu(), "MENU") else { RideHub.log("MENU closed by MODE hold"); flashText("MENU CLOSED", 2) }
            return
        }
        flashJob?.cancel(); speaker.stop()
        RideHub.log("MODE hold: text line cleared")
    }

    /** Parked info line (M3): range/fuel, trip, engine, battery, ETA; each press shows the next. */
    private fun showInfo() {
        val t = RideHub.telemetry.value
        val items = buildList {
            add(rangeKm()?.let { "RANGE %.0fKM".format(it) } ?: t.fuelRaw?.let { "FUEL $it BARS" } ?: "FUEL ?")
            RideHub.fuelLive.value?.let { f -> if (f.km >= 0.1) add("RIDE %.1fKM".format(f.km)); f.rideKmPerL?.let { add("RIDE %.0fKM/L".format(it)) } }
            Trips.ride.value?.let { add("LONG %.0fKM".format(it.km)) }
            Trips.fuel.value?.let { add("FILL %.0fKM".format(it.km)) }
            t.tripAKm?.let { add("TRIP A %.1f".format(it)) }
            add(t.engineC?.let { c -> warmUp.warm.stage?.takeIf { warmUp.warm.active }?.let { "ENG ${c}C ${it.name.take(4)}" } ?: "ENGINE ${c}C" } ?: "ENGINE ?")
            add(t.batteryV?.let { "BATT %.1fV".format(it) } ?: "BATT ?")
            RideHub.nav.value?.etaMin?.let { m ->
                val at = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MINUTE, m) }
                add("ETA " + java.text.SimpleDateFormat("h:mm", java.util.Locale.US).format(at.time))
            }
        }
        val text = items[infoIndex % items.size]; infoIndex++
        RideHub.log("MODE info $text")
        flashText(text, 6)
    }

    /** Test bench: open the i-button menu as after two long presses. */
    fun benchOpenMenu() {
        RideHub.log("TEST menu opened from the bench")
        openMenu(topMenu(), "MENU", waitRelease = false)
    }

    /** Long press (or the Lab button): answer the bike like TVS Connect, then do the chosen action or menu pick. */
    private var answerJob: Job? = null

    private fun answerIButton() {
        answerJob?.cancel()
        val steps = dev.roninlink.protocol.IButtonAnswer.steps(RideHub.config.value.iAnswer)
        answerJob = scope.launch {
            var t0 = 0L
            for ((at, flag) in steps) { delay(at - t0); t0 = at; RideHub.iFlag.value = flag; sendStatus() }
        }
    }

    fun onIButtonLong(simulated: Boolean, action: IAction? = null) {
        val now = System.currentTimeMillis()
        RideHub.log("IBUTTON long press${if (simulated) " (simulated)" else ""}")
        // 0.22.6: the answer to the bike follows remote config "iAnswer" (A/B/C, see IButtonAnswer)
        if (!simulated) answerIButton()
        // 0.22.3 (rider 5 Dec: "i-button not responding on time"): the bike's own listening screen covers the text
        // line for 5-6 s, so show at once that the press arrived with one brightness pulse (clearly visible, 4 Dec)
        if (!simulated) pulse(1, "i-button press seen")
        when {
            menuJob?.isActive == true -> {
                // grace for a press that arrives just after the item changed, at most a third of the item time
                // (3 Dec: 2 s grace with 3 s items picked MOON while YAMSHIKA showed)
                val grace = minOf(RideHub.config.value.menuPickGraceMs, RideHub.config.value.menuItemMs / 3)
                val late = now - menuIndexAt < grace && menuPrev >= 0
                val pick = menuNow.getOrNull(if (late) menuPrev else menuIndex)
                if (late) RideHub.log("MENU press came ${now - menuIndexAt} ms after the change: picking the item before")
                menuJob?.cancel(); RideHub.menuShowing.value = null
                if (pick != null) {
                    RideHub.log("MENU picked ${pick.label}")
                    if (pick.sub == null) { lastPickKey = pick.key; lastPickAt = now }
                    // a pick in the late-press window may be the wrong item: do not learn from it (0.21)
                    if (Prefs.menuLearning(this) && !late && pick.key != dev.roninlink.protocol.MenuPlan.MORE) {
                        learn.record(pick.key, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
                        Prefs.setMenuLearn(this, learn.encode())
                    }
                    if (pick.sub != null) openMenu(pick.sub, pick.label, waitRelease = !simulated) else pick.run?.invoke()
                }
            }
            action == null && (Prefs.iAction(this) == IAction.MENU || now - lastLongAt < 5_000 || (ringing && callerJob?.isActive == true)) ->
                openMenu(topMenu(), "MENU", waitRelease = !simulated)
            else -> runAction(action ?: Prefs.iAction(this))
        }
        lastLongAt = now

    }

    /** Name as the text line can show it: English letters only, 9 characters after the "> " marker. */
    private fun menuName(name: String, fallback: String) = RoninTx.englishOnly(name).uppercase().take(9).ifBlank { fallback }

    private fun hour() = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    private fun <T> learned(items: List<T>, key: (T) -> String): List<T> =
        if (!Prefs.menuLearning(this)) items else learn.order(items.map(key), hour()).map { k -> items.first { key(it) == k } }

    private fun callMenu(): List<MenuItem> = learned(Prefs.favourites(this).distinctBy { it.name }) { "FAV:${it.name}" }.mapIndexed { i, f ->
        MenuItem(menuName(f.name, "CONTACT ${i + 1}"), key = "FAV:${f.name}", spoken = RoninTx.englishOnly(f.name).ifBlank { "contact ${i + 1}" }, run = { callSoon(f) })
    }

    private fun placeItem(i: Int, pl: Prefs.Entry) =
        MenuItem(menuName(pl.name, "PLACE ${i + 1}"), key = "PLACE:${pl.name}", spoken = pl.name.ifBlank { "place ${i + 1}" }, run = {
            if (Prefs.spokenMenu(this)) speaker.sayNow("${pl.name}, starting navigation")
            if (!Actions.navigateTo(this, pl)) speaker.say("Maps could not start.")
        })

    private fun placeMenu(): List<MenuItem> = learned(Prefs.places(this).distinctBy { it.name }) { "PLACE:${it.name}" }.mapIndexed { i, pl -> placeItem(i, pl) }

    /**
     * Main menu: the rider's items, saved places straight in it (HOME, WORK; no NAV submenu, which cost a second 5-6 s
     * wait, 3 Dec), habits by time of day first ([MenuLearn]), then what is happening now first ([MenuOrder]).
     */
    private fun topMenu(): List<MenuItem> {
        val places = Prefs.places(this).distinctBy { it.name }
        val flat = places.size in 2..4
        val keys = Prefs.menuItems(this).flatMap { a -> if (a == IAction.HOME && flat) places.map { "PLACE:${it.name}" } else listOf(a.name) }
        val ordered = dev.roninlink.protocol.MenuOrder.order(
            if (Prefs.menuLearning(this)) learn.order(keys, hour()) else keys, ringing = ringing && callerJob?.isActive == true,
            navigating = RideHub.nav.value != null, music = Actions.musicPlaying(this), smart = Prefs.smartMenu(this),
            shareEtaWithoutNav = Prefs.shareEtaNoNav(this),
        )
        // 0.21: what the moment needs first, short while moving (rest behind MORE)
        val t = RideHub.telemetry.value
        val now = System.currentTimeMillis()
        val fuelLow = runCatching {
            val r = FuelModel.range(this)
            (r?.km ?: 999.0) < 60 || dev.roninlink.protocol.Fuel.refuelNeeded(r?.leftL, FuelModel.rides(), Prefs.refuelRides(this), Prefs.refuelReserveL(this).toDouble()).second
        }.getOrDefault(false)
        // 0.22.6: four fixed slots (ENGINE/most used, place for the time of day, CALL, MUSIC), the rest under MORE
        val (main, more) = if (Prefs.bool(this, "fixedSlots", true)) dev.roninlink.protocol.MenuSlots.plan(ordered, Prefs.menuSlots(this),
            dev.roninlink.protocol.MenuSlots.Ctx(
                hour = hour(), switchHour = Prefs.placeSwitchHour(this),
                warmingUp = warmUp.warm.active && warmUp.warm.stage != dev.roninlink.protocol.WarmUp.Stage.WARM,
                navigating = RideHub.nav.value != null, music = Actions.musicPlaying(this), ringing = ringing && callerJob?.isActive == true,
            )) else dev.roninlink.protocol.MenuPlan.plan(ordered, dev.roninlink.protocol.MenuPlan.Now(
            moving = (t.speedKmh ?: 0) > 0,
            warmingUp = warmUp.warm.active && warmUp.warm.stage != dev.roninlink.protocol.WarmUp.Stage.WARM,
            fuelLow = fuelLow,
            justStopped = (t.speedKmh ?: 0) == 0 && RideHub.lastMovingAt > 0 && now - RideHub.lastMovingAt < 5 * 60_000,
            music = Actions.musicPlaying(this),
            lastPick = lastPickKey?.takeIf { now - lastPickAt < 2 * 60_000 },
        ))
        fun item(k: String): MenuItem? =
            if (k.startsWith("PLACE:")) places.indexOfFirst { "PLACE:${it.name}" == k }.takeIf { it >= 0 }?.let { placeItem(it, places[it]) }
            else runCatching { IAction.valueOf(k) }.getOrNull()?.let { a ->
                when {
                    a == IAction.CALL && Prefs.favourites(this).size > 1 -> MenuItem(a.menu, sub = callMenu(), key = a.name, spoken = dev.roninlink.features.SpokenNames.of(a))
                    a == IAction.HOME && places.size > 1 -> MenuItem(a.menu, sub = placeMenu(), key = a.name, spoken = dev.roninlink.features.SpokenNames.of(a))
                    else -> MenuItem(a.menu, key = a.name, spoken = dev.roninlink.features.SpokenNames.of(a), run = { runAction(a) })
                }
            }
        val shown = main.mapNotNull { item(it) }
        val rest = more.mapNotNull { item(it) }
        return if (rest.isEmpty()) shown else shown + MenuItem(dev.roninlink.protocol.MenuPlan.MORE, sub = rest, key = dev.roninlink.protocol.MenuPlan.MORE, spoken = "more")
    }

    private var lastPickKey: String? = null
    private var lastPickAt = 0L

    /**
     * One-button menu on the text line: each item shows for [RemoteConfig.menuItemMs] (4 s; 2 s was too fast,
     * rider 1 Dec), two rounds, and a long press picks the one showing. Submenus work the same way.
     */
    private fun openMenu(items: List<MenuItem>, title: String, waitRelease: Boolean = false) {
        if (items.isEmpty()) { speaker.say("Nothing to choose. Add it in the app."); return }
        stopLine(); flashJob?.cancel()
        RideHub.log("MENU $title: ${items.joinToString(",") { it.label }}")
        if (Prefs.spokenMenu(this) && title != "MENU") speaker.sayNow("${title.lowercase()} menu")
        menuJob?.cancel()
        menuNow = items; menuTitle = title; menuStep = 0
        if (title == "MENU" && menuStartRain == null) menuStartRain = RideHub.telemetry.value.rainMode
        menuIndex = 0; menuPrev = -1; menuIndexAt = System.currentTimeMillis()
        val stepMs = RideHub.config.value.menuItemMs
        menuJob = scope.launch {
            try {
                // The bike shows its own "listening" screen while it holds the press (5A10[11] = 4, 5-6 s); start the
                // list after it lets go, so the first item is not hidden under it.
                if (waitRelease) {
                    val t0 = System.currentTimeMillis()
                    kotlinx.coroutines.withTimeoutOrNull(RideHub.config.value.menuReleaseWaitMs) {
                        RideHub.telemetry.first { it.switchCode != 4 }
                    }
                    RideHub.log("MENU starts after release (${System.currentTimeMillis() - t0} ms)")
                    delay(500)
                }
                var shown = -1
                var i = 0
                var rounds = 0                        // items shown: main menu closes after 2 rounds, a submenu after 3
                val maxRounds = if (title == "MENU") 2 else 3
                while (rounds < items.size * maxRounds) {
                    val item = items[i]
                    menuPrev = shown; shown = i
                    menuIndex = i; menuIndexAt = System.currentTimeMillis()
                    RideHub.menuShowing.value = item.label
                    if (Prefs.spokenMenu(this@RideService)) speaker.sayNow(item.spoken)
                    val text = "> " + item.label + if (item.sub != null) " >" else ""
                    // first item +1 s: the rider is still hearing "ok" (0.21)
                    val end = System.currentTimeMillis() + stepMs + if (rounds == 0 && i == 0) 1_000L else 0L
                    // a picture in the arrow area when it helps (flag for places, fuel pump …), only without navigation
                    val iconKey = item.key.substringBefore(':')
                    val icon = (Prefs.icon(this@RideService, "MENU_$iconKey") ?: RideHub.config.value.menuIcons[iconKey])
                        ?.takeIf { it != TurnCodes.BLANK }
                    var tick = 0
                    while (System.currentTimeMillis() < end && menuStep == 0) {
                        send(RoninTx.message(text))
                        if (RideHub.nav.value == null && (icon != null || iconShown) && tick++ % 3 == 0) {
                            send(RoninTx.nav(0, 0, icon ?: TurnCodes.BLANK, 5), needsChecksum = true); iconShown = icon != null
                        }
                        val next = System.currentTimeMillis() + RideHub.config.value.menuResendMs
                        while (System.currentTimeMillis() < next && menuStep == 0) delay(100)
                    }
                    val step = menuStep; menuStep = 0
                    if (step < 0) {
                        i = (i - 1 + items.size) % items.size; rounds = maxOf(0, rounds - 1)
                        RideHub.log("MENU back by MODE")
                    } else {
                        if (step > 0) RideHub.log("MENU next by MODE")
                        i = (i + 1) % items.size; rounds++
                    }
                }
                RideHub.log("MENU closed (no choice)")
                // a submenu (CALL, NAV …) goes back to the main menu instead of closing (rider 4 Dec 2026)
                if (title != "MENU") scope.launch { delay(300); openMenu(topMenu(), "MENU") }
            } finally {
                RideHub.menuShowing.value = null
                if (iconShown && RideHub.nav.value == null) scope.launch { send(RoninTx.nav(0, 0, TurnCodes.BLANK, 5), needsChecksum = true) }
                iconShown = false
                modeAfterMenu()
            }
        }
    }

    // ---------- safer calls (rider 3 Dec 2026: an accidental call) ----------

    private var pendingCall: Job? = null

    /** "Calling Moon" on the text line and in the helmet for 2 s, then dial; a MODE press in between cancels. */
    private fun callSoon(f: Prefs.Entry) {
        pendingCall?.cancel()
        val name = menuName(f.name, "CONTACT")
        RideHub.log("CALL ${f.name.ifBlank { "contact" }} in 2 s (MODE cancels)")
        speaker.say("Calling ${RoninTx.englishOnly(f.name).ifBlank { "your contact" }}")
        flashText("CALL $name", 3, dev.roninlink.protocol.LineArbiter.Priority.ALERT)
        pendingCall = scope.launch {
            delay(2_000)
            val ok = Actions.call(this@RideService, f)
            if (!ok) {
                speaker.say(if (Actions.canCall(this@RideService)) "The call could not start." else "Allow phone calls in the app first.")
                // 0.22.6: also on the cluster (7 Dec: "CALL permission missing" 3 times, only spoken, no helmet)
                flashText(if (Actions.canCall(this@RideService)) "CALL FAILED" else "ALLOW CALLS", 4, dev.roninlink.protocol.LineArbiter.Priority.ALERT)
            }
        }
    }

    /** MODE pressed while a call waits: cancel it. True when it did. */
    private fun cancelPendingCall(): Boolean {
        if (pendingCall?.isActive != true) return false
        pendingCall?.cancel(); RideHub.log("CALL cancelled by MODE")
        speaker.say("Call cancelled"); flashText("CANCELLED", 2, dev.roninlink.protocol.LineArbiter.Priority.ALERT)
        return true
    }

    /** MODE presses in the menu also switch Urban/Rain and the app cannot switch it back: say so (M2). */
    private fun modeAfterMenu() {
        val before = menuStartRain ?: return
        scope.launch {
            delay(1_500)
            if (menuJob?.isActive == true) return@launch
            val now = RideHub.telemetry.value.rainMode ?: return@launch
            menuStartRain = null
            if (now != before) {
                val name = if (now) "Rain" else "Urban"
                RideHub.log("MENU left the ride mode at $name")
                speaker.say("Ride mode is now $name. Press MODE once to switch back.")
                flashText("MODE: ${name.uppercase()}", 4, dev.roninlink.protocol.LineArbiter.Priority.GUIDE)
            }
        }
    }

    /** WakeActivity: the phone has a secure lock that Smart Lock did not lift. */
    private var lockedSaidAt = 0L

    fun speakLocked(what: String) {
        val now = System.currentTimeMillis()
        if (now - lockedSaidAt < 10_000) return
        lockedSaidAt = now
        RideHub.log("WAKE $what waits behind the lock screen")
        speaker.say("$what is open behind the lock screen. Unlock the phone once and it starts.")
        // 0.23.0: also on the cluster, so it is seen without the helmet
        flashText("UNLOCK", 6, dev.roninlink.protocol.LineArbiter.Priority.ALERT)    // 0.24.0: 11 characters max ("UNLOCK PHONE" scrolled)
        pulse(2, "unlock phone")
    }

    private var navCheck: Job? = null

    /** After a ride-to pick: if Maps has not started navigating in 20 s, say so on the cluster (0.23.0). */
    fun expectNav(what: String) {
        navCheck?.cancel()
        navCheck = scope.launch {
            delay(20_000)
            if (RideHub.nav.value == null) {
                val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
                val why = if (km.isDeviceLocked) "phone still locked" else "no Maps directions arrived"
                RideHub.log("NAV to $what did not start in 20 s ($why)")
                flashText(if (km.isDeviceLocked) "UNLOCK" else "NAV FAILED", 5, dev.roninlink.protocol.LineArbiter.Priority.ALERT)
            }
        }
    }

    fun runAction(a: IAction) {
        RideHub.log("ACTION ${a.name}")
        val ok = when (a) {
            IAction.OFF, IAction.MENU -> true
            IAction.STATUS -> { speaker.say(statusText()); showPages("STATUS", statusPages()); true }
            IAction.ASSIST -> Actions.assistant(this).also {
                if (!it) speaker.say(if (Actions.canOpenFromBackground(this)) "The assistant could not open." else "Allow display over other apps in RoninLink first.")
            }
            IAction.PLAY_PAUSE -> Actions.playPause(this)
            IAction.NEXT -> Actions.nextTrack(this)
            IAction.CALL -> {
                val favs = Prefs.favourites(this)
                when (favs.size) {
                    0 -> { speaker.say("No favourite to call. Add one in the app."); false }
                    1 -> { callSoon(favs[0]); return }
                    else -> { openMenu(callMenu(), "CALL"); return }
                }
            }
            IAction.HOME -> {
                val places = Prefs.places(this)
                when (places.size) {
                    0 -> { speaker.say("Save a place in the app first."); false }
                    1 -> Actions.navigateTo(this, places[0])
                    else -> { openMenu(placeMenu(), "NAV"); return }
                }
            }
            IAction.MARK -> {
                val t = RideHub.telemetry.value
                val line = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date()) +
                    (t.odometerKm?.let { " at %.1f km".format(it) } ?: "")
                Prefs.addMark(this, line); speaker.say("Marked."); true
            }
            IAction.NAV_INFO -> {
                val n = RideHub.nav.value
                if (n == null) { speaker.say("No navigation."); false } else { speaker.say(navInfoText(n)); true }
            }
            IAction.STOP_NAV -> Actions.stopNav().also { ok ->
                if (ok) { RideHub.nav.value = null; speaker.say("Navigation stopped.") } else speaker.say("Stop it in Maps: no exit button found.")
            }
            IAction.SHARE_ETA -> {
                val n = RideHub.nav.value
                scope.launch {
                    val ok = kotlinx.coroutines.withContext(Dispatchers.IO) { Actions.shareEta(this@RideService, n?.etaMin, n?.remainingM) }
                    val who = Actions.shareEtaContact(this@RideService)?.name.orEmpty()
                    speaker.say(if (ok) "ETA sent${if (who.isNotBlank()) " to $who" else ""}." else "ETA not sent. Add a favourite and allow SMS in the app.")
                    if (ok) flashText("ETA SENT", 3) else flashText(Perms.failText(this@RideService, IAction.SHARE_ETA), 4, dev.roninlink.protocol.LineArbiter.Priority.ALERT)
                }
                return
            }
            IAction.FUEL -> {
                val km = rangeKm()
                speaker.say((km?.let { "Range about %.0f kilometres. ".format(it) } ?: "") + "Finding the nearest petrol pump.")
                Actions.nearestFuel(this)
            }
            IAction.TRIP, IAction.SMOOTH, IAction.DASH -> { speaker.say(dashText()); showPages("DASH", dashPages()); true }
            IAction.REPORT -> { startReport(); true }
            IAction.ENGINE -> { speaker.say(engineText()); showPages("ENGINE", enginePages()); true }
            IAction.ANSWER -> Actions.answerCall(this).also { ok ->
                if (ok) callEnded() else speaker.say("Allow answering calls in the app first.")
            }
            IAction.REJECT -> Actions.rejectCall(this).also { ok ->
                if (ok) callEnded() else speaker.say("Allow answering calls in the app first.")
            }
        }
        if (a !in PAGED && a.menu.isNotBlank()) {
            if (ok) flashText(a.menu, 3) else flashText(Perms.failText(this, a), 4, dev.roninlink.protocol.LineArbiter.Priority.ALERT)
        }
    }

    // ---------- answers on the cluster (0.22.1, rider 5 Dec 2026: ENGINE/TRIP/STATUS only spoke; helmet off = nothing) ----------

    private val PAGED = setOf(IAction.STATUS, IAction.TRIP, IAction.SMOOTH, IAction.DASH, IAction.ENGINE)
    private var pagesJob: kotlinx.coroutines.Job? = null

    /** Each page on the text line for 3 s (above song/coach/info, below turns, alerts and the menu). */
    private fun showPages(what: String, pages: List<String>) {
        RideHub.log("PAGES $what: ${pages.joinToString(" | ")}")
        pagesJob?.cancel()
        pagesJob = scope.launch {
            delay(300)                                    // let the menu job end first
            for (p in pages) { flashText(p, 3, dev.roninlink.protocol.LineArbiter.Priority.GUIDE); delay(3_000) }
        }
    }

    private fun enginePages(): List<String> {
        val t = RideHub.telemetry.value
        val w = warmUp.warm
        return dev.roninlink.protocol.ActionPages.engine(t.engineC, t.rpm ?: 0, w.sinceStartS(), w.secondsTo(dev.roninlink.protocol.WarmUp.WARM_C))
    }


    private fun statusPages(): List<String> {
        val eta = RideHub.nav.value?.etaMin?.let { m ->
            java.text.SimpleDateFormat("H:mm", java.util.Locale.US).format(java.util.Calendar.getInstance().apply { add(java.util.Calendar.MINUTE, m) }.time)
        }
        return dev.roninlink.protocol.ActionPages.status(
            java.text.SimpleDateFormat("H:mm", java.util.Locale.US).format(java.util.Date()),
            rangeKm(), RideHub.telemetry.value.fuelRaw, RideHub.fuelLive.value?.rideKmPerL, eta,
        )
    }


    /** NAV INFO: "Turn right in 400 metres onto Sample Road. 6.2 kilometres left, arriving 8:42." */
    private fun navInfoText(n: NavState): String {
        val where = n.distanceM?.let { d -> if (d >= 1000) "in %.1f kilometres".format(d / 1000.0) else "in $d metres" } ?: "now"
        val onto = n.street.takeIf { it.isNotBlank() }?.let { " onto $it" }.orEmpty()
        val parts = mutableListOf("${n.maneuver.label} $where$onto")
        n.remainingM?.takeIf { it > 0 }?.let { parts += "%.1f kilometres left".format(it / 1000.0) }
        n.etaMin?.let { m ->
            val at = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MINUTE, m) }
            parts += "arriving " + java.text.SimpleDateFormat("h:mm", java.util.Locale.US).format(at.time) + ", $m minutes"
        }
        return parts.joinToString(". ") + "."
    }


    /** ENGINE: temperature and the warm-up advice. */
    private fun engineText(): String {
        val t = RideHub.telemetry.value
        val c = t.engineC ?: return "Engine temperature not known yet."
        val advice = when {
            (t.rpm ?: 0) <= 0 -> "Engine off."
            c < dev.roninlink.protocol.WarmUp.READY_C -> "Warming up, let it idle."
            c < dev.roninlink.protocol.WarmUp.EASY_END_C -> "Ride gently, under 4000 rpm."
            c < dev.roninlink.protocol.WarmUp.WARM_C -> "Ride normally, no redline yet."
            c >= dev.roninlink.protocol.WarmUp.HOT_C -> "Hot."
            else -> "Fully warm."
        }
        return "Engine $c degrees. $advice" + (t.intakeC?.let { " Air $it degrees." } ?: "")
    }

    /** "8:42. Range 164 kilometres, fuel 5 bars, 43 kilometres per litre this ride. Next: turn right in 400 metres…" */
    fun statusText(): String {
        val t = RideHub.telemetry.value
        val parts = mutableListOf(java.text.SimpleDateFormat("h:mm", java.util.Locale.US).format(java.util.Date()))
        rangeKm()?.let { parts += "range about %.0f kilometres".format(it) }
        t.fuelRaw?.let { parts += "fuel $it bars" }
        RideHub.fuelLive.value?.rideKmPerL?.let { parts += "%.0f kilometres per litre this ride".format(it) }
        t.engineC?.takeIf { it >= 105 }?.let { parts += "engine $it degrees" }
        RideHub.nav.value?.let { n ->
            val where = n.distanceM?.let { d -> if (d >= 1000) "in %.1f kilometres".format(d / 1000.0) else "in $d metres" } ?: "now"
            val onto = n.street.takeIf { it.isNotBlank() }?.let { " onto $it" }.orEmpty()
            parts += "Next: ${n.maneuver.label.lowercase()} $where$onto"
            n.etaMin?.let { m ->
                val at = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MINUTE, m) }
                parts += "arriving " + java.text.SimpleDateFormat("h:mm", java.util.Locale.US).format(at.time)
            }
        }
        return parts.joinToString(". ") + "."
    }

    // ---------- "bike connected" notice (0.22) ----------

    private fun connectNotice() {
        if (RideHub.appVisible || !Prefs.bool(this, "connectNotice", true)) return
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("events", "Bike events", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(this, 5, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(5, NotificationCompat.Builder(this, "events").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Bike connected").setContentText("Tap to open RoninLink").setContentIntent(open)
                .setAutoCancel(true).setTimeoutAfter(60_000).build())
        }
    }

    // ---------- brightness pulse alerts (0.20; the Lab test on 4 Dec was clearly visible) ----------

    private var pulseJob: Job? = null
    private var pulsedStep: String? = null

    /** Dim and brighten [times] (short), then back to the rider's level. */
    fun pulse(times: Int, why: String) {
        if (!Prefs.brightPulse(this) || RideHub.link.value != Link.READY || pulseJob?.isActive == true) return
        val back = Prefs.brightness(this).takeIf { it in 1..10 } ?: 10
        RideHub.log("PULSE $why")
        pulseJob = scope.launch {
            repeat(times) { send(RoninTx.brightness(2)); delay(600); send(RoninTx.brightness(6)); delay(600) }
            send(RoninTx.brightness(back))
        }
    }

    // ---------- refuel reminder (0.20) ----------

    private var refuelToldAt = 0L

    /** At connect and after each ride: "Refuel soon" when the tank holds less than 3 rides + 2 L. */
    private fun refuelCheck(why: String) {
        if (!Prefs.refuelReminder(this)) return
        val now = System.currentTimeMillis()
        if (now - refuelToldAt < 30 * 60_000) return
        val left = FuelModel.range(this)?.leftL ?: return
        val (need, due) = dev.roninlink.protocol.Fuel.refuelNeeded(left, FuelModel.rides(), Prefs.refuelRides(this), Prefs.refuelReserveL(this).toDouble())
        RideHub.log("REFUEL check ($why): %.1f L left, want %.1f L -> %s".format(left, need, if (due) "remind" else "ok"))
        if (!due) return
        refuelToldAt = now
        alert("Refuel soon. About %.1f litres left.".format(left), "REFUEL SOON", "REFUEL reminder: %.1f L left".format(left))
        pulse(2, "refuel")
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(4, NotificationCompat.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Refuel soon").setContentText("About %.1f L left: less than %d rides + %.0f L".format(left, Prefs.refuelRides(this), Prefs.refuelReserveL(this)))
                .setAutoCancel(true).build())
        }
    }

    // ---------- DASH, SMOOTH, REPORT (0.20) ----------

    /** Dash on the free text line: Settings → "Dash when the text line is free". */
    private fun dashOn(): Boolean = Prefs.bool(this, "dashIdle", true)

    /** DASH in the menu (0.23.2, TRIP and SMOOTH merged in): one full round now, the same numbers as the free-line Dash. */
    private fun dashPages(): List<String> {
        val f = RideHub.fuelLive.value
        val t = RideHub.telemetry.value
        val pages = dev.roninlink.protocol.DashPages.pages(
            rideKm = f?.km, rideKmPerL = f?.rideKmPerL, liveKmPerL = f?.instantKmPerL?.takeIf { (t.speedKmh ?: 0) > 0 },
            usedMl = f?.usedMl, pricePerL = Prefs.petrolPrice(this), engineC = t.engineC, warming = warmingUp,
            smooth = RideHub.smoothLive.value,
        )
        return pages.ifEmpty { listOf("NO RIDE YET") }
    }

    /** DASH spoken: "This ride 12.4 kilometres. 42 kilometres per litre. 290 millilitres used, 37 rupees. Smooth score 88." */
    private fun dashText(): String {
        val f = RideHub.fuelLive.value
        val price = Prefs.petrolPrice(this)
        val parts = mutableListOf<String>()
        f?.km?.takeIf { it >= 0.1 }?.let { parts += "This ride %.1f kilometres".format(it) }
        f?.rideKmPerL?.let { parts += "%.0f kilometres per litre".format(it) }
        f?.usedMl?.takeIf { it >= dev.roninlink.protocol.DashPages.USED_MIN_ML }?.let { ml ->
            parts += (if (ml >= 1000) "%.1f litres used".format(ml / 1000) else "%.0f millilitres used".format(ml)) +
                (if (price > 0) ", %.0f rupees".format(ml / 1000 * price) else "")
        }
        RideHub.smoothLive.value?.let { parts += "smooth score $it" }
        return if (parts.isEmpty()) "No ride yet." else parts.joinToString(". ") + "."
    }


    private var reporter: android.speech.SpeechRecognizer? = null

    /** REPORT: "Report, speak now", up to ~20 s of speech to text on the phone, saved with what the bike was doing. */
    private fun startReport() {
        val t = RideHub.telemetry.value
        val n = RideHub.nav.value
        val ctxLine = "speed=${t.speedKmh ?: "-"} gear=${t.gear ?: "-"} rpm=${t.rpm ?: "-"} engine=${t.engineC ?: "-"}C " +
            "nav=${n?.maneuver ?: "none"}/${n?.distanceM ?: "-"} menu=${RideHub.menuShowing.value ?: "-"} link=${RideHub.link.value}"
        RideHub.log("REPORT started: $ctxLine")
        if (!speaker.allowed()) { Reports.add(this, ctxLine, ""); RideHub.log("REPORT marked (voice device not connected)"); return }
        if (androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED ||
            !android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            speaker.say("Report marked. Allow the microphone in the app to add words.")
            Reports.add(this, ctxLine, "")
            return
        }
        speaker.sayNow("Report. Speak now.")
        scope.launch {
            delay(1_600)                                 // let the prompt finish before listening
            runCatching {
                reporter?.destroy()
                val r = android.speech.SpeechRecognizer.createSpeechRecognizer(this@RideService)
                reporter = r
                r.setRecognitionListener(object : android.speech.RecognitionListener {
                    override fun onResults(b: android.os.Bundle?) {
                        val text = b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        Reports.add(this@RideService, ctxLine, text)
                        RideHub.log("REPORT: ${text.ifBlank { "(no words)" }}")
                        speaker.say(if (text.isBlank()) "Report marked, no words heard." else "Saved: $text")
                        r.destroy(); reporter = null
                    }
                    override fun onError(error: Int) {
                        Reports.add(this@RideService, ctxLine, "")
                        RideHub.log("REPORT no words (speech error $error)")
                        speaker.say("Report marked, no words heard.")
                        r.destroy(); reporter = null
                    }
                    override fun onReadyForSpeech(p: android.os.Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(v: Float) {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(b: android.os.Bundle?) {}
                    override fun onEvent(t: Int, b: android.os.Bundle?) {}
                })
                r.startListening(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                    .putExtra(android.speech.RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 4_000L))
            }.onFailure { Reports.add(this@RideService, ctxLine, ""); RideHub.log("REPORT speech failed: ${it.javaClass.simpleName}") }
        }
    }

    // ---------- brightness ----------

    /** Set the cluster brightness (1–10 = 10–100 %) the way TVS Connect does: a message first, then the command. */
    fun setBrightness(level: Int) {
        val l = level.coerceIn(1, 10)
        Prefs.setBrightness(this, l)
        RideHub.log("BRIGHTNESS $l")
        scope.launch {
            repeat(2) { send(RoninTx.message("BRIGHTNESS ${l * 10}%")); delay(150) }
            send(RoninTx.brightness(l))
        }
    }

    // ---------- Lab ----------

    /** Hold one turn code on the cluster for [seconds]. */
    /** Icon picker "Show on bike": the picture for 3 s, parked only, not while navigating. */
    fun previewIcon(code: Int): String? {
        if (RideHub.link.value != Link.READY) return "Connect the bike first."
        if ((RideHub.telemetry.value.speedKmh ?: 0) > 0) return "Only while stopped."
        if (RideHub.nav.value != null) return "Not while navigating."
        scope.launch {
            RideHub.log("ICON preview %s (0x%02X)".format(dev.roninlink.protocol.Icons.name(code), code))
            val end = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < end) { send(RoninTx.nav(0, 0, code, 5), needsChecksum = true); delay(1_000) }
            send(RoninTx.nav(0, 0, TurnCodes.BLANK, 5), needsChecksum = true)
        }
        return null
    }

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

    /**
     * Character test: the text line normally carries plain English characters only. This sends the other byte
     * values (0x01–0x1F, 0x80–0xFF), 8 per screen after a 2-character label ("80" = codes 80–87), 4 s each, so a
     * video shows whether the cluster font has hidden symbols (arrows, °, …).
     */
    fun labCharTest(secondsEach: Int = 4) {
        val codes = (0x01..0x1F) + (0x80..0xFF)
        labJob?.cancel()
        labJob = scope.launch {
            RideHub.labBusy.value = true
            try {
                for (chunk in codes.chunked(8)) {
                    val label = "%02X".format(chunk.first())
                    RideHub.labShowing.value = "Codes $label–%02X".format(chunk.last())
                    RideHub.log("CHARS $label-%02X".format(chunk.last()))
                    val bytes = label.map { it.code } + 0x20 + chunk
                    val end = System.currentTimeMillis() + secondsEach * 1000L
                    while (isActive && System.currentTimeMillis() < end) { send(RoninTx.messageBytes(bytes)); delay(1000) }
                }
            } finally {
                RideHub.labBusy.value = false; RideHub.labShowing.value = null; RideHub.log("CHARS done")
            }
        }
    }

    /** Run a test that arrived with recipes.json (no APK update needed). Only when the bike is stopped. */
    fun runRecipe(r: Remote.Recipe): String? {
        if ((RideHub.telemetry.value.speedKmh ?: 0) > 0) return "Stop the bike first"
        labJob?.cancel()
        labJob = scope.launch {
            RideHub.labBusy.value = true
            val wasVerbose = RideHub.verbose.value
            if (r.verbose) RideHub.verbose.value = true
            RideHub.log("RECIPE ${r.id} start")
            try {
                for (st in r.steps) {
                    RideHub.labShowing.value = "${r.title}: ${st.label}"
                    RideHub.log("RECIPE ${r.id} step ${st.label}")
                    val end = System.currentTimeMillis() + st.holdMs
                    while (isActive && System.currentTimeMillis() < end) {
                        st.frames.forEach { (f, cs) -> send(f, needsChecksum = cs ?: st.checksum) }
                        delay(st.everyMs)
                    }
                }
                RideHub.log("RECIPE ${r.id} done")
                Prefs.setRecipeRan(this@RideService, r.id, System.currentTimeMillis())
                RideHub.recipeRuns.value = RideHub.recipeRuns.value + 1
            } finally {
                RideHub.verbose.value = wasVerbose
                RideHub.labBusy.value = false; RideHub.labShowing.value = null
            }
        }
        return null
    }

    /** Lab music test: show the current song on the text line. */
    fun labShowSong() {
        val t = RideHub.track.value
        if (t.isNullOrBlank()) { RideHub.log("MUSIC no song known yet (play something first)"); return }
        flashText(RoninTx.englishOnly(t).ifBlank { "SONG" }, seconds = 10, priority = dev.roninlink.protocol.LineArbiter.Priority.SONG)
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
