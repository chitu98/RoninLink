# Changelog
Newest first. The app shows the same notes once after each update (Log tab → What's new).

## 0.25.2
* Log → Backup & export opens in one tap (it needed a second tap on the card's own header).
* Bike link freezes: the app now really drops the link (3 s, then 10 s, then 30 s) instead of reconnecting instantly 70 times (9 Dec 22:20). If it stays stuck it says "Bike link stuck, switch the ignition off and on" and shows a notification. Each freeze is logged with what happened just before.
* Cluster clock: the time is sent again 4, 8 and 15 s after connecting, 3 times after an ignition off/on while connected, and at the start of every minute while navigating (9 Dec: the cluster showed its own 4 PM).
* Fuel: tap any fill-up to correct it (full or top-up, litres, price, type, odometer) or delete it; Undo the last refuel now has Redo. The tank level, the learned fuel-counter correction and the range checks are worked out again from the corrected history.
* Screenshot tests in CI: every build draws the main pages so they can be checked against the mockups before a release.

## 0.25.1
* Log as in the mockup: one card with a green dot when sharing live, the last upload and the switch; Upload now and Export zip; chips All, Bike, Nav, Menu, Problems; the newest 40 lines in one card (Show all for more); then Crash reports, Notes & reports, Backup & export and Advanced as rows. The overlapping drag handles are gone.
* Fuel as in the mockup: range and gauge, three tiles, the last 5 refuels (date, ODO, litres, cost, km/l), Add refuel and Fuel price buttons; the long accuracy text sits behind Accuracy & details.
* Voice & features grouped: Helmet voice, Press cues (Voice / Beep chips), Warm-up & engine, On the cluster, Helmet voice options, Menu & MODE, Missed calls; Test voice and Test alert at the bottom.
* The Voice page opens without the stutter (paired devices and voices load in the background) and lists the phone's voices once the voice engine is ready (it showed 0).
* Text fields are grey and filled (search with a magnifier), sliders have a thin track and a round knob.

## 0.25.0
* New look on every page: buttons are filled pills (yellow = main action, grey = second), switches sit on the right of their text, cards are rounder, and opened pages have a round Back button.
* Pages slide in from the right and back out on Back (with Android's predictive back gesture); the bottom bar's pill grows and fades between tabs; live numbers roll when they change.
* Log: live share and backup first, then Export / Report / Clear, filter chips, and the lines in one card with the time in grey and important tags (STOP, RIDE, FRAMES, WARMUP, HOT, errors) in your accent colour.
* Fuel: the range as a big number with the gauge bars, then km/l this ride, recent km/l and cost per km; the details follow below.

## 0.24.0
* Settings → Look: background presets from Black and Night to Light grey, a darker ↔ lighter slider down to pure black, and a colour picker (+) for both the accent and the background (colour, strength, brightness or a hex code). Text on the accent turns white on dark accents.
* Smoother app: the update is now an optimised build (the old ones were debug builds, which run much slower), with Compose's startup profiles applied at install.
* 120 Hz: while the app is on screen it asks the phone for its top refresh rate (on the S23 keep Settings → Display → Motion smoothness on Adaptive). The log gets one FRAMES line per screen and minute (slow frames, worst frame) to find what still stutters.
* Navigation: warm-up stages and alerts that had to wait now show over the road name when the next turn is more than 400 m away (8 Dec: NO REDLINE was dropped).
* Long road names scroll once, then hold the short form (HAL OLD AIR) until the road changes (8 Dec: one name scrolled for 11 minutes).
* Dash over the road name: one Dash page every 20 s while the next turn is more than 1 km away (Settings, on).
* Warm-up stages are also spoken once in the helmet: ready to ride gently, no redline yet, engine warm after 6 minutes 56 (Settings, on).
* Hot engine alert: ENGINE HOT on the cluster and spoken once when the running engine reaches 110 °C (Settings, on).
* UNLOCK instead of UNLOCK PHONE (fits the cluster without scrolling); no Dash page between the menu and its answer; USED and COST from 10 ml.

## 0.23.2
* One DASH instead of TRIP, SMOOTH and DASH: the menu item shows one round at once (RIDE km, RIDE km/l, LIVE km/l, USED, COST, SMOOTH score) and speaks it; the same pages, now with SMOOTH, fill the free text line (Settings → Dash when the text line is free).
* TRIP and SMOOTH leave the menu: where you had them, DASH takes their place (saved menu, double press, learned order); DASH comes first just after you stop. LONG/FILL km and the Smooth breakdown stay on the phone.

## 0.23.1
* Bike tab in the new look: live values as icons (speed, rpm, gear, engine, battery, air, ODO, fuel bars), the chain with a progress bar, and rows to the cluster view & test bench and to all bike data.
* My rides: this week in numbers (km, km/l, fuel cost, rides) and every ride with its km/l as a bar; tap a ride for its timeline and details.
* Settings as one clean list of rows with icons (Permissions shows how many are missing); a row opens its page, Back returns. Search still finds every setting.
* Tools: Lab, Games and Log as three icons, the open one outlined.
* Home: a proper arrow next to the bike name, and a taller bottom bar like the mockup.

## 0.23.0
* New look: grey background, clean line icons, rounder cards without borders, and a bottom bar where the open tab is an outlined pill.
* Settings → Look: accent colour (yellow, green, blue, red, purple, white), background darker ↔ lighter, numbers under home icons on/off, and your own bike photo.
* New home: battery, bike and engine °C on top; your bike with a soft shadow; a status card (Connected · Parked / Riding · km/h / Warming °C); six icons (Ride home, Ride to work, My rides, Fuel, Trips, Chain) with a number under each and a badge when something is due. Tap an icon for its details; tap the bike or status for the connection page.
* Bike photo: pick it once (best a transparent PNG, side view facing right, about 1600 × 900 px). It stays on this phone and in your private backup, and comes back after a restore.
* Navigation from the menu with the phone locked: the cluster shows UNLOCK PHONE with a flash (Maps starts once you unlock), and NAV FAILED if Maps has not started in 20 s. Settings → Permissions has a row for keeping the phone unlocked while riding.

## 0.22.8
* Settings → Cluster icons: every picture in the list and in the Picture dropdown shows a small drawing next to its name (the app's drawings from the sweep videos; Show on bike shows the real one). Drawings added for arch, S-bend, merge, hook left and back-left.

## 0.22.7
* Safe mode fixed: Open normally works (it looped on 7 Dec), and installing an update always ends safe mode. The safe screen has an Install update button.
* Share crash (and every other Share button) no longer crashes the app. The Log page shows only crashes since the last update, with Dismiss.
* Only crashes in the background part lead to safe mode; a crash from a screen button is reported but never locks you out.
* An unexpected error in the bike connection (menu, navigation text, Dash, buttons) is logged and the ride continues instead of the app closing.
* A missing Bluetooth permission, or an unusual Maps or music notification, is logged instead of crashing.

## 0.22.6
* Settings: new Permissions section (✓ or Allow for each), and What's new and Reports moved here from the Log page. A one-line notice on the Ride tab when something the menu needs is missing (× hides it).
* Menu: 4 fixed items, then MORE: ENGINE while warming (else your most used), the place for the time of day (Work until 14:00, then Home; NAV INFO while navigating), CALL, music. Each item can be changed in Settings.
* Dash whenever the text line is free: RIDE km, RIDE km/l, LIVE km/l, fuel USED and COST (and ENG °C while warming). DASH in the menu turns it on/off for the ride.
* Warm-up stages and alerts that could not show (menu open, caller, turn near) now wait and show when the line is free. While navigating, the icons show turn hints only near a turn and the warm-up blink the rest of the time.
* A failed menu action shows on the cluster too: ALLOW CALLS, ALLOW SMS, ALLOW MIC, NO OVERLAY or … FAILED.
* The app stops looking for the bike after 3 min without it (Settings → Bike & cluster: 1, 3, 5, 10 min or never). With Wake up near the bike on, Android starts it again when the bike appears.
* One connection at a time: Android's double wake-up and repeated connect requests are ignored.
* Simpler: Lab shows To run, Bike finder and Downloaded tests (older experiments under Settings → Developer tools); one Voice section; cluster icons with the menu settings; no empty card handles.
* i-button: the hold length of each press is logged, and the app's answer to the bike can be switched remotely to find a shorter wait.

## 0.22.5
* A crash report is sent to your logs repo the moment the app crashes (when the live-log token is set); any that could not go out are sent at the next start.
* Safe mode: long-press the app icon → Safe mode. It opens without the bike connection, even when the app keeps crashing: Share crash, Turn off Wake up near the bike, Open normally.
* After 3 crashes in 10 minutes the app opens in safe mode by itself; nothing in the background starts until you tap Open normally.

## 0.22.4
* Log → Share live: Upload every (Automatic: 10 s while riding or navigating, 1 min parked, 5 min without the bike; or a fixed 10 s, 20 s, 1 min, 5 min).
* Crash fixed: with Wake up near the bike on, the app crashed on every open (Android gives the bike's address in small letters, which Bluetooth refuses). Addresses are now always in capitals.
* Crash guard: after 2 crashes in 10 minutes the app turns Wake up near the bike off by itself and says so, so you never have to clear data again.
* The log now says why the app last stopped (crash, freeze, killed) from Android's own record; the newest crash shows at the top of the Log page with Share (no token needed).
* Navigation text: road names read better (1ST MAIN RD, not 1 MN RD / P; shortened only when needed, second name after / dropped).
* "> NOW" shows only for 8 s when Maps gives no distance (it flashed for almost a minute at the start of a route), and the turn pulse waits for a real turn.

## 0.22.3
* Lab fixed: the downloaded tests, i-button tools and (removed) character test were stacked on top of each other since 0.21; cards now sit below each other. Character test removed.
* Engine warm-up on the battery and signal icons is easier to see: they blink between the stage and one bar more every 2 s while warming, then a steady 4 bars for 1 minute at 80 °C.
* i-button: one brightness pulse the moment a long press arrives (the bike's own listening screen covers the text line for 5–6 s).
* Signal icon: the strongest of the phone's cells; never an empty 'no signal' icon (shows full bars if the phone reports 0).
* Settings → Voice in the helmet: the device choice is a dropdown (Any, or your helmet).
* Wake up when near the bike: Turn on first lets go of the bike (a connected bike cannot be found by Android), searches by address and by TVS name, then connects again. Each step is logged.
* After an update the app connects to the bike again by itself.
* At connect: the bike's ride mode is no longer taken as a MODE press, and no needless reconnect from old data.

## 0.22.2
* Cards move only by their ≡ handle (top-right corner). Holding a card or scrolling no longer moves it, and a cut-off drag can no longer leave a card floating over others (Lab glitch on 5 Dec).
* Lab → To run at the top: every test not run yet, with Run (Lab tests) or Open (bench tests: jumps to Bike → Cluster → Test bench).
* Deleting a downloaded test shows Undo for 8 s.

## 0.22.1
* ENGINE, TRIP, STATUS and SMOOTH now show their answer on the cluster's text line, 3 s per page (e.g. ENGINE 54C · EASY <4000 · UP 4M10S), also when the helmet is not connected and the voice stays silent.
* ENGINE shows the warm-up time: UP 4M10S while warming, WARM 6M57S once the engine reached 80 °C. When it gets warm the cluster shows WARM 6M57S instead of only ENGINE WARM.
* The log now says when speech was muted because no chosen voice device was connected.

## 0.22.0
* Wake up when near the bike (Settings → Bike & cluster → Turn on, with the ignition on once): Android itself watches for the bike and starts the app when it appears. At home nothing runs, so almost no battery is used.
* With it on, the app stops after its quick connect tries when the bike is not around, instead of searching in the background all day.
* Helmet trigger: when your helmet (the device ticked under Settings → Voice) connects to the phone, the app starts looking for the bike.
* "Bike connected · tap to open" notification when the app is not open (switch in Settings → Voice & features).

## 0.21.0
* Smarter menu: what the moment needs comes first: the last pick (for 2 min), ENGINE while warming up, FUEL when fuel is low, TRIP and SMOOTH just after you stop; NEXT SONG only while music plays; DASH shows as DASH OFF while on.
* While moving the menu shows at most 5 items; the rest are under MORE (less waiting while riding). Stopped: everything.
* Picks that come in the late-press window no longer teach the menu (no more self-promoting accidental picks). The first item shows 1 s longer.
* Dropdowns instead of long lists: voice, long-press action, double-press shortcut, music app, SHARE ETA contact, cluster icons.
* Every tab's cards can be rearranged: hold and drag (Ride, Bike, Settings sections, Lab, Log).

## 0.20.0
* MODE gestures only when stopped (Settings, on by default): the kill switch sits next to MODE, and on 3 Dec the engine stopped right after MODE presses while slowing down.
* Refuel reminder: "Refuel soon" (spoken, on the cluster, notification, brightness pulse) when the tank holds less than 3 rides + 2 L; both numbers in Settings → Fuel.
* New menu items: DASH (the text line cycles km/l now, average speed, ride km, engine °C until you pick DASH again), SMOOTH (score and what cost points), REPORT (say what went wrong; saved with speed, gear, nav and menu state, listed on the Log page).
* Voice only on your helmet: Settings → Voice → tick the Bluetooth device; without it the phone stays quiet (nothing ticked = always).
* Engine warm-up on the battery icon: 0 bars cold, 1 = ride gently (38 °C), 3 = 70 °C, 4 = warm (80 °C).
* Brightness pulse for turn now, incoming call and refuel soon (Settings → Voice & features).
* SHARE ETA only while navigating (it needs Maps' arrival time); option to allow "On my way" without navigation.
* Submenus (CALL, places) go back to the main menu after 3 rounds instead of closing. MODE hold back to the main menu: 2.6 s.
* Log page scrolls as one page, the note box is on top, filters (Menu, MODE, Nav, Reports, Errors).
* Average speed from the cluster (found with the Value finder); indicators, side stand and kill switch are now read too.

## 0.19.0
* Voice: Settings → Voice in the helmet: pick any English voice on your phone, speed and pitch, with Test voice.
* Spoken menu: each i-menu item is read in the helmet as it shows ("Home… Work… Share arrival time…"), submenus too; switch it off in Settings → Voice & features.
* Press cues you can hear: "ok" when the bike registers a press, "ready" when it accepts the next one, "back" for a MODE hold (or a longer beep instead).
* Safer calls: "Calling Moon" is spoken and shown for 2 s before dialling; a MODE press in that time cancels. A press just after the menu item changed now picks the item before only within a third of the item time (was 2 s).
* Faster connect: direct connect tries first (seconds), Android's slow background connect only after 10 failed tries (the bike showed RETRY for 5 minutes on 3 Dec).
* Clean text: symbols the cluster cannot draw (| _ [ ] …) are replaced, no more gibberish in song titles.
* Lab → Bike finder: find which bytes the brakes, clutch, indicators, horn, side stand … move, and where a number the cluster shows (avg speed, engine hours …) lives.

## 0.18.0
* New layout with four tabs: Ride (only what you need while riding), Bike (bike data, chain, cluster view and test bench), Settings (everything to change, in groups, with search), Tools (Lab, games, logs).
* One rule for the cluster text line: the menu is never covered by songs or info, only alerts get through near a turn, and while a call shows only alerts and the menu use the line.
* Under the hood: features are now separate modules (warm-up, trips and fuel first), so new features are quicker and safer to add.

## 0.17.3
* One name per number on the cluster: RANGE = the app's range (the bike's own DTE stays on the bike and in the app), RIDE = this ride (km, km/l), TRIP A = the bike's Trip A, LONG / FILL = the app's trip meters.
* Ride km now count in 0.1 km steps (from Trip B, not whole odometer km), and ride km/l shows only after 3 km, so it no longer jumps 35 → 45 at the start.
* Fuel in the tank without full fill-ups: the bike's fuel counter minus what you use, plus the litres you log; the gauge bars until a fixed point is known, and the app learns what each bar means.
* Range checks (Fuel card): at a full fill-up (tank held 14 L minus what you put in) and when the low-fuel light starts blinking (~2.3 L), the true range is compared with the bike's and the app's numbers, e.g. "bike −45 %". One full fill-up once is enough to start.

## 0.17.2
* Ride tab → Cluster icons: choose the picture for each Coach hint (shift up/down, sweet spot, ease off, break) and each menu item from every picture the Ronin has, or Blank. "Show on bike" previews it for 3 s (parked).
* i-button with the phone locked in your pocket: Maps and the voice assistant now open over the lock screen (screen turns on). With a secure lock, set your helmet intercom as a trusted device (Settings → Lock screen → Smart Lock / Extend Unlock) so nothing needs touching; otherwise you are told to unlock once.
* Voice assistant when locked uses Android's hands-free voice search (made for headsets).
* Menu: saved places (HOME, WORK) are directly in the main menu, no NAV submenu (one 5–6 s wait less).
* Menu learns from your picks per time of day: e.g. WORK first in the morning, HOME first after 6 pm. Ride tab → i-button → Learn menu order (and Forget).
* MODE in the menu: press = back one item (the menu moves forward by itself), hold ~3 s = back to the main menu / close. Option: press = next item.
* Beeps in the helmet: i-button one beep = press registered (let go), chime = bike ready for the next press; MODE pip = press seen, double beep = long hold registered.
* Pictures in the arrow area for menu items when not navigating: flag for places, fuel pump for FUEL, no-entry for STOP NAV, arrow for NAV INFO.
* MODE long hold now ~2.6 s (a 3.3 s hold did not switch Urban/Rain on 3 Dec). Warm-up summary skipped after a hot restart.

## 0.17.1
* Ride tab → Trips: the bike's Trip A, Trip B and ODO, with "Save now" (optional note) and a list of saved values. One is saved each day when the bike connects.
* If the bike's Trip A or B drops (reset on the bike or by another app), the old value is saved automatically.
* Long ride meter: "Start long ride" sets it to 0, "End" saves the km. Since-refuel meter: resets by itself when you log a fill-up or the fuel gauge goes up 2+ bars while stopped, or by hand.
* Distance ridden without the phone is added when it connects again. The bike's own trips are never changed by the app.
* MODE parked info and TRIP in the menu show the long-ride and since-refuel km.

## 0.17.0
* MODE button (every press still switches Urban/Rain): menu open → press = next item at once; parked → press = next info on the text line (range, trip, engine, battery, ETA); double press = your shortcut (Ride tab → i-button → MODE button, default NAV INFO), mode ends as before; hold ~4 s = back / close menu. If menu presses leave the mode changed, the app tells you.
* New i-menu items: NAV INFO (speaks next turn, km left, arrival), STOP NAV (Maps' Exit button), SHARE ETA (SMS with ETA + where you are to a favourite), FUEL (range + Maps to the nearest petrol pump), TRIP (ride stats), ENGINE (°C and warm-up advice). Added to your menu; untick any you don't want.
* Phone ringing: a long press opens the menu with ANSWER and REJECT first (allow "answering" on the Ride tab).
* Smart order: ringing → ANSWER/REJECT, navigating → NAV INFO, SHARE ETA, FUEL, STOP NAV, music → NEXT SONG, then your order (switch on the Ride tab).
* Warm-up guide after a cold start: WARMING UP (with °C every 30 s) → EASY <4000 (from 38 °C or ~40–105 s steady idle, by air temperature) → NO REDLINE at 70 °C → ENGINE WARM at 80 °C. Each start is logged (air, start °C, time to 40/70/80 °C, fast idle).
* Rev Match: needs the engine running, allowed from 40 °C once the fast idle has dropped (50 °C before), targets above 4000 rpm only above 60 °C.
* Log → Upload now: each part is tried 3 times, newest part first, failed parts are shown (before, one failure stopped the rest at part 11).
* New remote test-bench scenarios for the MODE button and the new menu items.

## 0.16.0
* Cluster tab → Test bench (parked): step through scenarios on the phone with ◀ ▶ while the real frames go to the bike; the replica shows what the app expects. Mark each step ✓ Matches or ✗ Different with a note (logged as TEST lines).
* Scenarios: right/left turn, roundabout straight and 3rd exit, flyover, U-turn, back-to-back turns, arrival, incoming call, text line/song, i-button menu (with your timing), brightness levels, MODE button test.
* Replay ride: plays any navigation from the last 7 days of logs with Google's exact words; drag the slider to any point (e.g. 400 m before the flyover), or Play.
* Any place: type From and To; the route comes from OpenStreetMap and plays the same way.
* New scenarios can be added remotely (no new build needed).
* Log: MODE press/release with speed, and Urban/Rain changes.

## 0.15.1
* New look: dark theme with amber accent, outlined cards and one corner style for cards and buttons.
* Follows the phone's light mode too.
* Live numbers (km/l, distances, scores) no longer jump sideways as digits change.
* Status colours are the same everywhere: green good, amber caution, red problem, grey stopped.
* Log tab → Backup and export: save a backup file (settings, bike, places, chain, fuel, rides, fill-ups) and restore it on a new phone.
* Back up to your private GitHub log repo (same token as live share), by hand or after every ride, and restore the latest from there.
* Export rides as a CSV spreadsheet (km, time, speed, km/l, cost, score, …).
* i-button menu order is yours: ▲ ▼ next to each menu item (CALL, NAV, STATUS, MUSIC …), favourite contacts and saved places. The first place is still "Ride home".* Ride tab → i-button → Timing: set the menu time per item, from how far turn arrows show on the text line (e.g. 200 m) and how fast arrows and street name switch. "Default" goes back to the standard value.
* Arriving: the text line shows the place name instead of a house number.
* Turn arrows spread over the whole distance you set: 5 arrows at the start, 1 at the turn.* Log tab → Upload now sends the whole day (in parts), not only the last 200 KB, so earlier rides that day are included.
* Verbose logging switches on by itself while navigating (every Maps field in the log) and back off 2 min after navigation ends.
* Flyover, underpass and service road: from 400 m the text line holds "< FLYOVER" (or "FLYOVER >") until the fork, with no arrows or street names in between, so the flyover is not missed.
* Street names in Kannada or other scripts are dropped cleanly (no more "/ /" on the line).
* Log tab → Upload diagnostics zip: the same zip as Export diagnostics (all logs, crash reports, system log, report) goes straight to your private GitHub repo.


## 0.15.0
* Cluster tab redrawn as a replica of your cluster: bike speed, rpm, gear, odometer/DTE, fuel bars, plus exactly what RoninLink sent (arrow, distance as the cluster draws it, ETA with AM/PM, text line, phone icons).
* Preview a route: plays a sample route through the same logic as a real ride, on the phone only.
* Link health under the cluster: last bike frame, frames, writes per second.

## 0.14.1
* Voice assistant (and Ride to) from the i-button now work with the phone locked in your pocket: allow "Display over other apps" under Ride tab → i-button.
* If it is not allowed, the helmet says so instead of failing silently.
* Stopped for 5 s (or engine killed with the key on): the cluster shows this ride's km/l, km and range.
* Phone notification when a ride ends: km, time, km/l, cost and score.
* Range is now the app's own (fuel left from fill-ups and gauge bars × your recent km/l), shown next to the bike's DTE.
* It learns by itself: every full-to-full fill corrects the fuel counter, and the card shows how honest the bike's DTE is.

## 0.14.0
* Ride tab: hold a card and drag it to rearrange. The order is kept.
* Rides (Play tab): red / amber / green strip per ride with your speed on it. Tap it for speed, gear, rpm and sweet spot.
* Lab: Done moves a test to a collapsed Done list; Delete hides it (Restore brings it back).
* Fuel efficiency card on the Ride tab: this ride, since refuel, tank to tank and per fuel type.
* Refuel button: filled to full or litres added, fuel type (Petrol, Power, E20 or your own), ₹ per litre.
* Text line near a turn: arrows shrink as you get closer (<<<<< 100M … < 10M) and flash with the street name.
* What's new: shown once after each update and here on the Log tab.

## 0.13.0
* Below 100 m the cluster counts down in tens: 09 = 90 m … 01 = 10 m, 00 = turn now.
* Text-line turn arrows from 100 m, together with the side icons.
* Calls you make no longer show as a caller on the cluster (no false missed-call mark).
* i-button menu starts after the bike's listening screen and picks the item you were holding on.

## 0.12.0 (2 Dec 2026)
* i-button menu: 4 s per item, CALL submenu with up to 5 favourites, NAV with up to 5 saved places ("Ride to" buttons).
* Play/pause starts music when nothing is playing.
* Brightness as 20/30/40/50 %/Max (only those levels dim on the Ronin).
* Lab: NEW / "✓ ran" marks per downloaded test.

## 0.11.0 (1 Dec 2026)
* Full arrow table from the sweep videos, roundabout exits, U-turn for India.
* Street names and remaining distance from Maps' own fields; text line = current road then next road.
* Side-icon turn hints, i-button long press answered like TVS Connect, brightness, DTE, ride mode, real phone signal.
* Coach mode; remote settings and Lab tests downloaded from the `remote` branch.

## 0.10.0
* Navigation sends only the arrow frame (on change + every 2 s): fixes the bike dropping speed frames.
* Ride breakdown (gear, rpm, Urban/Rain, climb), song title flash, spoken health alerts, auto-reply SMS (opt-in),
  scrolling welcome message.

## 0.9.1
* Keep-alive write every 3 s (fixes the cluster's Bluetooth freeze ~10 s after the last write), watchdog on
  identical repeats, hide phone icons, ride mode shown.

## 0.9.0
* Swipe between tabs, chain reminder, fuel and mileage per ride, starred bike with connection status, auto-connect.

## 0.1 – 0.8
* First builds: reading bike data, clock, caller, message line and turn arrow confirmed on the bike (30 Nov 2026),
  Lab tab for parked tests, diagnostics export, live log sharing, in-app updater.
