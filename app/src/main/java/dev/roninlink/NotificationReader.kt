package dev.roninlink

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.roninlink.protocol.MapsParser
import dev.roninlink.protocol.RoninTx

/** Reads Google Maps turn-by-turn and incoming-call notifications. Nothing leaves the phone. */
class NotificationReader : NotificationListenerService() {
    companion object {
        /** Maps' street field in the Android 16 notification ("Trinity Church Rd", "towards Brigade Cross Rd"). */
        const val KEY_STREET = "android.ongoingActivityNoti.secondaryInfo"
    }

    private var lastMapsLine: String? = null
    private var mapsKey: String? = null
    private var lastMapsActions: String? = null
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

    // 0.22.7: an unexpected notification layout is logged, never a crash
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        runCatching { onNotificationPostedSafe(sbn) }.onFailure { RideHub.log("NOTIF read failed: ${it.javaClass.simpleName}") }
    }

    private fun onNotificationPostedSafe(sbn: StatusBarNotification) {
        if (sbn.packageName != MapsParser.MAPS_PACKAGE) recount()
        // music: a media-style notification (has a media session); flash the title when it changes
        sbn.notification?.let { n ->
            if (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) || n.category == Notification.CATEGORY_TRANSPORT) {
                val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                val artist = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                Prefs.setLastMusicApp(this, sbn.packageName)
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
            // Android 16 "progress" notification: Maps' own street field and metres travelled / route length
            val streetHint = x.getCharSequence(KEY_STREET)?.toString()
            val progress = x.getInt(Notification.EXTRA_PROGRESS, -1)
            val progressMax = x.getInt(Notification.EXTRA_PROGRESS_MAX, -1)
            val remaining = if (progressMax > 0 && progress in 0..progressMax) progressMax - progress else null
            val bigFp = fingerprint(n.getLargeIcon())
            val line = "MAPS title=[${title.orEmpty()}] text=[${text.orEmpty()}] sub=[${sub.orEmpty()}] big=[${big.orEmpty()}]"
            if (line != lastMapsLine) {
                // the arrow picture's fingerprint: maps turns Maps only shows as an icon (config.json iconManeuvers)
                RideHub.log("$line icon=${bigFp?.first ?: "none"} street=[${streetHint.orEmpty()}] left=${remaining ?: "-"}")
                lastMapsLine = line
                if (title?.startsWith("Rerouting", ignoreCase = true) == true) RideService.instance?.flashText("REROUTING", 4, dev.roninlink.protocol.LineArbiter.Priority.ALERT)
                val step = MapsParser.clean(title.orEmpty()).replace(Regex("""^[\d.,]+\s*k?m\s*·\s*"""), "")
                if (step != lastStep) {
                    // once per step: full pictures (16x16) of the main, chip and second icons, to learn a "then" turn
                    lastStep = step
                    val chip = fingerprint(iconExtra(x, "android.ongoingActivityNoti.chipIcon"))
                    val second = fingerprint(iconExtra(x, "android.ongoingActivityNoti.secondIcon"))
                    RideHub.log("ICON big=${bigFp?.first} chip=${chip?.first} second=${second?.first} | ${bigFp?.second} | ${second?.second}")
                }
                if (RideHub.verbose.value) {
                    @Suppress("DEPRECATION")
                    val all = x.keySet().sorted().joinToString(" ") { k ->
                        val v = x.get(k)
                        val shown = if (v is java.util.ArrayList<*>) v.joinToString(";", "[", "]") { b ->
                            (b as? android.os.Bundle)?.let { bb -> bb.keySet().joinToString(",") { kk -> "$kk=${bb.get(kk)}" } } ?: b.toString()
                        } else v.toString()
                        "$k=[$shown]"
                    }
                    RideHub.debug("MAPS extras $all category=${n.category} ongoing=${sbn.isOngoing} id=${sbn.id}")
                }
            }
            mapsKey = sbn.key
            // Maps' "Exit navigation" button, for the i-menu STOP NAV
            val acts = n.actions.orEmpty()
            val titles = acts.joinToString(",") { it.title?.toString().orEmpty() }
            if (titles != lastMapsActions) { lastMapsActions = titles; RideHub.log("MAPS actions [$titles]") }
            acts.firstOrNull { a -> Regex("exit|stop|end|close|quit", RegexOption.IGNORE_CASE).containsMatchIn(a.title?.toString().orEmpty()) }
                ?.let { Actions.mapsExit = it.actionIntent }
            var parsed = MapsParser.parse(title, text, sub ?: big, previous = RideHub.nav.value, streetHint = streetHint, remainingM = remaining)
            // a known Maps arrow picture wins over the text (roundabout exits, U-turn direction, …)
            val iconTurn = bigFp?.first?.let { RideHub.config.value.iconManeuvers[it] }
                ?.let { name -> runCatching { dev.roninlink.protocol.Maneuver.valueOf(name) }.getOrNull() }
            if (parsed != null && iconTurn != null && iconTurn != parsed.maneuver) parsed = parsed.copy(maneuver = iconTurn)
            if (parsed != null) {
                if (parsed != RideHub.nav.value) {
                    RideHub.log("NAV ${parsed.maneuver} dist=${parsed.distanceM} eta=${parsed.etaMin} stage=${parsed.stage()}")
                }
                RideHub.nav.value = parsed
            }
            return
        }

        if (n.category == Notification.CATEGORY_CALL && title != null && sbn.key !in announcedCalls) {
            // Only incoming calls: the cluster treats every caller frame as an incoming call and marks it missed when
            // nobody answers on the bike (rider's own calls to Dad and Maa left a missed-call mark, 2 Dec 2026).
            val callType = n.extras.getInt("android.callType", 0)            // CallStyle: 1 incoming, 2 ongoing, 3 screening
            val outgoingText = Regex("dialling|dialing|calling|outgoing|ongoing", RegexOption.IGNORE_CASE).containsMatchIn(text ?: "")
            val incoming = when {
                System.currentTimeMillis() - Actions.lastCallAt < 60_000 -> false
                callType == 1 -> true
                callType != 0 -> false
                outgoingText -> false
                else -> n.fullScreenIntent != null || (text ?: "").contains("incoming", ignoreCase = true)
            }
            if (!incoming) { announcedCalls += sbn.key; RideHub.log("CALL outgoing or ongoing: not shown (type $callType)") }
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

    private var lastStep: String? = null

    private fun iconExtra(x: android.os.Bundle, key: String): android.graphics.drawable.Icon? = runCatching {
        @Suppress("DEPRECATION") (x.get(key) as? android.graphics.drawable.Icon)
    }.getOrNull()

    /**
     * An icon as a 16x16 black/white picture: (8-hex CRC used as the key in config.json, 64-hex picture so the
     * arrow can be drawn back from the log). Replaces the old weak hash, which gave "slight right" and
     * "roundabout straight" the same value (1 Dec 2026).
     */
    private fun fingerprint(icon: android.graphics.drawable.Icon?): Pair<String, String>? = runCatching {
        val d = icon?.loadDrawable(this) ?: return null
        val size = 16
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size); d.draw(android.graphics.Canvas(bmp))
        val px = IntArray(size * size); bmp.getPixels(px, 0, size, 0, 0, size, size); bmp.recycle()
        val bits = java.util.BitSet(size * size)
        px.forEachIndexed { i, c ->
            val a = c ushr 24
            if (a > 127) bits.set(i)   // shape only: Maps draws the arrow tinted on transparent
        }
        val bytes = ByteArray(size * size / 8) { b -> (0 until 8).fold(0) { acc, k -> if (bits[b * 8 + k]) acc or (0x80 ushr k) else acc }.toByte() }
        val crc = java.util.zip.CRC32().apply { update(bytes) }.value
        "%08x".format(crc) to bytes.joinToString("") { "%02x".format(it) }
    }.getOrNull()

    // 0.22.7: an unexpected notification layout is logged, never a crash
    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        runCatching { onNotificationRemovedSafe(sbn) }.onFailure { RideHub.log("NOTIF read failed: ${it.javaClass.simpleName}") }
    }

    private fun onNotificationRemovedSafe(sbn: StatusBarNotification) {
        if (sbn.packageName != MapsParser.MAPS_PACKAGE) recount()
        if (sbn.key == mapsKey) {
            mapsKey = null
            lastMapsLine = null
            lastStep = null
            RideHub.nav.value = null
            Actions.mapsExit = null; lastMapsActions = null
            RideHub.log("NAV ended")
        }
        if (announcedCalls.remove(sbn.key)) RideService.instance?.callEnded()
    }
}
