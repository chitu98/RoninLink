package dev.roninlink

import android.content.Context
import dev.roninlink.protocol.ClusterSlots

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("ronin", Context.MODE_PRIVATE)
    /** Generic on/off value for [SettingsRegistry] options (same storage as the named getters). */
    fun bool(c: Context, key: String, default: Boolean) = p(c).getBoolean(key, default)
    fun setBool(c: Context, key: String, v: Boolean) = p(c).edit().putBoolean(key, v).apply()
    fun str(c: Context, key: String, default: String = ""): String = p(c).getString(key, default) ?: default
    fun setStr(c: Context, key: String, v: String) = p(c).edit().putString(key, v).apply()

    fun address(c: Context): String? = p(c).getString("address", null)
    fun bikeName(c: Context): String? = p(c).getString("bikeName", null)
    fun saveBike(c: Context, name: String, address: String) =
        p(c).edit().putString("address", address).putString("bikeName", name).apply()
    fun forgetBike(c: Context) = p(c).edit().remove("address").remove("bikeName").apply()

    fun riderName(c: Context): String = p(c).getString("rider", "") ?: ""
    fun setRiderName(c: Context, v: String) = p(c).edit().putString("rider", v).apply()

    /** Home for "Navigate home": an address, place name, plus code or "lat,lng". */
    fun home(c: Context): String = p(c).getString("home", "") ?: ""
    fun setHome(c: Context, v: String) = p(c).edit().putString("home", v.trim()).apply()

    fun revBest(c: Context): Int = p(c).getInt("revBest", 0)
    fun setRevBest(c: Context, v: Int) = p(c).edit().putInt("revBest", v).apply()

    /** Live share: private repo "owner/name" and a fine-grained token for that repo only. Never exported. */
    fun shareRepo(c: Context): String = p(c).getString("shareRepo", "chitu98/RoninLink-logs") ?: ""
    fun setShareRepo(c: Context, v: String) = p(c).edit().putString("shareRepo", v.trim()).apply()
    fun shareToken(c: Context): String = p(c).getString("shareToken", "") ?: ""
    fun setShareToken(c: Context, v: String) = p(c).edit().putString("shareToken", v.trim()).apply()
    /** Menu slots (0.22.6): four slot kinds, see protocol.MenuSlots. */
    fun menuSlots(c: Context): List<String> = p(c).getString("menuSlots", null)?.split(',')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
        ?: dev.roninlink.protocol.MenuSlots.DEFAULT
    fun setMenuSlots(c: Context, v: List<String>) = p(c).edit().putString("menuSlots", v.joinToString(",")).apply()
    /** Hour from which the PLACE slot shows Home instead of Work. */
    fun placeSwitchHour(c: Context): Int = p(c).getInt("placeSwitchHour", 14)
    fun setPlaceSwitchHour(c: Context, v: Int) = p(c).edit().putInt("placeSwitchHour", v).apply()
    /** Minutes without the bike before the app stops looking; 0 = never (0.22.6). */
    fun stopLookingMin(c: Context): Int = p(c).getInt("stopLookingMin", 3)
    fun setStopLookingMin(c: Context, v: Int) = p(c).edit().putInt("stopLookingMin", v).apply()
    /** Share live upload interval: "AUTO" or seconds (0.22.4). */
    fun shareEvery(c: Context): String = p(c).getString("shareEvery", "AUTO") ?: "AUTO"
    fun setShareEvery(c: Context, v: String) = p(c).edit().putString("shareEvery", v).apply()

    // Cluster number displays and icons (see ClusterSlots)
    fun slotMissed(c: Context) = runCatching { ClusterSlots.Source.valueOf(p(c).getString("slotMissed", "OFF")!!) }.getOrDefault(ClusterSlots.Source.OFF)
    fun setSlotMissed(c: Context, v: ClusterSlots.Source) = p(c).edit().putString("slotMissed", v.name).apply()
    fun slotMsg(c: Context) = runCatching { ClusterSlots.Source.valueOf(p(c).getString("slotMsg", "OFF")!!) }.getOrDefault(ClusterSlots.Source.OFF)
    fun setSlotMsg(c: Context, v: ClusterSlots.Source) = p(c).edit().putString("slotMsg", v.name).apply()
    /** Status frame byte that feeds each number display; -1 = not identified yet (then nothing is sent there). */
    fun missedByte(c: Context): Int = p(c).getInt("missedByte", -1)
    fun msgByte(c: Context): Int = p(c).getInt("msgByte", -1)
    fun setSlotBytes(c: Context, missed: Int, msg: Int) = p(c).edit().putInt("missedByte", missed).putInt("msgByte", msg).apply()
    fun signalSource(c: Context) = runCatching { ClusterSlots.SignalSource.valueOf(p(c).getString("signalSrc", "PHONE")!!) }.getOrDefault(ClusterSlots.SignalSource.PHONE)
    fun setSignalSource(c: Context, v: ClusterSlots.SignalSource) = p(c).edit().putString("signalSrc", v.name).apply()
    fun batterySource(c: Context) = runCatching { ClusterSlots.BatterySource.valueOf(p(c).getString("batterySrc", "PHONE")!!) }.getOrDefault(ClusterSlots.BatterySource.PHONE)
    fun setBatterySource(c: Context, v: ClusterSlots.BatterySource) = p(c).edit().putString("batterySrc", v.name).apply()

    fun lastConnectedAt(c: Context): Long = p(c).getLong("lastConnectedAt", 0L)
    fun setLastConnectedAt(c: Context, v: Long) = p(c).edit().putLong("lastConnectedAt", v).apply()

    /** Petrol price for ride cost, rupees per litre. */
    fun petrolPrice(c: Context): Double = p(c).getString("petrol", "103.0")?.toDoubleOrNull() ?: 103.0
    fun setPetrolPrice(c: Context, v: Double) = p(c).edit().putString("petrol", v.toString()).apply()

    /** Ride tab card order (ids); unknown ids are dropped and new cards go at the end. */
    fun cardOrder(c: Context, all: List<String>): List<String> {
        val saved = p(c).getString("cardOrder", "")!!.split(',').filter { it in all }
        return saved + all.filter { it !in saved }
    }
    fun setCardOrder(c: Context, v: List<String>) = p(c).edit().putString("cardOrder", v.joinToString(",")).apply()
    /** Card order per tab or page (0.21: every tab's cards can be dragged). New cards are added at the end. */
    fun cardOrderFor(c: Context, page: String, all: List<String>): List<String> {
        val saved = p(c).getString("cardOrder_$page", "")!!.split(',').filter { it in all }
        return saved + all.filter { it !in saved }
    }
    fun setCardOrderFor(c: Context, page: String, v: List<String>) = p(c).edit().putString("cardOrder_$page", v.joinToString(",")).apply()

    /** Lab tests the rider moved to Done or deleted (ids). */
    fun testsDone(c: Context): Set<String> = p(c).getStringSet("testsDone", emptySet())!!.toSet()
    fun setTestsDone(c: Context, v: Set<String>) = p(c).edit().putStringSet("testsDone", v).apply()
    fun testsDeleted(c: Context): Set<String> = p(c).getStringSet("testsDeleted", emptySet())!!.toSet()
    fun setTestsDeleted(c: Context, v: Set<String>) = p(c).edit().putStringSet("testsDeleted", v).apply()

    /** Version whose release notes were last shown. */
    fun notesSeen(c: Context): String = p(c).getString("notesSeen", "") ?: ""
    fun setNotesSeen(c: Context, v: String) = p(c).edit().putString("notesSeen", v).apply()

    /** Last odometer reading seen from the bike, km (null before the first connection). */
    fun lastOdo(c: Context): Double? = p(c).getString("lastOdo", null)?.toDoubleOrNull()
    fun setLastOdo(c: Context, v: Double) = p(c).edit().putString("lastOdo", v.toString()).apply()

    /** Fuel type typed at the last fill-up (Petrol, Power, E20…), offered again next time. */
    fun fuelType(c: Context): String = p(c).getString("fuelType", "Petrol") ?: "Petrol"
    fun setFuelType(c: Context, v: String) = p(c).edit().putString("fuelType", v).apply()

    // Chain cleaning reminder: odometer at the last clean (-1 = start counting at the next connection)
    // Backup (0.15.1)
    fun autoBackup(c: Context) = p(c).getBoolean("autoBackup", false)
    fun setAutoBackup(c: Context, v: Boolean) = p(c).edit().putBoolean("autoBackup", v).apply()
    fun lastBackupAt(c: Context): Long = p(c).getLong("lastBackupAt", 0L)
    fun setLastBackupAt(c: Context, v: Long) = p(c).edit().putLong("lastBackupAt", v).apply()

    fun chainInterval(c: Context): Int = p(c).getInt("chainInterval", 250)
    fun setChainInterval(c: Context, v: Int) = p(c).edit().putInt("chainInterval", v).apply()
    fun chainDoneAt(c: Context): Double = p(c).getString("chainDoneAt", "-1")?.toDoubleOrNull() ?: -1.0
    fun setChainDoneAt(c: Context, odo: Double) = p(c).edit().putString("chainDoneAt", odo.toString()).apply()
    fun chainHistory(c: Context): List<String> = p(c).getString("chainHistory", "")!!.split("\n").filter { it.isNotBlank() }
    fun chainCleaned(c: Context, odo: Double) {
        val day = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date())
        val h = (chainHistory(c) + "%s at %.0f km".format(day, odo)).takeLast(20).joinToString("\n")
        p(c).edit().putString("chainDoneAt", odo.toString()).putString("chainHistory", h).apply()
    }

    // Next-build features (0.10)
    fun songOnCluster(c: Context) = p(c).getBoolean("songOnCluster", true)
    fun setSongOnCluster(c: Context, v: Boolean) = p(c).edit().putBoolean("songOnCluster", v).apply()
    fun spokenAlerts(c: Context) = p(c).getBoolean("spokenAlerts", true)
    fun setSpokenAlerts(c: Context, v: Boolean) = p(c).edit().putBoolean("spokenAlerts", v).apply()
    fun streetFlash(c: Context) = p(c).getBoolean("streetFlash", false)
    fun setStreetFlash(c: Context, v: Boolean) = p(c).edit().putBoolean("streetFlash", v).apply()
    fun autoReply(c: Context) = p(c).getBoolean("autoReply", false)
    fun setAutoReply(c: Context, v: Boolean) = p(c).edit().putBoolean("autoReply", v).apply()
    fun autoReplyText(c: Context): String = p(c).getString("autoReplyText", "Riding right now, will call you back soon. (auto-reply)")!!
    fun setAutoReplyText(c: Context, v: String) = p(c).edit().putString("autoReplyText", v).apply()

    fun verbose(c: Context): Boolean = p(c).getBoolean("verbose", false)
    fun setVerbose(c: Context, v: Boolean) = p(c).edit().putBoolean("verbose", v).apply()

    /** null in storage = follow the phone's setting. */
    fun use24h(c: Context, phoneDefault: Boolean): Boolean =
        if (p(c).contains("use24h")) p(c).getBoolean("use24h", true) else phoneDefault
    fun setUse24h(c: Context, v: Boolean) = p(c).edit().putBoolean("use24h", v).apply()

    // 0.11: navigation text line, side-icon hints, coach, brightness, i-button
    fun textMode(c: Context) = runCatching { dev.roninlink.protocol.Guidance.Mode.valueOf(p(c).getString("textMode", "CURRENT_THEN_NEXT")!!) }
        .getOrDefault(dev.roninlink.protocol.Guidance.Mode.CURRENT_THEN_NEXT)
    fun setTextMode(c: Context, v: dev.roninlink.protocol.Guidance.Mode) = p(c).edit().putString("textMode", v.name).apply()
    fun streetText(c: Context) = p(c).getBoolean("streetText", true)
    fun setStreetText(c: Context, v: Boolean) = p(c).edit().putBoolean("streetText", v).apply()
    fun sideHints(c: Context) = p(c).getBoolean("sideHints", true)
    fun setSideHints(c: Context, v: Boolean) = p(c).edit().putBoolean("sideHints", v).apply()
    fun coach(c: Context) = p(c).getBoolean("coach", false)
    fun setCoach(c: Context, v: Boolean) = p(c).edit().putBoolean("coach", v).apply()
    /** Cluster brightness 1–10 (10–100 %), 0 = leave the bike's own setting. */
    fun brightness(c: Context) = p(c).getInt("brightness", 0)
    fun setBrightness(c: Context, v: Int) = p(c).edit().putInt("brightness", v).apply()

    fun iAction(c: Context) = runCatching { IAction.valueOf(p(c).getString("iAction", "STATUS")!!).merged() }.getOrDefault(IAction.STATUS)
    fun setIAction(c: Context, v: IAction) = p(c).edit().putString("iAction", v.name).apply()
    fun mediaAction(c: Context) = runCatching { IAction.valueOf(p(c).getString("mediaAction", "OFF")!!).merged() }.getOrDefault(IAction.OFF)
    fun setMediaAction(c: Context, v: IAction) = p(c).edit().putString("mediaAction", v.name).apply()
    fun menuItems(c: Context): List<IAction> {
        // 0.17: the rider's new picks (I1–I6) are added once to a menu saved by an older version
        // 0.20: DASH, SMOOTH, REPORT added once
        if (!p(c).getBoolean("menuV20", false)) {
            p(c).getString("menuItems", null)?.let { old ->
                val add = listOf("DASH", "SMOOTH", "REPORT").filter { it !in old.split(",") }
                p(c).edit().putString("menuItems", (old.split(",") + add).joinToString(",")).apply()
            }
            p(c).edit().putBoolean("menuV20", true).apply()
        }
        if (!p(c).getBoolean("menuV17", false)) {
            p(c).getString("menuItems", null)?.let { old ->
                val add = listOf("NAV_INFO", "STOP_NAV", "SHARE_ETA", "FUEL", "TRIP", "ENGINE").filter { it !in old.split(",") }
                p(c).edit().putString("menuItems", (old.split(",") + add).joinToString(",")).apply()
            }
            p(c).edit().putBoolean("menuV17", true).apply()
        }
        return p(c).getString("menuItems", "CALL,NAV_INFO,PLAY_PAUSE,NEXT,HOME,SHARE_ETA,FUEL,STOP_NAV,TRIP,ENGINE,ASSIST,MARK,STATUS")!!
            .split(",").mapNotNull { runCatching { IAction.valueOf(it) }.getOrNull() }.map { it.merged() }.filter { it.inMenu }.distinct()
    }
    fun setMenuItems(c: Context, v: List<IAction>) = p(c).edit().putString("menuItems", v.joinToString(",") { it.name }).apply()
    /** Name + value pairs kept one per line ("name<TAB>value"). */
    data class Entry(val name: String, val value: String)
    private fun entries(c: Context, key: String): List<Entry> = p(c).getString(key, "")!!.split("\n").mapNotNull { l ->
        l.split('\t').takeIf { it.size == 2 && it[1].isNotBlank() }?.let { Entry(it[0], it[1]) }
    }
    private fun putEntries(c: Context, key: String, v: List<Entry>) =
        p(c).edit().putString(key, v.take(5).joinToString("\n") { "${it.name.replace('\t', ' ')}\t${it.value.replace('\t', ' ')}" }).apply()

    /** Up to 5 favourite contacts for the i-button CALL menu (the first one from 0.11 is moved in). */
    fun favourites(c: Context): List<Entry> {
        val list = entries(c, "favourites")
        if (list.isNotEmpty()) return list
        val old = p(c).getString("favNumber", "") ?: ""
        return if (old.isBlank()) emptyList() else listOf(Entry(p(c).getString("favName", "") ?: "Favourite", old))
    }
    fun setFavourites(c: Context, v: List<Entry>) { putEntries(c, "favourites", v); p(c).edit().remove("favNumber").remove("favName").apply() }

    /** Up to 5 saved places for "Ride to" (the old single Home is moved in as "Home"). */
    fun places(c: Context): List<Entry> {
        val list = entries(c, "places")
        if (list.isNotEmpty()) return list
        val old = home(c)
        return if (old.isBlank()) emptyList() else listOf(Entry("Home", old))
    }
    fun setPlaces(c: Context, v: List<Entry>) { putEntries(c, "places", v); setHome(c, v.firstOrNull()?.value ?: "") }

    /** Music app to start when nothing is playing ("" = the last one seen playing). */
    fun musicApp(c: Context): String = p(c).getString("musicApp", "") ?: ""
    fun setMusicApp(c: Context, v: String) = p(c).edit().putString("musicApp", v).apply()
    fun lastMusicApp(c: Context): String = p(c).getString("lastMusicApp", "") ?: ""
    fun setLastMusicApp(c: Context, v: String) { if (v != lastMusicApp(c)) p(c).edit().putString("lastMusicApp", v).apply() }

    /** Menu order follows what is happening (ringing, navigating, music) before the rider's order. */
    fun smartMenu(c: Context) = p(c).getBoolean("smartMenu", true)
    fun setSmartMenu(c: Context, v: Boolean) = p(c).edit().putBoolean("smartMenu", v).apply()
    /** MODE button gestures (double press shortcut, next item in the menu, parked info line, long hold = back). */
    fun modeGestures(c: Context) = p(c).getBoolean("modeGestures", true)
    fun setModeGestures(c: Context, v: Boolean) = p(c).edit().putBoolean("modeGestures", v).apply()
    fun modeDouble(c: Context) = runCatching { IAction.valueOf(p(c).getString("modeDouble", "NAV_INFO")!!).merged() }.getOrDefault(IAction.NAV_INFO)
    fun setModeDouble(c: Context, v: IAction) = p(c).edit().putString("modeDouble", v.name).apply()
    /** MODE in the i-menu: true = back one item (rider 3 Dec), false = next item. */
    fun modeMenuBack(c: Context) = p(c).getBoolean("modeMenuBack", true)
    fun setModeMenuBack(c: Context, v: Boolean) = p(c).edit().putBoolean("modeMenuBack", v).apply()
    /** Learn menu order from picks per time of day. */
    fun menuLearning(c: Context) = p(c).getBoolean("menuLearning", true)
    fun setMenuLearning(c: Context, v: Boolean) = p(c).edit().putBoolean("menuLearning", v).apply()
    fun menuLearn(c: Context): String? = p(c).getString("menuLearn", null)
    fun setMenuLearn(c: Context, v: String?) = p(c).edit().putString("menuLearn", v).apply()
    /** Beeps in the helmet when the bike registers a press (i-button and MODE). */
    fun buttonCues(c: Context) = p(c).getBoolean("buttonCues", true)
    fun setButtonCues(c: Context, v: Boolean) = p(c).edit().putBoolean("buttonCues", v).apply()
    /** Rider's picture for a Coach hint or menu item key (null = default, BLANK = none). */
    fun icon(c: Context, key: String): Int? = p(c).getInt("icon_$key", -1).takeIf { it >= 0 }
    fun setIcon(c: Context, key: String, code: Int?) = p(c).edit().apply { if (code == null) remove("icon_$key") else putInt("icon_$key", code) }.apply()

    /** Voice in the helmet (0.19): TTS voice id ("" = phone default), speed and pitch (1.0 = normal). */
    fun voiceName(c: Context): String = p(c).getString("voiceName", "") ?: ""
    fun setVoiceName(c: Context, v: String) = p(c).edit().putString("voiceName", v).apply()
    fun voiceRate(c: Context) = p(c).getFloat("voiceRate", 1.0f)
    fun setVoiceRate(c: Context, v: Float) = p(c).edit().putFloat("voiceRate", v).apply()
    fun voicePitch(c: Context) = p(c).getFloat("voicePitch", 1.0f)
    fun setVoicePitch(c: Context, v: Float) = p(c).edit().putFloat("voicePitch", v).apply()
    /** Read the i-menu aloud in the helmet. */
    fun spokenMenu(c: Context) = p(c).getBoolean("spokenMenu", true)
    /** How press cues sound: "voice" (ok / ready), "beep", or off via [buttonCues]. */
    fun cueStyle(c: Context): String = p(c).getString("cueStyle", "voice") ?: "voice"
    fun setCueStyle(c: Context, v: String) = p(c).edit().putString("cueStyle", v).apply()

    /** 0.20: MODE gestures only when stopped (the kill switch sits next to MODE: 3 Dec stall). */
    fun modeOnlyStopped(c: Context) = p(c).getBoolean("modeOnlyStopped", true)
    /** 0.20: SHARE ETA also without navigation (then just "On my way"). */
    fun shareEtaNoNav(c: Context) = p(c).getBoolean("shareEtaNoNav", false)
    /** 0.20: refuel reminder: keep fuel for [refuelRides] more rides + [refuelReserveL] litres. */
    fun refuelReminder(c: Context) = p(c).getBoolean("refuelReminder", true)
    fun refuelRides(c: Context) = p(c).getInt("refuelRides", 3)
    fun setRefuelRides(c: Context, v: Int) = p(c).edit().putInt("refuelRides", v).apply()
    fun refuelReserveL(c: Context) = p(c).getFloat("refuelReserveL", 2.0f)
    fun setRefuelReserveL(c: Context, v: Float) = p(c).edit().putFloat("refuelReserveL", v).apply()
    /** 0.20: battery icon shows engine warm-up until warm. */
    fun warmIconCue(c: Context) = p(c).getBoolean("warmIconCue", true)
    /** 0.20: brightness pulse for "turn now", incoming call and refuel soon. */
    fun brightPulse(c: Context) = p(c).getBoolean("brightPulse", true)
    /** 0.20: speak only when one of these Bluetooth devices is connected (names); empty = always. */
    fun voiceDevices(c: Context): Set<String> = p(c).getStringSet("voiceDevices", emptySet()) ?: emptySet()
    fun setVoiceDevices(c: Context, v: Set<String>) = p(c).edit().putStringSet("voiceDevices", v).apply()

    /** Warm-up guide on the cluster text line after each cold start. */
    fun warmUpGuide(c: Context) = p(c).getBoolean("warmUpGuide", true)
    fun setWarmUpGuide(c: Context, v: Boolean) = p(c).edit().putBoolean("warmUpGuide", v).apply()
    /** SHARE ETA goes to this favourite's number ("" = the first favourite). */
    fun shareEtaTo(c: Context): String = p(c).getString("shareEtaTo", "") ?: ""
    fun setShareEtaTo(c: Context, v: String) = p(c).edit().putString("shareEtaTo", v).apply()

    /** When each downloaded Lab test last ran to the end (0 = never). */
    fun recipeRan(c: Context, id: String): Long = p(c).getLong("ran_$id", 0L)
    fun setRecipeRan(c: Context, id: String, t: Long) = p(c).edit().putLong("ran_$id", t).apply()
    fun marks(c: Context): List<String> = p(c).getString("marks", "")!!.split("\n").filter { it.isNotBlank() }
    fun addMark(c: Context, line: String) = p(c).edit().putString("marks", (marks(c) + line).takeLast(50).joinToString("\n")).apply()
}

