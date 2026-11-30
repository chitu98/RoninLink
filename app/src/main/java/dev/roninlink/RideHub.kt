package dev.roninlink

import android.content.Context
import dev.roninlink.protocol.Frame
import dev.roninlink.protocol.NavState
import dev.roninlink.protocol.Telemetry
import dev.roninlink.protocol.TxOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class Link { IDLE, SCANNING, CONNECTING, CONNECTED, READY, DISCONNECTED }

data class FoundBike(val name: String, val address: String, val rssi: Int)

/** Shared state between the service, the notification reader and the UI. */
object RideHub {
    val link = MutableStateFlow(Link.IDLE)
    val telemetry = MutableStateFlow(Telemetry())
    val nav = MutableStateFlow<NavState?>(null)
    val found = MutableStateFlow<List<FoundBike>>(emptyList())
    val tx = MutableStateFlow(TxOptions())
    /** Lab is driving the cluster: automatic nav frames pause. */
    val labBusy = MutableStateFlow(false)

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private var logDir: File? = null
    private val day = SimpleDateFormat("dd-MM-yyyy", Locale.US)
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun init(context: Context) {
        if (logDir == null) logDir = File(context.filesDir, "logs").apply { mkdirs() }
    }

    /** One line in the on-screen log and in today's file. Same format as Disha's logs ("HH:mm:ss FROM BIKE ..."). */
    @Synchronized
    fun log(line: String) {
        val now = Date()
        val full = "${clock.format(now)} $line"
        _log.update { (it + full).takeLast(400) }
        logDir?.let { dir ->
            runCatching { File(dir, "${day.format(now)}.txt").appendText(full + "\n") }
        }
    }

    fun logRx(raw: ByteArray) = log("FROM BIKE ${Frame.hex(raw)}")
    fun logTx(wire: ByteArray) = log("TO BIKE ${Frame.hex(wire)}")

    fun foundBike(b: FoundBike) = found.update { list -> (list.filter { it.address != b.address } + b).sortedByDescending { it.rssi } }

    /** Zip every log file into the cache for sharing. */
    fun exportLogs(context: Context): File? {
        val dir = logDir ?: return null
        val files = dir.listFiles()?.sortedBy { it.name } ?: return null
        if (files.isEmpty()) return null
        val outDir = File(context.cacheDir, "export").apply { mkdirs() }
        val zip = File(outDir, "RoninLink-logs-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            for (f in files) {
                z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
            z.putNextEntry(ZipEntry("device.txt"))
            z.write(("${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} Android ${android.os.Build.VERSION.RELEASE}\n" +
                "app ${BuildInfo.VERSION}\n").toByteArray())
            z.closeEntry()
        }
        return zip
    }

    fun clearLogs() {
        logDir?.listFiles()?.forEach { it.delete() }
        _log.value = emptyList()
    }
}

object BuildInfo { const val VERSION = "0.1.0" }
