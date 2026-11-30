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
import dev.roninlink.protocol.MapsParser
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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        RideHub.init(this)
        ble = RoninBle(this) { onBikeReady() }
        createChannel()
        goForeground("Starting")
        scope.launch { navLoop() }
        scope.launch {
            combine(RideHub.link, RideHub.nav) { l, n -> l to n }.collect { (l, n) ->
                val line = when (l) {
                    Link.READY -> n?.let { "${it.maneuver.label} in ${it.distanceM ?: 0} m" } ?: "Connected to bike"
                    Link.CONNECTED, Link.CONNECTING -> "Connecting to bike"
                    Link.DISCONNECTED -> "Waiting for bike (switch ignition on)"
                    Link.SCANNING -> "Scanning"
                    Link.IDLE -> "Idle"
                }
                notifyText(line)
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
            null -> Prefs.address(this)?.let { ble.connect(it) }   // restarted by the system
        }
        return START_STICKY
    }

    override fun onDestroy() {
        instance = null
        scope.cancel()
        ble.disconnect()
        super.onDestroy()
    }

    // ---------- what the stock app does on connect ----------

    private fun onBikeReady() {
        RideHub.log("READY")
        statusJob?.cancel()
        statusJob = scope.launch {
            val name = Prefs.riderName(this@RideService)
            if (name.isNotBlank()) repeat(3) { send(RoninTx.riderName(name)); delay(400) }
            delay(400)
            while (isActive) {
                sendStatus()
                delay(60_000)        // keep the clock right
            }
        }
    }

    fun sendStatus(force24h: Boolean? = null) {
        val use24 = force24h ?: Prefs.use24h(this, DateFormat.is24HourFormat(this))
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val batt = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 } ?: 100
        val icons = RideHub.iconOverride.value
        send(
            if (icons == null) RoninTx.status(use24h = use24, batteryPercent = batt)
            else RoninTx.status(use24h = use24, signalBars = icons.first, batteryRaw = icons.second),
        )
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

    fun callEnded() {
        if (callerJob?.isActive == true) RideHub.log("CALLER ended")
        callerJob?.cancel()
    }

    // ---------- navigation ----------

    private suspend fun navLoop() {
        while (true) {
            delay(500)                                   // stock app resends every 500 ms
            val n = RideHub.nav.value ?: continue
            if (RideHub.link.value != Link.READY || RideHub.labBusy.value) continue
            if (ble.pending() > 4) continue              // do not pile up behind a slow link
            val code = TurnCodes.of(n.maneuver)
            send(RoninTx.nav(n.wireDistance(), n.etaMin ?: 0, code, n.stage()), needsChecksum = true)
            sendNavText(MapsParser.clusterText(n))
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
    fun labSweep(from: Int, to: Int, secondsEach: Int) {
        labJob?.cancel()
        labJob = scope.launch {
            RideHub.labBusy.value = true
            try {
                for (code in from..to) {
                    val label = "CODE %02X".format(code)
                    RideHub.labShowing.value = "$label  (cluster distance = $code m)"
                    RideHub.log("SWEEP code=0x%02X".format(code))
                    val end = System.currentTimeMillis() + secondsEach * 1000L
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
