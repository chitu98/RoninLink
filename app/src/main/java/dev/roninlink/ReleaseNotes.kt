package dev.roninlink

/** What changed per version, newest first: shown once after an update and on the Log tab (rider 2 Dec 2026). */
object ReleaseNotes {
    data class Notes(val version: String, val items: List<String>)

    val all = listOf(
        Notes("0.16.0", listOf(
            "Cluster tab → Test bench (parked): step through scenarios on the phone with ◀ ▶ while the real frames go to the bike; the replica shows what the app expects. Mark each step ✓ Matches or ✗ Different with a note (logged as TEST lines).",
            "Scenarios: right/left turn, roundabout straight and 3rd exit, flyover, U-turn, back-to-back turns, arrival, incoming call, text line/song, i-button menu (with your timing), brightness levels, MODE button test.",
            "Replay ride: plays any navigation from the last 7 days of logs with Google's exact words; drag the slider to any point (e.g. 400 m before the flyover), or Play.",
            "Any place: type From and To; the route comes from OpenStreetMap and plays the same way.",
            "New scenarios can be added remotely (no new build needed).",
            "Log: MODE press/release with speed, and Urban/Rain changes.",
        )),
        Notes("0.15.1", listOf(
            "New look: dark theme with amber accent, outlined cards and one corner style for cards and buttons.",
            "Follows the phone's light mode too.",
            "Live numbers (km/l, distances, scores) no longer jump sideways as digits change.",
            "Status colours are the same everywhere: green good, amber caution, red problem, grey stopped.",
            "Log tab → Backup and export: save a backup file (settings, bike, places, chain, fuel, rides, fill-ups) and restore it on a new phone.",
            "Back up to your private GitHub log repo (same token as live share), by hand or after every ride, and restore the latest from there.",
            "Export rides as a CSV spreadsheet (km, time, speed, km/l, cost, score, …).",
            "i-button menu order is yours: ▲ ▼ next to each menu item (CALL, NAV, STATUS, MUSIC …), favourite contacts and saved places. The first place is still \"Ride home\".",
            "Ride tab → i-button → Timing: set the menu time per item, from how far turn arrows show on the text line (e.g. 200 m) and how fast arrows and street name switch. \"Default\" goes back to the standard value.",
            "Arriving: the text line shows the place name instead of a house number.",
            "Turn arrows spread over the whole distance you set: 5 arrows at the start, 1 at the turn.",
            "Log tab → Upload now sends the whole day (in parts), not only the last 200 KB, so earlier rides that day are included.",
            "Verbose logging switches on by itself while navigating (every Maps field in the log) and back off 2 min after navigation ends.",
            "Flyover, underpass and service road: from 400 m the text line holds \"< FLYOVER\" (or \"FLYOVER >\") until the fork, with no arrows or street names in between, so the flyover is not missed.",
            "Street names in Kannada or other scripts are dropped cleanly (no more \"/ /\" on the line).",
            "Log tab → Upload diagnostics zip: the same zip as Export diagnostics (all logs, crash reports, system log, report) goes straight to your private GitHub repo.",
        )),
        Notes("0.15.0", listOf(
            "Cluster tab redrawn as a replica of your cluster: bike speed, rpm, gear, odometer/DTE, fuel bars, plus exactly what RoninLink sent (arrow, distance as the cluster draws it, ETA with AM/PM, text line, phone icons).",
            "Preview a route: plays a sample route through the same logic as a real ride, on the phone only.",
            "Link health under the cluster: last bike frame, frames, writes per second.",
        )),
        Notes("0.14.1", listOf(
            "Voice assistant (and Ride to) from the i-button now work with the phone locked in your pocket: allow \"Display over other apps\" under Ride tab → i-button.",
            "If it is not allowed, the helmet says so instead of failing silently.",
            "Stopped for 5 s (or engine killed with the key on): the cluster shows this ride's km/l, km and range.",
            "Phone notification when a ride ends: km, time, km/l, cost and score.",
            "Range is now the app's own (fuel left from fill-ups and gauge bars × your recent km/l), shown next to the bike's DTE.",
            "It learns by itself: every full-to-full fill corrects the fuel counter, and the card shows how honest the bike's DTE is.",
        )),
        Notes("0.14.0", listOf(
            "Ride tab: hold a card and drag it to rearrange. The order is kept.",
            "Rides (Play tab): red / amber / green strip per ride with your speed on it. Tap it for speed, gear, rpm and sweet spot.",
            "Lab: Done moves a test to a collapsed Done list; Delete hides it (Restore brings it back).",
            "Fuel efficiency card on the Ride tab: this ride, since refuel, tank to tank and per fuel type.",
            "Refuel button: filled to full or litres added, fuel type (Petrol, Power, E20 or your own), ₹ per litre.",
            "Text line near a turn: arrows shrink as you get closer (<<<<< 100M … < 10M) and flash with the street name.",
            "What's new: shown once after each update and here on the Log tab.",
        )),
        Notes("0.13.0", listOf(
            "Below 100 m the cluster counts down in tens: 09 = 90 m … 01 = 10 m, 00 = turn now.",
            "Text-line turn arrows from 100 m, together with the side icons.",
            "Calls you make no longer show as a caller on the cluster (no false missed-call mark).",
            "i-button menu starts after the bike's listening screen and picks the item you were holding on.",
        )),
    )

    /** "0.13.1 (build 31)" -> "0.13.1". */
    fun base(versionName: String) = versionName.substringBefore(' ')

    fun current(): Notes? = all.firstOrNull { it.version == base(BuildInfo.VERSION) } ?: all.firstOrNull()
}
