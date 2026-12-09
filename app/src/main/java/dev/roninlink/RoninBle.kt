package dev.roninlink

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.ArrayDeque
import java.util.UUID

/**
 * GATT client for the Ronin cluster.
 * Service 5456534d-5647-5341-5342-454e544f5251 ("TVSMVGSASBENTORQ"), write 0x5352 (with response), notify 0x5354.
 * All GATT calls run on the main looper; writes go through a one-at-a-time queue.
 * Permissions are checked by the UI before the service starts this class.
 */
@SuppressLint("MissingPermission")
class RoninBle(private val context: Context, private val onReady: () -> Unit) {

    companion object {
        /** Direct connect tries (~30 s each) before switching to the background connect. */
        const val DIRECT_TRIES = 10
        /** Freeze resets: how long the link stays down before each new connect (0.25.2). */
        val FREEZE_WAITS_MS = listOf(3_000L, 10_000L, 30_000L)
        /** A freeze this long after the last one starts counting from the first reset again. */
        const val FREEZE_EPISODE_MS = 3 * 60_000L
        val SERVICE: UUID = UUID.fromString("5456534d-5647-5341-5342-454e544f5251")
        val WRITE: UUID = UUID.fromString("00005352-0000-1000-8000-00805f9b34fb")
        val NOTIFY: UUID = UUID.fromString("00005354-0000-1000-8000-00805f9b34fb")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val MAX_QUEUE = 12
    }

    private val main = Handler(Looper.getMainLooper())
    private val adapter get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private val queue = ArrayDeque<ByteArray>()
    private var busy = false
    private var writeSeq = 0L
    private var target: String? = null
    private var stopped = true
    /** Direct connect attempts since the last good link; after [DIRECT_TRIES] Android's slow background connect takes over. */
    private var directTries = 0
    private var directNow = false
    /** Asked after the direct tries failed: true = stop (Android will wake the app), false = background connect. */
    var giveUp: (() -> Boolean)? = null
    private var scanning = false

    // ---------- scanning ----------

