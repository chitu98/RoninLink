package dev.roninlink

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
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
        val home = Prefs.home(c)
        if (home.isBlank()) { RideHub.log("HOME not set"); return false }
        val uri = Uri.parse("google.navigation:q=${Uri.encode(home)}&mode=l")   // l = two-wheeler
        val i = Intent(Intent.ACTION_VIEW, uri).setPackage(MapsParser.MAPS_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            c.startActivity(i); RideHub.log("HOME navigation started"); true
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
    fun assistant(c: Context): Boolean {
        for (action in listOf(Intent.ACTION_VOICE_COMMAND, Intent.ACTION_ASSIST)) {
            try {
                c.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                RideHub.log("ASSIST opened ($action)"); return true
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: Exception) {
                RideHub.log("ASSIST blocked: ${e.javaClass.simpleName}"); return false
            }
        }
        RideHub.log("ASSIST no assistant app"); return false
    }

    fun canCall(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** Call the favourite contact (set on the Ride tab). Needs the "Phone calls" permission. */
    fun callFavourite(c: Context): Boolean {
        val number = Prefs.favNumber(c)
        if (number.isBlank()) { RideHub.log("CALL no favourite set"); return false }
        if (!canCall(c)) { RideHub.log("CALL permission missing"); return false }
        return runCatching {
            (c.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).placeCall(Uri.fromParts("tel", number, null), null)
            RideHub.log("CALL favourite ${Prefs.favName(c).ifBlank { "contact" }}")   // never log the number
            true
        }.getOrElse { RideHub.log("CALL failed: ${it.javaClass.simpleName}"); false }
    }
}
