package dev.roninlink

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.net.Uri
import android.os.SystemClock
import android.telecom.TelecomManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import dev.roninlink.protocol.MapsParser

/** Things the app can do on the phone, for the i-button, the intercom button and the Lab. */
object Actions {
    const val ACTION_NAV_HOME = "dev.roninlink.NAV_HOME"

    /**
     * Start Google Maps turn-by-turn to the saved home, in two-wheeler mode.
     * Returns false when no home is set or Maps is missing.
     */
    fun navigateHome(c: Context): Boolean {
        val place = Prefs.places(c).firstOrNull()
        if (place == null) { RideHub.log("HOME not set"); return false }
        return navigateTo(c, place)
    }

    /** Google Maps turn-by-turn to a saved place, two-wheeler mode. Logs the place name only. */
    fun navigateTo(c: Context, place: Prefs.Entry): Boolean {
        val uri = Uri.parse("google.navigation:q=${Uri.encode(place.value)}&mode=l")   // l = two-wheeler
        val i = Intent(Intent.ACTION_VIEW, uri).setPackage(MapsParser.MAPS_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            c.startActivity(i); RideHub.log("NAV to ${place.name} started (${state(c)})"); true
        } catch (e: Exception) {
            RideHub.log("HOME could not start Maps: ${e.javaClass.simpleName}"); false
        }
    }

    /** Media key to whatever app is playing (Spotify, YouTube Music, …). No permission needed. */
    fun media(c: Context, keyCode: Int): Boolean {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val t = SystemClock.uptimeMillis()
        return runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, keyCode, 0))
            RideHub.log("MUSIC key ${KeyEvent.keyCodeToString(keyCode)} sent (playing: ${am.isMusicActive})")
            true
        }.getOrElse { RideHub.log("MUSIC key failed: ${it.message}"); false }
    }

    /**
     * The phone's voice assistant. Android may block opening it from the background on newer versions; the log
     * says so and the rider hears it.
     */
    /** "Display over other apps": without it Android silently drops activity starts from the background. */
    fun canOpenFromBackground(c: Context) = android.provider.Settings.canDrawOverlays(c)

    private fun state(c: Context): String {
        val km = c.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        val pm = c.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        return "overlay=${canOpenFromBackground(c)} locked=${km.isKeyguardLocked} screen=${pm.isInteractive} fg=${RideHub.appVisible}"
    }

    fun assistant(c: Context): Boolean {
        if (!canOpenFromBackground(c) && !RideHub.appVisible) {
            RideHub.log("ASSIST not allowed from background (${state(c)})")
            return false
        }
        for (action in listOf(Intent.ACTION_VOICE_COMMAND, Intent.ACTION_ASSIST)) {
            try {
                c.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                RideHub.log("ASSIST opened ($action, ${state(c)})"); return true
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: Exception) {
                RideHub.log("ASSIST blocked: ${e.javaClass.simpleName}"); return false
            }
        }
        RideHub.log("ASSIST no assistant app"); return false
    }

    fun canCall(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** When the app last placed a call: its notification must not show as a caller on the cluster. */
    @Volatile var lastCallAt = 0L

    /** Call a favourite contact (set on the Ride tab). Needs the "Phone calls" permission. */
    fun call(c: Context, who: Prefs.Entry): Boolean {
        if (!canCall(c)) { RideHub.log("CALL permission missing"); return false }
        return runCatching {
            lastCallAt = System.currentTimeMillis()
            (c.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).placeCall(Uri.fromParts("tel", who.value, null), null)
            RideHub.log("CALL favourite ${who.name.ifBlank { "contact" }}")   // never log the number
            true
        }.getOrElse { RideHub.log("CALL failed: ${it.javaClass.simpleName}"); false }
    }

    private fun sessions(c: Context): List<MediaController> = runCatching {
        (c.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)
            .getActiveSessions(ComponentName(c, NotificationReader::class.java))
    }.getOrElse { RideHub.log("MUSIC sessions not readable: ${it.javaClass.simpleName}"); emptyList() }

    /**
     * Play / pause that also STARTS music when nothing has been playing (1 Dec: the plain media key did nothing
     * then). Order: pause what plays; resume the last music session; else wake the chosen (or last) music app with
     * a play button press; else open that app.
     */
    fun playPause(c: Context): Boolean {
        val list = sessions(c)
        list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }?.let {
            it.transportControls.pause(); RideHub.log("MUSIC pause ${it.packageName}"); return true
        }
        list.firstOrNull()?.let { it.transportControls.play(); RideHub.log("MUSIC play ${it.packageName} (session)"); return true }
        val pkg = Prefs.musicApp(c).ifBlank { Prefs.lastMusicApp(c) }
        if (pkg.isBlank()) { RideHub.log("MUSIC no music app known: pick one on the Ride tab"); return media(c, KeyEvent.KEYCODE_MEDIA_PLAY) }
        val t = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            c.sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(pkg).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(t, t, action, KeyEvent.KEYCODE_MEDIA_PLAY, 0)))
        }
        RideHub.log("MUSIC play button sent to $pkg")
        Handler(Looper.getMainLooper()).postDelayed({
            val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (!am.isMusicActive) {
                val open = c.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { c.startActivity(open); RideHub.log("MUSIC opened $pkg") }.onFailure { RideHub.log("MUSIC could not open $pkg: ${it.javaClass.simpleName}") }
            }
        }, 2_500)
        return true
    }

    fun nextTrack(c: Context): Boolean {
        sessions(c).firstOrNull()?.let { it.transportControls.skipToNext(); RideHub.log("MUSIC next ${it.packageName}"); return true }
        return media(c, KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    /** Apps that can play music (they accept media buttons), for the music app choice. */
    fun musicApps(c: Context): List<Pair<String, String>> = runCatching {
        val pm = c.packageManager
        pm.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON), 0).map { it.activityInfo.packageName }.distinct()
            .filter { it != c.packageName && pm.getLaunchIntentForPackage(it) != null }
            .map { it to (runCatching { pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() }.getOrDefault(it)) }
            .sortedBy { it.second.lowercase() }
    }.getOrDefault(emptyList())
}
