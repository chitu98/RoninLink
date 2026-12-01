package dev.roninlink

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.roninlink.protocol.MapsParser
import dev.roninlink.protocol.RoninTx

/** Reads Google Maps turn-by-turn and incoming-call notifications. Nothing leaves the phone. */
class NotificationReader : NotificationListenerService() {

    private var lastMapsLine: String? = null
    private var mapsKey: String? = null
    private val announcedCalls = mutableSetOf<String>()

    override fun onListenerConnected() {
        RideHub.init(this)
        RideHub.log("NOTIF listener connected")
    }

    /**
     * Counts for the cluster's number displays: missed calls (dialer notifications, "3 missed calls" counts as 3)
     * and unread messages (message notifications, one per conversation). Sends a status update when they change.
     */
    private fun recount() {
        val all = runCatching { activeNotifications }.getOrNull() ?: return
        var missed = 0
        var unread = 0
        for (s in all) {
            val n = s.notification ?: continue
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val isMissed = (Build.VERSION.SDK_INT >= 29 && n.category == Notification.CATEGORY_MISSED_CALL) ||
                title.contains("missed call", ignoreCase = true)
            when {
                isMissed -> missed += Regex("(\\d+)\\s+missed", RegexOption.IGNORE_CASE).find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                n.category == Notification.CATEGORY_MESSAGE && !s.isOngoing -> unread++
            }
        }
        if (missed > RideHub.phoneMissed.value) RideService.instance?.onMissedCall()
        if (missed != RideHub.phoneMissed.value || unread != RideHub.phoneUnread.value) {
            RideHub.phoneMissed.value = missed
            RideHub.phoneUnread.value = unread
            RideHub.log("COUNTS missed=$missed unread=$unread")
            RideService.instance?.sendStatus()
        }
    }

    private var lastTrack: String? = null

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != MapsParser.MAPS_PACKAGE) recount()
        // music: a media-style notification (has a media session); flash the title when it changes
        sbn.notification?.let { n ->
            if (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) || n.category == Notification.CATEGORY_TRANSPORT) {
                val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                val artist = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                if (!title.isNullOrBlank() && title != lastTrack) {
                    lastTrack = title
                    RideService.instance?.onTrack(title, artist)
                }
            }
        }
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
            if (line != lastMapsLine) {
                // the arrow picture's fingerprint: lets us map turns Maps only shows as an icon
                RideHub.log("$line icon=${iconHash(n)}")
                lastMapsLine = line
                if (RideHub.verbose.value) {
                    val all = x.keySet().sorted().joinToString(" ") { k -> "$k=[${x.get(k)}]" }
                    RideHub.debug("MAPS extras $all category=${n.category} ongoing=${sbn.isOngoing} id=${sbn.id}")
                }
            }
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
                // English part only ("まぁ Maa" -> "Maa"); all-Japanese names are transliterated instead
                val shown = RoninTx.englishOnly(title).ifBlank { RoninTx.englishOnly(latin(title)) }.ifBlank { "CALL" }
                RideService.instance?.sendCaller(shown)
            }
        }
    }

    /** Names in other scripts to Latin letters the cluster can show (まぁ -> maa). Android 10+. */
    private fun latin(s: String): String {
        if (s.all { it.code < 0x80 } || android.os.Build.VERSION.SDK_INT < 29) return s
        return runCatching {
            android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII").transliterate(s)
        }.getOrDefault(s)
    }

    /** Short hash of the notification's large icon pixels (the turn arrow in Maps), or "none". */
    private fun iconHash(n: Notification): String = runCatching {
        val d = n.getLargeIcon()?.loadDrawable(this) ?: return "none"
        val bmp = android.graphics.Bitmap.createBitmap(24, 24, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        d.setBounds(0, 0, 24, 24); d.draw(canvas)
        val px = IntArray(24 * 24); bmp.getPixels(px, 0, 24, 0, 0, 24, 24)
        bmp.recycle()
        "#%08x".format(px.contentHashCode())
    }.getOrElse { "err" }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName != MapsParser.MAPS_PACKAGE) recount()
        if (sbn.key == mapsKey) {
            mapsKey = null
            lastMapsLine = null
            RideHub.nav.value = null
            RideHub.log("NAV ended")
        }
        if (announcedCalls.remove(sbn.key)) RideService.instance?.callEnded()
    }
}
