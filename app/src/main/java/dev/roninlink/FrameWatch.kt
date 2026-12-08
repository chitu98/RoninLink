package dev.roninlink

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window

/**
 * 0.24.0 (rider 8 Dec 2026: "more UI fluidity, 120 Hz"): asks the phone for its top refresh rate while the app is on
 * screen, and logs how smooth each screen was ("FRAMES Ride/fuel 812 frames at 120 Hz, 1.8% slow, worst 34 ms"), so the
 * next fixes are based on numbers. Everything is guarded: a failure here only costs the log line.
 */
object FrameWatch {
    /** Screen name for the log: tab, plus the page opened inside it ("Ride/fuel", "Settings/Voice"). */
    @Volatile var tab = "Ride"
    /** Page open inside each tab (tab -> page, "" = the tab itself). */
    val pages = java.util.concurrent.ConcurrentHashMap<String, String>()

    private var listener: Window.OnFrameMetricsAvailableListener? = null
    private var frames = 0; private var slow = 0; private var worstNs = 0L; private var since = 0L
    private var hz = 60f
    private var shown = ""
    private var asked = false
    private val main = Handler(Looper.getMainLooper())

    private fun name() = pages[tab].orEmpty().let { if (it.isBlank()) tab else "$tab/$it" }

    /** Highest refresh rate at the current resolution (120 Hz on the S23), only while this window is visible. */
    fun topRefresh(a: Activity) = runCatching {
        @Suppress("DEPRECATION")
        val d = if (Build.VERSION.SDK_INT >= 30) a.display ?: return@runCatching else a.windowManager.defaultDisplay
        val cur = d.mode
        val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return@runCatching
        a.window.attributes = a.window.attributes.apply { preferredDisplayModeId = best.modeId }
        hz = best.refreshRate
        if (!asked) { asked = true; RideHub.log("DISPLAY asked for %.0f Hz (modes %s)".format(best.refreshRate, d.supportedModes.map { "%.0f".format(it.refreshRate) }.distinct().joinToString("/"))) }
    }.onFailure { RideHub.log("DISPLAY refresh rate not set: ${it.message}") }

    fun start(a: Activity) = runCatching {
        if (listener != null) return@runCatching
        reset()
        val l = Window.OnFrameMetricsAvailableListener { _, m, _ ->
            runCatching {
                if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@runCatching
                val ns = m.getMetric(FrameMetrics.TOTAL_DURATION)
                val budget = (1_000_000_000L / hz.coerceAtLeast(30f)).toLong()
                val n = name()
                if (n != shown) { flush(); shown = n }
                frames++
                if (ns > budget * 3 / 2) slow++
                if (ns > worstNs) worstNs = ns
                if (System.currentTimeMillis() - since >= 60_000) flush()
            }
        }
        a.window.addOnFrameMetricsAvailableListener(l, main)
        listener = l
    }.onFailure { RideHub.log("FRAMES watch not started: ${it.message}") }

    fun stop(a: Activity) = runCatching {
        listener?.let { a.window.removeOnFrameMetricsAvailableListener(it) }
        listener = null
        flush()
    }

    /** One line per screen and minute; screens with only a few frames (nothing moved) are not logged. */
    private fun flush() {
        if (frames >= 30) RideHub.log("FRAMES %s %d frames at %.0f Hz, %.1f%% slow, worst %d ms".format(
            shown.ifBlank { name() }, frames, hz, slow * 100.0 / frames, worstNs / 1_000_000))
        reset()
    }

    private fun reset() { frames = 0; slow = 0; worstNs = 0; since = System.currentTimeMillis() }
}
