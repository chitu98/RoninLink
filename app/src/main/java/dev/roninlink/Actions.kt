package dev.roninlink

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.roninlink.protocol.MapsParser

/** Things the app can do on the phone. Kept in one place so a bike-button gesture can call them later. */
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
        } catch (e: ActivityNotFoundException) {
            RideHub.log("HOME Google Maps not found"); false
        }
    }
}
