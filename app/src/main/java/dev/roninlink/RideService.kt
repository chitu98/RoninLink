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
        send(RoninTx.status(use24h = use24, batteryPercent = batt))
    }

    /** Send a PLAIN frame; checksum and scrambling follow the current Lab options. */
    fun send(plain: ByteArray, needsChecksum: Boolean = false): Boolean =
        ble.send(RideHub.tx.value.encode(plain, needsChecksum))

    /** Send bytes exactly as given (Lab raw mode). */
    fun sendRaw(wire: ByteArray): Boolean = ble.send(wire)

    fun sendCaller(name: String) {
        scope.launch { repeat(3) { send(RoninTx.caller(name)); delay(400) } }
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
            send(RoninTx.navText(MapsParser.clusterText(n)), needsChecksum = true)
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
                send(RoninTx.navText(text), needsChecksum = true)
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
                    RideHub.log("SWEEP code=0x%02X".format(code))
                    val end = System.currentTimeMillis() + secondsEach * 1000L
                    while (isActive && System.currentTimeMillis() < end) {
                        send(RoninTx.nav(200, 5, code, 1), needsChecksum = true)
                        send(RoninTx.navText("CODE %02X".format(code)), needsChecksum = true)
                        delay(500)
                    }
                }
            } finally {
                RideHub.labBusy.value = false
            }
        }
    }

    fun labStop() {
        labJob?.cancel()
        RideHub.labBusy.value = false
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