/** What the i-button long press (or the intercom button) does. */
enum class IAction(val label: String, val menu: String, val inMenu: Boolean = true, val pickable: Boolean = true) {
    OFF("Nothing", "", inMenu = false),
    STATUS("Speak status in helmet", "STATUS"),
    MENU("Open the menu", "", inMenu = false),
    ASSIST("Voice assistant", "ASSIST"),
    PLAY_PAUSE("Play / pause music", "MUSIC"),
    NEXT("Next song", "NEXT SONG"),
    CALL("Call a favourite", "CALL"),
    HOME("Navigate to a saved place", "NAV"),
    MARK("Mark this spot", "MARK"),
    NAV_INFO("Speak next turn, distance and ETA", "NAV INFO"),
    STOP_NAV("Stop navigation", "STOP NAV"),
    SHARE_ETA("Send my ETA and location by SMS", "SHARE ETA"),
    FUEL("Nearest petrol pump + range", "FUEL"),
    // 0.23.2: TRIP and SMOOTH are part of DASH; kept only so old saved choices still read (mapped to DASH)
    TRIP("Speak this ride's stats", "TRIP", inMenu = false, pickable = false),
    ENGINE("Speak engine temperature / warm-up", "ENGINE"),
    // only while the phone rings (smart menu, and a long press while ringing)
    DASH("Ride numbers + Smooth score", "DASH"),
    SMOOTH("Speak the Smooth score", "SMOOTH", inMenu = false, pickable = false),
    REPORT("Report an issue by voice", "REPORT"),
    ANSWER("Answer the ringing call", "ANSWER", inMenu = false, pickable = false),
    REJECT("Reject the ringing call", "REJECT", inMenu = false, pickable = false),
    ;

    /** TRIP and SMOOTH saved by an older version answer as DASH (0.23.2). */
    fun merged(): IAction = if (this == TRIP || this == SMOOTH) DASH else this
}
