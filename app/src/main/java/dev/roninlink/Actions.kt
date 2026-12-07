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
            RideHub.log("NAV to ${place.name} (${state(c)})")
            RideService.instance?.expectNav(place.name)
            if (needsWake(c)) WakeActivity.launch(c, i, "Maps") else { c.startActivity(i); true }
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

    /** Screen off or lock screen showing: start through [WakeActivity]. */
    fun needsWake(c: Context): Boolean {
        val km = c.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        val pm = c.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        return km.isKeyguardLocked || !pm.isInteractive
    }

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
        if (needsWake(c)) {
            // locked in a pocket: the hands-free voice search is made for headsets and works on a secure lock screen
            val hf = Intent(android.speech.RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE)
                .putExtra(android.speech.RecognizerIntent.EXTRA_SECURE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (hf.resolveActivity(c.packageManager) != null) {
                RideHub.log("ASSIST hands-free (${state(c)})")
                return WakeActivity.launch(c, hf, "assistant")
            }
        }
        for (action in listOf(Intent.ACTION_VOICE_COMMAND, Intent.ACTION_ASSIST)) {
            try {
                val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (i.resolveActivity(c.packageManager) == null) continue
                if (needsWake(c)) WakeActivity.launch(c, i, "assistant") else c.startActivity(i)
                RideHub.log("ASSIST opened ($action, ${state(c)})"); return true
            } catch (e: Exception) {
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

    // ---------- 0.17 menu items ----------

    /** Some music app is playing right now (smart menu ordering). */
    fun musicPlaying(c: Context): Boolean = sessions(c).any { it.playbackState?.state == PlaybackState.STATE_PLAYING }

    fun canAnswer(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED

    /** Answer the ringing call (I11). Needs "Answer phone calls". */
    @Suppress("DEPRECATION")
    fun answerCall(c: Context): Boolean {
        if (!canAnswer(c)) { RideHub.log("ANSWER permission missing"); return false }
        return runCatching { (c.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).acceptRingingCall(); RideHub.log("CALL answered from the bike"); true }
            .getOrElse { RideHub.log("ANSWER failed: ${it.javaClass.simpleName}"); false }
    }

    /** Reject the ringing call (I11). Same permission. */
    @Suppress("DEPRECATION")
    fun rejectCall(c: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 28) { RideHub.log("REJECT needs Android 9"); return false }
        if (!canAnswer(c)) { RideHub.log("REJECT permission missing"); return false }
        return runCatching { (c.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).endCall().also { RideHub.log("CALL rejected from the bike ($it)") } }
            .getOrElse { RideHub.log("REJECT failed: ${it.javaClass.simpleName}"); false }
    }

    /** Maps' "Exit navigation" button on its notification, kept by [NotificationReader]. */
    @Volatile var mapsExit: android.app.PendingIntent? = null

    /** Stop Google Maps navigation (I2) by pressing the Exit button of its notification. */
    fun stopNav(): Boolean {
        val pi = mapsExit ?: run { RideHub.log("STOP NAV: Maps shows no exit button"); return false }
        return runCatching { pi.send(); RideHub.log("STOP NAV sent to Maps"); true }
            .getOrElse { RideHub.log("STOP NAV failed: ${it.javaClass.simpleName}"); false }
    }

    /** Turn-by-turn to the nearest petrol pump (I4), two-wheeler mode; Maps picks the closest match. */
    fun nearestFuel(c: Context): Boolean {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode("petrol pump")}&mode=l"))
            .setPackage(MapsParser.MAPS_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { RideHub.log("FUEL nav to nearest petrol pump (${state(c)})"); if (needsWake(c)) WakeActivity.launch(c, i, "Maps") else { c.startActivity(i); true } }
        catch (e: Exception) { RideHub.log("FUEL could not start Maps: ${e.javaClass.simpleName}"); false }
    }

    fun canLocate(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Last known phone position (no fresh fix: no wait, no battery), or null without permission. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun lastLocation(c: Context): android.location.Location? = if (!canLocate(c)) null else runCatching {
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
        lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
    }.getOrNull()

    /** Who SHARE ETA texts: the chosen favourite, else the first one. */
    fun shareEtaContact(c: Context): Prefs.Entry? {
        val favs = Prefs.favourites(c)
        return favs.firstOrNull { it.value == Prefs.shareEtaTo(c) } ?: favs.firstOrNull()
    }

    /** SMS "On my way, arriving about 8:42 (12 min, 6.2 km left). I am here: maps link" (I3). Blocking: off the main thread. */
    fun shareEta(c: Context, etaMin: Int?, remainingM: Int?): Boolean {
        val who = shareEtaContact(c) ?: run { RideHub.log("SHARE ETA: no favourite contact"); return false }
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            RideHub.log("SHARE ETA: SMS permission missing"); return false
        }
        val parts = mutableListOf("On my way (riding)")
        if (etaMin != null) {
            val at = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MINUTE, etaMin) }
            parts[0] += ", arriving about " + java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(at.time) +
                " ($etaMin min" + (remainingM?.let { ", %.1f km left".format(it / 1000.0) } ?: "") + ")"
        }
        lastLocation(c)?.let { parts += "I am here: https://maps.google.com/?q=%.5f,%.5f".format(java.util.Locale.US, it.latitude, it.longitude) }
        val text = parts.joinToString(". ") + ". Sent by RoninLink."
        return runCatching {
            val sms = if (android.os.Build.VERSION.SDK_INT >= 31) c.getSystemService(android.telephony.SmsManager::class.java)
                else @Suppress("DEPRECATION") android.telephony.SmsManager.getDefault()
            sms.sendMultipartTextMessage(who.value, null, sms.divideMessage(text), null, null)
            RideHub.log("SHARE ETA sent to ${who.name.ifBlank { "favourite" }} (eta=${etaMin ?: "-"} location=${parts.size > 1})")
            true
        }.getOrElse { RideHub.log("SHARE ETA failed: ${it.javaClass.simpleName}"); false }
    }
}
