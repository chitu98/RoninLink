package dev.roninlink

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.roninlink.protocol.MapsParser

/** Reads Google Maps turn-by-turn and incoming-call notifications. Nothing leaves the phone. */
class NotificationReader : NotificationListenerService() {

    private var lastMapsLine: String? = null
    private var mapsKey: String? = null
    private val announcedCalls = mutableSetOf<String>()

    override fun onListenerConnected() {
        RideHub.init(this)
        RideHub.log("NOTIF listener connected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val x = n.extras
        val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = x.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val sub = x.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val big = x.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()

        if (sbn.packageName == MapsParser.MAPS_PACKAGE) {
            val isNav = n.category == Notification.CATEGORY_NAVIGATION || sbn.isOngoing
            if (!isNav) return
            val line = "MAPS title=[${title.orEmpty()}] text=[${text.orEmpty()}] sub=[${sub.orEmpty()}] big=[${big.orEmpty()}]"
            if (line != lastMapsLine) { RideHub.log(line); lastMapsLine = line }
            mapsKey = sbn.key
            val parsed = MapsParser.parse(title, text, sub ?: big, previous = RideHub.nav.value)
            if (parsed != null) {
                if (parsed != RideHub.nav.value) {
                    RideHub.log("NAV ${parsed.maneuver} dist=${parsed.distanceM} eta=${parsed.etaMin} stage=${parsed.stage()}")
                }
                RideHub.nav.value = parsed
            }
            return
        }

        if (n.category == Notification.CATEGORY_CALL && title != null && sbn.key !in announcedCalls) {
            val incoming = n.fullScreenIntent != null || (text ?: "").contains("incoming", ignoreCase = true)
            if (incoming) {
                announcedCalls += sbn.key
                RideHub.log("CALL $title")
                RideService.instance?.sendCaller(title)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key == mapsKey) {
            mapsKey = null
            lastMapsLine = null
            RideHub.nav.value = null
            RideHub.log("NAV ended")
        }
        announcedCalls.remove(sbn.key)
    }
}