    private val scanCb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name ?: return
            if (!name.startsWith("TVS")) return
            RideHub.foundBike(FoundBike(name, result.device.address, result.rssi))
        }

        override fun onScanFailed(errorCode: Int) {
            RideHub.log("SCAN failed code=$errorCode")
            scanning = false
            if (RideHub.link.value == Link.SCANNING) RideHub.link.value = Link.IDLE
        }
    }

    fun startScan(seconds: Long = 15) {
        val a = adapter ?: return
        if (!a.isEnabled) { RideHub.log("SCAN Bluetooth is off"); return }
        if (scanning) { RideHub.log("SCAN already running"); return }
        RideHub.found.value = emptyList()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        a.bluetoothLeScanner?.startScan(null, settings, scanCb) ?: return
        scanning = true
        if (RideHub.link.value == Link.IDLE || RideHub.link.value == Link.DISCONNECTED) RideHub.link.value = Link.SCANNING
        RideHub.log("SCAN started")
        main.postDelayed({ stopScan() }, seconds * 1000)
    }

    fun stopScan() {
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCb) }
        if (RideHub.link.value == Link.SCANNING) RideHub.link.value = Link.IDLE
        RideHub.log("SCAN stopped, ${RideHub.found.value.size} TVS device(s)")
    }

    // ---------- connection ----------

    /** Connect to one saved address only (never "any TVS device"), and keep reconnecting until [disconnect]. */
    fun connect(address: String, fresh: Boolean = true) {
        if (fresh) directTries = 0                     // a Connect tap or reconnect: try direct again
        stopScan()
        stopped = false
        target = address
        val a = adapter
        if (a == null || !a.isEnabled) RideHub.log("STATUS Bluetooth is off: turn it on, then tap Connect")
        // 0.22.4: Android's companion service gives the address in lower case and getRemoteDevice() throws on it
        // (5 Dec 2026: the app crashed on every open once "Wake up near the bike" was on)
        val addr = address.trim().uppercase()
        if (!BluetoothAdapter.checkBluetoothAddress(addr)) { RideHub.log("CONNECT skipped: not a Bluetooth address ($address)"); return }
        val device: BluetoothDevice = a?.getRemoteDevice(addr) ?: return
        closeGatt()
        RideHub.link.value = Link.CONNECTING
        // Direct connect first (fast, ~30 s per try): Android's background "autoConnect" took 5 min on 3 Dec while the
        // bike showed RETRY. After DIRECT_TRIES failed tries (bike really off) fall back to autoConnect to save battery.
        directNow = directTries < DIRECT_TRIES
        if (directNow) directTries++
        // 0.22: when Android watches for the bike (companion presence), stop here instead of a background connect that
        // keeps the radio busy at home; Android wakes the app when the bike appears
        if (!directNow && giveUp?.invoke() == true) return
        RideHub.log("CONNECT $address (${if (directNow) "direct, try $directTries" else "background"})")
        // 0.22.7: without the Bluetooth permission this throws; log it instead of crashing (Android's wake-ups would repeat it)
        gatt = try { device.connectGatt(context, !directNow, gattCb, BluetoothDevice.TRANSPORT_LE) } catch (e: SecurityException) {
            RideHub.log("CONNECT failed: Bluetooth permission missing (Settings → Permissions)"); RideHub.link.value = Link.IDLE; null
        }
    }

    /** Drop and re-open the link at once (a fresh session; freezes use [recoverFreeze]). */
    fun reconnect(reason: String) {
        val addr = target ?: return
        RideHub.log("STATUS reconnecting: $reason")
        connect(addr)
    }

    private var freezeResets = 0
    private var lastFreezeAt = 0L
    /** Called when the bike's link stays stuck after [FREEZE_WAITS_MS] resets (speak / notify the rider). */
    var onStuck: (() -> Unit)? = null

    /**
     * 0.25.2 (9 Dec 22:20: 70 instant reconnects in 5 min never cleared a freeze; reopening the app after the link was
     * down 24 s did): close the link and keep it down 3 s, then 10 s, then 30 s before connecting again, so Android
     * really drops the radio link and the bike resets its side. After that, stop and ask for an ignition off/on.
     */
    fun recoverFreeze(reason: String) {
        val addr = target ?: return
        val now = System.currentTimeMillis()
        if (now - lastFreezeAt > FREEZE_EPISODE_MS) freezeResets = 0
        lastFreezeAt = now
        val wait = FREEZE_WAITS_MS.getOrNull(freezeResets)
        freezeResets++
        closeGatt()
        RideHub.link.value = Link.CONNECTING
        if (wait == null) {
            RideHub.log("FREEZE still stuck after ${FREEZE_WAITS_MS.size} resets: asking for ignition off/on ($reason)")
            RideHub.link.value = Link.DISCONNECTED
            runCatching { onStuck?.invoke() }
            // one more quiet try later; an ignition off/on also drops the link and Android's presence wakes the app
            main.postDelayed({ if (!stopped && target == addr && RideHub.link.value != Link.READY) connect(addr) }, 120_000)
            return
        }
        RideHub.log("FREEZE reset $freezeResets/${FREEZE_WAITS_MS.size}: $reason; link down ${wait / 1000} s")
        main.postDelayed({ if (!stopped && target == addr) connect(addr) }, wait)
    }

    fun disconnect(why: String = "by user") {
        stopped = true
        directTries = 0
        target = null
        main.removeCallbacksAndMessages(null)
        closeGatt()
        RideHub.link.value = Link.IDLE
        RideHub.log("DISCONNECT $why")
    }

    private fun closeGatt() {
        repeatStartAt = 0L; lastRaw = null
        synchronized(queue) { queue.clear(); busy = false }
        writeChar = null
        gatt?.let { runCatching { it.disconnect(); it.close() } }
        gatt = null
    }

    private fun retryLater(ms: Long) {
        val addr = target ?: return
        if (stopped) return
        main.postDelayed({ if (!stopped && RideHub.link.value != Link.READY) connect(addr, fresh = false) }, ms)
    }

    private val gattCb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            RideHub.debug("gatt state=$newState status=$status device=${g.device.address}")
            main.post {
                if (g != gatt) return@post
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        RideHub.link.value = Link.CONNECTED
                        RideHub.log("STATUS connected (status=$status)")
                        g.discoverServices()
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        RideHub.log("STATUS disconnected (status=$status)")
                        RideHub.link.value = Link.DISCONNECTED
                        synchronized(queue) { queue.clear(); busy = false }
                        writeChar = null
                        if (status != BluetoothGatt.GATT_SUCCESS || directNow) {
                            // 133 / timeout, or a direct link that ended: start fresh after a short pause
                            closeGatt(); retryLater(if (directNow) 1500 else 3000)
                        }
                        // status 0 with autoConnect: the same gatt reconnects by itself
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            main.post {
                RideHub.gattDump = g.services.joinToString("\n") { s ->
                    "service ${s.uuid}\n" + s.characteristics.joinToString("\n") { ch ->
                        "  char ${ch.uuid} props=0x%02X".format(ch.properties)
                    }
                }.ifEmpty { "(no services, status=$status)" }
                RideHub.log("GATT discovered status=$status services=${g.services.size}")
                RideHub.debug(RideHub.gattDump.replace("\n", " | "))
                val svc = g.getService(SERVICE)
                if (svc == null) {
                    RideHub.log("STATUS cluster service not found on this device, check you picked your bike")
                    return@post
                }
                writeChar = svc.getCharacteristic(WRITE)
                val notify = svc.getCharacteristic(NOTIFY)
                if (writeChar == null || notify == null) { RideHub.log("STATUS characteristics missing"); return@post }
                g.setCharacteristicNotification(notify, true)
                val d = notify.getDescriptor(CCCD)
                if (d == null) { ready(); return@post }
                if (Build.VERSION.SDK_INT >= 33) {
                    g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(d)
                }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            main.post { RideHub.log("STATUS notifications on (status=$status)"); ready() }
        }

        @Deprecated("API < 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val v = c.value ?: return
            received(v.copyOf())
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            received(value.copyOf())
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            main.post {
                if (status != BluetoothGatt.GATT_SUCCESS) RideHub.log("WRITE rejected status=$status")
                synchronized(queue) { busy = false }
                pump()
            }
        }
    }

    private fun ready() {
        if (RideHub.link.value == Link.READY) return
        directTries = 0
        RideHub.link.value = Link.READY
        onReady()
    }

    /** Time of the last write started, for the keep-alive. */
    @Volatile var lastWriteAt = 0L
    /** "5A 4E" etc. of the last write (FREEZE log line). */
    @Volatile var lastWriteKind = ""
        private set
    /** Since when the bike has sent the very same frame again and again (0 = not repeating). */
    @Volatile var repeatStartAt = 0L
        private set
    /** The frame the bike is repeating (for the FREEZE log line). */
    val repeatedFrame: ByteArray? get() = lastRaw
    private var lastRaw: ByteArray? = null

    private fun received(v: ByteArray) {
        main.post {
            val now = System.currentTimeMillis()
            if (lastRaw?.contentEquals(v) == true) { if (repeatStartAt == 0L) repeatStartAt = now } else repeatStartAt = 0L
            lastRaw = v
            RideHub.logRx(v)
            RideHub.telemetry.value = RideHub.telemetry.value.merge(v)
            dev.roninlink.protocol.Frame.decodeFromBike(v)?.let { RideHub.finder.feed(it) }
            if (RideHub.buttonWatch.value) {
                for (c in RideHub.watcher.feed(v)) {
                    RideHub.log("FIELD $c")
                    RideHub.watchLines.value = (RideHub.watchLines.value + c).takeLast(30)
                }
            }
        }
    }

    // ---------- writing ----------

    /** Queue a frame that is already in wire form (scrambled if needed). Returns false if dropped. */
    fun send(wire: ByteArray): Boolean {
        if (RideHub.link.value != Link.READY) return false
        synchronized(queue) {
            if (queue.size >= MAX_QUEUE) return false
            queue.add(wire)
        }
        main.post { pump() }
        return true
    }

    fun pending(): Int = synchronized(queue) { queue.size }

    private fun pump() = try { pumpOnce() } catch (e: SecurityException) {
        RideHub.log("WRITE failed: Bluetooth permission missing"); synchronized(queue) { queue.clear(); busy = false }
    } catch (e: Exception) {
        RideHub.log("WRITE failed: ${e.javaClass.simpleName}"); synchronized(queue) { busy = false }
    }

    private fun pumpOnce() {
        val g = gatt ?: return
        val c = writeChar ?: return
        val next = synchronized(queue) {
            if (busy) null else queue.poll()?.also { busy = true }
        } ?: return
        RideHub.logTx(next)
        lastWriteAt = System.currentTimeMillis()
        lastWriteKind = if (next.size > 1) "%02X %02X".format(next[0].toInt() and 0xFF, next[1].toInt() and 0xFF) else "?"
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, next, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == android.bluetooth.BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            c.value = next
            @Suppress("DEPRECATION")
            g.writeCharacteristic(c)
        }
        if (!ok) {
            RideHub.log("WRITE could not start")
            synchronized(queue) { busy = false }
            main.postDelayed({ pump() }, 200)
        } else {
            // safety net if the stack never calls back for this write
            val seq = ++writeSeq
            main.postDelayed({
                synchronized(queue) { if (busy && writeSeq == seq) busy = false }
                pump()
            }, 1500)
        }
    }
}
