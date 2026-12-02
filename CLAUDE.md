# RoninLink: notes for coding sessions

Open-source Android companion for one rider's **TVS Ronin** (BLE name `TVS0112232682`), replacing TVS Connect.
Kotlin + Compose, single `app` module. Read `PROTOCOL.md` first: it holds everything known about the cluster.

## Build and release
* CI (`.github/workflows/build.yml`) runs `testDebugUnitTest` + `assembleDebug` on every push to `main` and
  republishes the pre-release **`latest`** with `RoninLink-debug.apk`. The rider installs from
  `releases/download/latest/RoninLink-debug.apk`.
* `versionCode` = 1000 + GitHub run number (automatic). Bump the "0.12.0" name in both `app/build.gradle.kts` and
  the workflow's version.json line together.
* **Signing**: CI signs with the permanent key from repo secrets `SIGNING_KEYSTORE_B64` + `SIGNING_PASSWORD`
  (alias `roninlink`). Without them the release is not published. Never change the key: phones refuse the update.
* **In-app updater** (`Updater.kt`): reads `version.json` from the `latest` release, downloads the APK and installs
  through PackageInstaller. INTERNET is used for this only.
* `protocol/` is pure Kotlin (no Android) and has JUnit tests built from real bike frames. Keep it that way.

## Confirmed on the bike (30 Nov 2026)
Reading: all of `5A 10/11/18/19` as in PROTOCOL.md. Writing (XOR 0xEB on bytes 2..18): turn arrow `5A 4E` + checksum
(right arrow, code `03`), clock `5B 4A`, rider name `5B 52`, caller `5B 43` (10 characters wide, app scrolls longer
names), message line `5B 4C`.

## HANDOVER (2 Dec 2026): start here in a new session
Released: **0.12.0 (build 26)**. Branches: `main` (code, every push builds + releases), `plan/next-build` (this
file with all findings below; push notes here, no build), `remote` (`config.json`, `recipes.json`: Lab tests and
settings the app downloads; push there, no build). Rider works parked with Lab tests, writes notes in the app, uploads
logs (see Live logs). Builds only when the rider says so. Keep replies short; avoid re-reading big files.

**Waiting for the rider (results of parked Lab tests, all on the remote branch):** 24-hour clock (`clock-24h`), turn
hints with arrow (`turn-hints`), hidden nav-panel fields / PM spot (`nav-fields`), Japanese names (`japanese-text`),
arrows and ° (`cjk-arrows`), text places (`text-id-scan`). Also 0.12.0 checks: menu 4 s, CALL / NAV submenus, music
start, brightness buttons. Then a navigation ride with live share (arrows, current→next road text, side-icon
countdown, back-to-back turns) and **ask his feedback on the road text (400 m / 30 s switch, scroll speed)**.

**Decided, not built yet (next build):**
1. Cluster tab: rider finds it useless. Asked: A = live mirror of the cluster (bike data + exactly what we send:
   arrow picture, distance/ETA as drawn, text line scrolling, icon countdown, link health, preview mode playing a
   sample route) or B = remove the tab. **Awaiting his answer.**
2. Turn hint style setting: icons / text arrows ("<<<< 80", or real → ← if `cjk-arrows` works) / both.
3. Speed and engine stats on the text line when not navigating (0–60 timer, top speed, ride vs engine-on vs idle time,
   km/l, engine °C, Smooth score): **ask which ones and whether they rotate or show on i-button.**
4. Depending on test results: 24 h clock fix (or remove the switch), Japanese caller names (if an encoding works),
   new text places / nav fields, submenus moved off the street line if a second text spot exists.
5. Intercom media button: not done (would take over music play/pause).
Facts that settle old questions: short distances: the cluster shows only the last digit below 100 m and no encoding
fixed it (A–Q test), so 1–99 m is sent as 100 m. Arrow pictures exist only at 00–19, 22–25, 28–29, 32–39, 41–47,
4D–58 (full sweep with blanks). i-button: only long press reports (5A10[11]=4, bike holds it 5–6 s whatever we
answer). Brightness dims only at levels 2–5. Caller screen has no clear frame (cluster drops it after 5–10 s).
Text bytes 01–1F are garbage; 80–FF draw CJK-like glyphs. Number displays: both probe answers pointed at byte 10:
still unresolved (low priority).

## Features done in 0.9.0
Swipe between tabs (HorizontalPager), chain reminder (odometer, 250 km default; cluster `CLEAN CHAIN` / `CHAIN 20KM`
at connect + phone notification with Done), fuel and mileage from `5A18[16..17]` (per ride, instant, idle, ₹ cost),
English-only caller names, starred saved bike with clear connection status, auto-connect when the app opens.
## Done in 0.9.1 / 0.10.0
0.9.1: keep-alive (status write whenever 3 s pass without a write), watchdog on identical repeats, hide icons
(battery nibble 6), ride mode shown. 0.10.0: nav sends only 5A4E (on change + every 2 s, no 5B4F), ride breakdown
(gear, RPM bands, Urban/Rain, altitude/climb from pressure), song title flash, spoken health alerts (TTS),
auto-reply SMS (opt-in, READ_CALL_LOG + SEND_SMS), scrolling welcome, street-name flash (opt-in test).

## Done in 0.11.0 (1 Dec 2026)
Full arrow table from the sweep videos (`TurnCodes.base`, roundabout exits 32–39, U-turn 18 for India), street
names from Maps' own field (`secondaryInfo`) or the last "onto"/"stay on"/"toward", remaining distance from Maps'
progress fields, 1–99 m sent as 100 m (`shortDistanceMode`), text line = road you are on then the next road
(`Guidance`, `RoadTracker`), side-icon turn hints (`TurnHints`), i-button long press answered like TVS (status [16]
0x20 then 0x50) with actions and a one-button menu, brightness (5A F1), DTE (5A19[11..12]), ride-mode low nibble,
real phone signal, Coach mode, Lab music / character tests, **remote settings and Lab recipes** (`Remote.kt`,
branch `remote`: `config.json`, `recipes.json`; push there to change them without a build), icon fingerprints
(16x16) logged per step. Plan notes for later work live on branch `plan/next-build`.

## Done in 0.12.0 (2 Dec 2026)
i-button menu: 4 s per item (`menuItemMs` in config.json), submenus: CALL with up to 5 favourites, NAV with up to
5 saved places (Home/Office…, "Ride to" buttons on the Ride tab). Play/pause starts music when nothing plays
(MediaSessionManager via the notification listener, then a MEDIA_BUTTON broadcast to the chosen/last music app,
then opening it). Brightness as 20/30/40/50 %/Max (only those dim on the Ronin). Lab: NEW / "✓ ran" marks per
downloaded test (Prefs `ran_<id>`), per-frame `{"hex","checksum"}` in recipes, old turn-text test removed. Plain
roundabout = 0x32 (0x25 is an arch).

## Next build (after the rider's TVS Connect HCI snoop log)
Agreed with the rider on 1 Dec 2026:
* From the snoop log: cluster brightness, i-button enable/events (call accept/reject, voice assistant, favourites
  menu: CALL, NAV, INFO, MUSIC, ASSIST, MARK), ride mode (Urban/Rain) and the Urban/Rain split per ride.
* Song title on the cluster for 10 s on track change; gear and RPM distribution per ride; altitude and climb from
  barometric pressure; health alerts (low fuel, low battery voltage, service/chain due) as notifications and spoken
  through the helmet intercom (TTS); auto-reply SMS to calls missed while riding (opt-in); scrolling welcome message.
* Intercom media-button fallback for the menu if the i-button cannot be enabled.
* **ROOT CAUSE of the freezes (diag 1 Dec 16:12, 13 of 13 cases):** the bike's Bluetooth freezes 9–10 s after the
  phone's last write, parked or riding, and then repeats one frame ~4/s (sometimes 5A10, which the watchdog misses).
  Fix: keep-alive write (status 5B4A) every 3 s, always; watchdog = same frame repeated ≥ 10 s.
  The 15:56 i-button and voice-flag tests ran inside freezes (invalid): repeat after the fix.
* MODE (1 Dec 15:57): 5A11[17] = 0x41 Urban, 0x43 Rain; 5A10[11] = 3 for ~2 s while MODE is pressed.
* Icons: battery nibble 5 (maybe 6) blanks both signal and battery icons (rider's note 16:03).
* Number test: rider picked 11/11 then 22/22: byte [3] may drive both numbers (120 showed 50 and 99: caps?). Ask.
* Fixes from the 1 Dec 16:06 live session:
  - While nav frames are sent (5A4E + 5B4F every 500 ms, 4 acknowledged writes/s) the bike drops its 5A10 speed
    frames for 7–12 s every 20–30 s (23 gaps on the 1 Dec ride). Drop 5B4F (no text area on the Ronin) and send 5A4E
    on change plus a 1–2 s keep-alive.
  - Freeze ~10 s after nav frames stop reproduced (16:08:31 -> 16:08:41, one 5A18 frame repeated 4/s); watchdog
    reconnected in <1 s. Find the proper "navigation ended" frame in the TVS Connect snoop log.
  - Watchdog: a real freeze = the same frame repeated; normal nav gaps keep other frame types varying. Require both,
    so 12 s nav gaps do not cause needless reconnects.
  - Arrow sweep notes 0x21–0x50: ~0x28 ship/boat icon, ~0x2B–0x2C emoji/alert-like, icons again ~0x47–0x48, many
    missing ~0x4A. Codes 0x00–0x20 ran before the live log started; need the diagnostics zip or a video to map them.
## On hold (rider, 1 Dec 2026): build when asked
* Navigation cues: side blink from ~150 m (signal bars blink = left turn, battery icon blinks = right; full/empty
  toggle, faster under 50 m; ~1.4 writes/s), roundabout exit number on a number display, exact 10 m steps below
  100 m, tune the street-name flash. Arrow pictures need the rider's sweep video (codes 00–19); 0x28 is a ferry/ship.
* Fuel tank tracking (Ronin tank 14 L): Refuel button ("Filled to full" / "Added __ litres", optional ₹), since-refuel
  card (km, fuel used, km/l, litres left, range), fill-up-to-fill-up mileage history; fill gaps when the app was not
  connected using average km/l. Optional: km/l on a cluster number display.

## TVS Connect HCI snoop (1 Dec 2026 evening, bike parked, engine off, 200 s)
All 239 writes are write-with-response and every one was acknowledged. Plain frames (before XOR 0xEB):
* Connect: bike sends 5B42 (its MAC) ~7 times; TVS enables notify, sends 5B52 rider name, then 5B5C + city name
  (ASCII, no checksum) once, then 5B4A status every 2 s for the whole session (never a gap > ~2 s).
* Status as TVS sends it: `5B 4A 44 50 00 00 HH MM SS 01 00 00 DD MM YY 00 xx 00 00` (12 h clock, [9]=01 = PM).
  [3] flips 0x50 / 0x00 (two TVS code paths; 0x50 ⊂ 0x78, which lit the missed-call + message icons → bit flags?).
  [16] = 0x20 right after TVS clears the message line, 0x50 a few seconds later, 0x00 once nav started. Unknown.
* **Brightness**: TVS first shows "BRIGHTNESS 60%" on 5B4C (3 times), then `5A F1 LL 00.. [13]=01 ..00` with
  LL = 6/5/4 for 60/50/40 %, **no checksum** (byte 18 = 00). Bike's 5A11[17] high nibble went 5 → 6 after 60 %
  only (50 %, 40 % did not change it). Ask the rider whether each step dimmed the screen.
* **5A11[17] = high nibble ? + low nibble mode**: seen 0x41, 0x51, 0x61 (Urban) and 0x63 (Rain). Decode the low
  nibble only (1 Urban, 3 Rain); Telemetry currently matches 0x41/0x43 exactly: bug.
* **i-button**: 5A10[11] = 4 while the button is active (two presses, held 5.2 s and 6.7 s). MODE is 3 (0.2–1 s).
  TVS reacts by sending two empty 5B4C (clear message line) and status [16] = 0x20. Our 1 Dec test failed because
  it ran inside a freeze. Ask the rider how he pressed (short / long) to tell gestures apart.
* 5A11[14] stepped 0→1→2→3→0 at 2–4 s intervals (180–190 s): some menu or page index. Ask the rider.
* 5A11[10] bit 7 and [13] bit 5 toggle together on their own every 0.2–16 s (not a button).
* 5A10[8] = 37 (fuel 5 bars) until the ignition went off (then 0, [11] = 0x80). Possibly DTE / 10 km: ask.
* **Navigation**: `5A 4E 00 64 00 2B 00 26 1F 00 01 01 00 00 01 00 00 00 cs` = 100 m, ETA 43 min, remaining
  0x00261F = 9759 m in [6..8], code 00, stage 1; plus `5B 4F "Turn Left" ... cs` (**5B4F has a checksum**, 0x01
  here). Both every ~500 ms. **There is no nav-end frame**: TVS just stops sending them and keeps status every 2 s
  (3 status writes within 0.5 s right after). Our keep-alive already covers it.
* No 5B43 caller frame in the whole capture: the call answer/reject test is not in this log.
* **i-button handshake (snoop + RoninLink test 1 Dec 19:56)**: only a LONG press reports (5A10[11] = 4). With TVS the
  bike clears it 0.7–1 s after the phone sends status [16] = 0x50 (TVS sends 0x20 first, when it reacts); with
  RoninLink (no answer) it stayed 4 for 8 s. Short and double presses changed nothing we read. So: long press =
  one event; [16] 0x20 / 0x50 look like "busy" / "done" answers.
* 5A11[10] bit 7 + [13] bit 5 toggle all the time (also while filming, nobody pressing): likely the light sensor.
* **5A11[14] = cluster info page** (rider stepped to DTE at 20:02: 0 → 2 → 3). Page 0 = AVG SPEED in the video.
* **DTE = 5A19[12] (maybe [11..12])**: 174 = rider's note "dte 174"; snoop showed 183 → 174.

## Arrow pictures (sweep video 1 Dec 19:59, codes 0x00–0x19; distance digits matched each code)
00 turn left · 01 sharp left · 02 slight left · 03 turn right · 04 sharp right · 05 slight right ·
06 U-turn (left-hand) · 07 straight · 08 destination (target) · 09 exit/ramp right · 0A exit/ramp left ·
0B left off a through road (←┤) · 0C right off a through road (├→) · 0D T-junction left · 0E T-junction right ·
0F fork left · 10 fork right · 11 sharp-left variant (ramp?) · 12 sharp-right variant · 13 keep left (lane) ·
14 keep right (lane) · 15 straight across a crossroads · 16 U-turn left (alt) · 17 bear left (curved) ·
18 U-turn right (use for India) · 19 bear left (curved, alt). No roundabout in 00–19: earlier sweep saw icons at
~0x47–0x48 (roundabouts?) and a ferry at 0x28: short video of 0x26–0x2C and 0x44–0x4A still needed.

## Ride 1 Dec 20:04–20:29 (9.0 km, nav home; upload covers 20:21–20:30 only)
* Link healthy: no freeze, no reconnect, longest 5A10 gap 5–6 s (was 7–12 s), ~0.7 writes/s. Ride: score 85,
  206 ml, 43.8 km/l. Link lost 20:29:27 (ignition off).
* Full ride (diag 20:30): Maps steps are 0.1 km above 1 km, 50 m from 1 km to 300 m, 10 m below 300 m, then
  "now" (no number) after 50–60 m. Sent maneuvers: UTURN → 0x00 (should be 0x18 in India), KEEP_LEFT "Keep left to
  take the flyover" → 0x00 (should be 0x13 or 0x02), ROUNDABOUT "continue straight" → 0x47 (should be 0x07).
* **Cluster distance below 100 m shows only the last digit** ("0Xm": 10 → 00m, 25 → 05m in the sweep video).
  So 90…50 m on the ride all read "00m": the rider's "100 → 0 m". Lab distance test needed (5–9999 m, stage 1
  and 3) to find how TVS encodes short distances.
* **Rider's sweep 1 Dec 20:39 (0x1A–0x73, distance = code)**: below 100 m the cluster shows "0" + last digit
  (10 → 00, 11 → 01 … 99 → 09); from 100 m it shows the full number (100, 101, 102 …). Need the encoding TVS uses
  under 100 m: Lab variants (nav [10]/[11] flags, stage 2–4, BCD) and/or a TVS Connect snoop while riding a turn.
* Signal icon: status [2] high nibble was 0 with "phone values" (icon test 5/0 and 5/5 worked). "Phone signal"
  is a fixed 4 in sendStatus; read the real level (TelephonyManager.signalStrength.level, 0–4).
* Lab message test (5B4C) still sends 16 raw characters: no scrolling. Caller marquee works.
* Distance jumps (rider: "200, 100, 0"): wireDistance() rounds to 50 m above 100 m (130 → 150, 120 → 100) though
  Maps already gives 10 m steps below 300 m. Send Maps' distance as is; below 50 m Maps has no numbers ("Turn
  left onto …" = now), so count down from 50 m with the bike's speed.
* "0 m stays after the turn": Maps posts the next step 5–10 s after "now". Rider (1 Dec): NO guessed straight
  arrow; Indian turns can be 10–20 m apart, so show whatever Maps sends the instant it arrives.
* Roundabout: "At the roundabout, continue straight to stay on …" showed the turning icon (parser → ROUNDABOUT
  → 0x47). "Continue straight" at a roundabout must be STRAIGHT; exits by number until roundabout icons are mapped.
* Street flash: shows 11 abbreviated characters once at 300 m. Rider wants the full name scrolled and kept on
  until ~100 m (watch the write rate: ≤ 1 message write/s).

## Arrow pictures 0x1A–0x73 (rider's video 1 Dec 20:40, 2 s each; video t0 = 20:40:00, digits checked)
Blank: 1A–21, 26–27, 2A–31, 3A–40, 48–4C. 22 exit left (lane bars) · 23 exit right (lane bars) · 24 ferry ·
25 circle/roundabout? · 28 no entry (⊖) · 29 U-turn right (hook) ·
**32–39 roundabout exits by direction**: 32 ↑ straight, 33 ↗, 34 →, 35 ↘, 36 ↓/back, 37 ↙, 38 ←, 39 ↖ ·
41–47 curved set: 41 sharp left, 42 left, 43 slight left, 44 S-bend/keep, 45 slight right, 46 right, 47 sharp
right · 4D merge · 4E café · 4F fast food/drink · 50 restaurant · 51 fuel station · 52–58 curved set (52 right
curve, 53 right, 54 slight right, 55 S-bend, 56 hook left, 57 back-left, 58 sharp left loop).
**From 59 to 73 the cluster keeps showing 58's picture** → 58 looks like the highest code (clamp); one check of
80 / C0 / FF in the arrow test is enough, no need to sweep 74–FF.
Use: roundabout "continue straight" → 32, "take the Nth exit" → 32–39 by the exit's direction, U-turn → 18 or 29.
* After a call the cluster shows the caller in the nav panel's top row (~34 s after our last 5B43), then a
  "✕ 50" icon that stays (also seen after the 19:55 caller test). Probably the cluster's missed-call mark.
* 0.10.2 (build 24) released 1 Dec: Lab short-distance test (A–Q, ETA = variant number), decimal sweep seconds.

* **Street name (rider, 1 Dec):** keep the next street on the message line for the whole step, until the turn
  (the space is otherwise empty), not a short flash at 300 m. Plan: show it as soon as Maps gives the step; long
  names scroll once (~600 ms/step), then hold the 11-character short form, resent every 3 s (doubles as the
  keep-alive). Swap on the next step, clear when nav ends. Caller has priority; a song title may take the line
  for 10 s only while > 300 m from the turn, then the street comes back.

* **Coach mode (rider idea, 1 Dec, opt-in, only without navigation):** use the nav panel as an eco/riding game.
  Icons: ↑ 07 shift up, ↓ 36 shift down (lugging), ◎ 08 sweet spot, ⊖ 28 easy on the throttle, fuel 51 + "42 KM/L"
  on the message line, café 4E break after 2 h. Change at most every 3 s, 5A4E on change + 2 s keep-alive.
  Ronin peak torque ~3,750 rpm, power ~7,750 rpm: start with sweet spot 2,500–4,500 rpm, shift-up hint > 5,000 rpm
  at light throttle (gears 1–4), shift-down < 2,000 rpm with throttle opening (gear ≥ 3); tune from ride logs.
  Points per km in the sweet spot, streaks, summary in the Play tab. Turns off when navigation starts.
* **Maps notification fields seen (all logs):** title = "distance · instruction" (landmarks: "Turn left after X
  (on the left)"; "Keep left to take the flyover"), text only on "Arriving" ("at Home"), sub = "Arrive h:mm",
  icon = maneuver picture. Icon hashes: left #07, right #e1, slight right #09 (also roundabout straight: hash too
  weak, use a full bitmap hash), slight left #c4, sharp left #ab, keep left #7d, straight #03, U-turn #6e and #a9
  (two directions), destination #dc, head #23/#7cde3919. Also "Rerouting...". Not in the notification: remaining
  distance, lanes, speed limit, traffic.
  Unused today: landmark ("AFTER TRYSQUA"), "FLYOVER"/"UNDERPASS", "REROUTING", destination name on arrival,
  roundabout exit number, U-turn direction from the icon.

* **Street-name bug (cause):** MapsParser takes everything after the FIRST of onto/toward/on/to. Wrong when an
  earlier "to"/"on" exists: "Keep left to take the flyover" → "TAKE THE FL"; "...after X (on the left) onto 8th
  Main Rd" → "THE LEFT) O"; "continue straight to stay on Embassy…" → "STAY ON EMB". Fix: drop "(...)" first, then
  last "onto" > "stay on" > "toward"; "take the flyover/underpass" → FLYOVER/UNDERPASS; cut at "/". Unit-test these.

* **Text line during a step (rider, 1 Dec):** far from the turn show the road you are ON (= the street of the
  previous step, e.g. "onto Victoria Rd"; "Head east on X" at the start); within 400 m or 30 s of the turn
  (whichever is earlier) switch to the road you turn ONTO. No street in the step → "U-TURN", "FLYOVER",
  "ROUNDABOUT". Scroll ~0.7 s/char with a 2 s pause, hold the start steady under 100 m. Maps' notification has
  only the next step, so the current road is remembered by the app (lost after a reroute until the next step).

* **Ask the rider for feedback** after his first ride with the current/next road text: does he like it, is 400 m /
  30 s the right switch point, scroll speed OK? Add a setting (Next turn only / Current then next) so he can compare.
* **Character test (Lab, next build):** the text line is ASCII today (ascii() drops the rest; Japanese showed "??").
  Send bytes 0x01–0x1F and 0x80–0xFF on 5B4C, 11 per frame, 4 s each, to find hidden glyphs (arrows, °, symbols).
  Pictograms found so far live only in the arrow slot: café 4E, fast food 4F, restaurant 50, fuel 51, ferry 24,
  no entry 28, merge 4D.

* **i-button long press → spoken status (rider, 1 Dec):** voice works (Test voice heard in the helmet); no real
  alert has fired yet (fuel 5 bars, battery 12.3–12.7 V parked), so nothing else was spoken. On long press
  (5A10[11]=4): status [16]=0x20, speak "8:42. Range 164 km, fuel 5 bars, 43 km per litre this ride. Next: right
  in 400 m onto Wind Tunnel Road, arriving 8:27", then [16]=0x50 so the bike clears the press. Second long press
  within 5 s = one-button menu on the text line (items cycle every 2 s, long press picks): CALL, MUSIC, ASSIST,
  HOME, MARK.

* **Maps notification is Android 16 ProgressStyle (verbose dump 1 Dec 11:06):** `android.progress` /
  `android.progressMax` = metres travelled / route length (2573/7376 → 4.8 km left; max changes on reroute) →
  fill the cluster's remaining-distance bytes [6..8] like TVS. `android.ongoingActivityNoti.secondaryInfo` = clean
  street ("Trinity Church Rd", "towards Brigade Cross Rd") → use it instead of parsing the title.
  `chipExpandedText` = distance. Unknown: `secondIcon` (118×118; maybe the "then" turn?), `progressSegments`
  bundles (2–10, maybe traffic colours), `progressPoints` (empty). Next build: log hashes of largeIcon / chipIcon /
  secondIcon and the segment bundle contents once per step to find a "then" turn for back-to-back turns.
* **Side-icon turn hints (rider, 1 Dec: wanted now, was on hold):** during nav, left-type turns use the signal
  icon, right-type the battery icon: 4 bars at 400 m → 0 at the turn, blinking (1/s, doubles as keep-alive) under
  50 m; the other icon empty. Keep left / exit left / fork left: signal icon blinks slowly from the announcement
  (move to that lane early); right likewise. Straight / no turn within 400 m: BOTH EMPTY (rider: icons appear
  only when a turn is coming). Off nav: real phone signal and battery.

* **Remote tests and settings without a new APK (rider, 1 Dec):** the app reads `recipes.json` and `config.json`
  from branch `remote` of the public repo (raw.githubusercontent.com; CI builds only on main, so pushing there
  makes no build). Recipes = Lab tests as data: steps of {frame hex, checksum yes/no, repeat ms, hold s, label,
  ETA marker}, plus switches for extra logging (Maps extras + icon hashes, field watch). They appear in the Lab
  tab, run only when the bike is stopped (speed 0), and are logged by name. Config = tunable numbers (switch
  distance 400 m, scroll speed, coach thresholds, TurnCodes and Maps icon-hash overrides). Checked on app start
  and on "Check for tests". No personal data in either file (public repo).

* **i-button settings (rider asked where, 1 Dec: not built yet):** Ride tab → Settings → "i-button": long press
  action = Speak status / Menu / Voice assistant / Play-pause / Next track / Call favourite / Ride home / Mark
  spot; menu items: pick and order (CALL, MUSIC, ASSIST, HOME, MARK, STATUS), favourites from contacts. Same
  actions selectable for the intercom media button. "Try it" button simulates a long press without the bike.
* **Lab music test (rider, 1 Dec):** Play/Pause, Next, Previous via AudioManager.dispatchMediaKeyEvent (music app
  in the helmet), "Show song" (title on the text line, scrolling), and "Simulate i-button long press". Logs which
  app had the media session and whether the title changed.

## 0.11.0 parked tests (1 Dec 22:40–23:07, live session 20261201-225219 + manual 224331)
* Brightness (rider): 10 = 100 %; from 100 % nothing changes until 5 (50 %); 5→2 dims step by step; 1 jumps back
  to 100 % though "10 %" was sent. So usable levels are 2–5 plus max (≥6). Next build: slider 20/30/40/50 %/Max.
* i-button: every long press reported (5A10[11]=4) and handled: STATUS spoken, ASSIST opened (VOICE_COMMAND), menu
  opened/closed/picked, PLAY_PAUSE, CALL favourite placed, HOME started Maps. The bike still holds 4 for 5–6 s
  (one 14 s) even with our 0x20/0x50 answer, the same as with TVS (5.2/6.7 s): it is the bike's own latch, the
  answer does not shorten it. While 4 is held the bike sends 5A10 ~4/s.
* Caller screen: no clear frame found (empty / spaces 5B43 did nothing); the cluster drops the caller ~5–10 s after
  the last 5B43 by itself. Accept.
* Code 80 / FF after 03: the right arrow stayed → the cluster ignores codes above 0x58 (keeps the last picture).
* Old Lab "Turn text test" A–H: no text (expected, no text area): remove it.
* Short-distance A–Q ran 22:41:52–22:43:17 and the character test ran 23:02–23:03: no result noted yet: ask.
* Icon fingerprints work: "Head toward" big=fda6184a, chip = second = a7a1f76d (same arrow, bigger): secondIcon is
  probably not a "then" turn; confirm on a ride with back-to-back turns.
* **Rider feedback 1 Dec 23:1x (next build):** menu items change too fast (2 s): make it 4 s and a remote setting
  (`menuItemMs`); CALL needs a submenu of several favourite contacts (pick up to 5, names cycle like the menu);
  play/pause did not start music when nothing had played: use the notification listener's MediaSessionManager
  (play() on the last session), else a MEDIA_BUTTON broadcast to a chosen music app, else open it; Ride home →
  saved places (Home, Office, + more) as a NAV submenu.
* Remote recipes `full-sweep-1` (00–7F) and `full-sweep-2` (80–FF): code 1.5 s then blank 0x1A 0.5 s, distance =
  100 + code, so unknown codes show blank and the cluster shows which code it is.
* **Character test video (1 Dec 23:02):** bytes 0x80–0xFF draw dense full-width glyphs that look like Chinese /
  Japanese characters (the cluster seems to read 2-byte CJK text). 0x01–0x1F show small symbols (°, brackets, *, !,
  bars) but the WhatsApp video is too soft to map them. Remote recipes `japanese-text` (やしか / 日本 / ヤシカ in
  Shift-JIS, GB2312, UTF-8) and `low-symbols` (4 per screen, photos) added. If one encoding works: show Japanese
  caller names as-is instead of English-only.
* A–Q short-distance test: rider reports no letter showed 45 m (his video was the old turn-text test at 23:04).
  Keep "clamp100".
* Recipe format limit: one `checksum` flag per step, so a nav frame (needs one) and a status frame (must not have
  one) cannot share a step. Next build: allow `{"hex": "...", "checksum": true}` per frame. `turn-hints` recipe
  therefore sends status frames only (icons, no arrow); its clock shows 12:00 during the test.
* **Start-up video (1 Dec 23:35):** segment test (all LCD segments, 8888 / 999999), then the dot-matrix panel shows a
  RONIN logo bitmap and "HAVE A SAFE RIDE!" (17 characters wide). Speed, rpm bar, odometer, gear are fixed LCD
  segments driven by the bike: not drawable from BLE. The dot-matrix panel is pixel-capable but only reachable
  through known frames (text lines, arrow codes, phone icons/numbers); no bitmap frame known. Recipe
  `text-id-scan` (5B 40–5F, skipping 43 caller and 4A status) looks for more text places and widths. Not scanning
  5A ids (commands like brightness: could change bike settings).
* Rider wants useful speed / engine-time stats on the cluster (next build): ideas: 0–60 km/h timer, top speed,
  ride and engine-on time, idle time, km/l, engine °C, Smooth score, rotating on the text line when not
  navigating (and on the i-button STATUS).
* **Rider (1 Dec): use the nav panel better.** The "PM" under the ETA is wasted space; use the text line for
  arrows/hints instead of (or with) the signal/battery icons. Recipe `nav-fields` (22 single-byte changes of
  5A4E, distance 300 + 10·i marks each) looks for a hidden field (remaining distance?) or a way to reuse the PM
  spot. Next build option "Turn hint style": icons / text chevrons ("<<<< 80" / ">>>> 80", or real arrows if the
  low-symbol photos show any) / both. In 24-hour clock mode the PM disappears (blank, not usable).
* **Low-symbol close-up video (1 Dec 23:32):** codes 0x01–0x1F do not draw clean single symbols: the line turns
  into dot clutter, and stray ASCII (# $ % & ' ( )) shows where only spaces were sent. Control bytes seem to be
  read as 2-byte sequences. Not usable. Arrows / ° may come from the CJK font instead: recipe `cjk-arrows`
  (→←↑↓° in Shift-JIS 81A8 81A9 81AA 81AB 818B and GB2312 A1FA A1FB A1FC A1FD A1E3).
* **Full sweep with blanks (1 Dec 23:1x video):** pictures exist ONLY at 00–19, 22–25, 28–29, 32–39, 41–47, 4D–58;
  everything else (1A–21, 26–27, 2A–31, 3A–40, 48–4C, 59–FF) is blank. 0x25 is an arch (tunnel?), not a circle:
  config.json now maps plain ROUNDABOUT to 0x32 (code fix in the next build). The earlier map is otherwise confirmed.
* **Rider (1 Dec): mark tests.** Interim: recipe titles carry "NEW · " / "✓ done · " (edited by hand on the
  remote branch). Next build: the app remembers which recipe ids it has seen and run (Prefs), shows a NEW badge,
  "Ran 1 Dec 23:05" / "Not run yet", and sorts new ones first.
* **24-hour clock does not work (rider, 2 Dec):** status [9] 0x10/0x11 (our guess) still shows 12 h + AM/PM; TVS
  only ever sent 12 h (0x01). Recipe `clock-24h` tries [9] = 00…FF and bytes 11/15/17 with hour 23 and minute =
  test number. If nothing works, remove the 24 h switch (the Ronin may be 12 h only).

## Bugs from the 1 Dec 19:52 session (0.10.1, no freezes in 10 min: keep-alive works)
* Telemetry ride mode: 5A11[17] is 0x61 now → rainMode = null. Decode the low nibble.
* Lab message / rider-name tests send the raw 16 characters (no scrolling): use the marquee like the caller.
* Caller test: the cluster keeps the call screen for a while after the last 5B43 (no "call ended" frame known).
* Both number slots point at status byte 10 (probe answers 11/11 then 22/22), so they overwrite each other; the
  panel shows "✕ 50" which matches neither byte. Redo the number test. Bike volts ×10 = 123 is capped at 99.

Rider declined: last parked location, document vault / DigiLocker, service booking, tour planner.
Later, own build: crash alert. Not wanted now: papers reminders, expense log, ride sharing, rain check.

## Live logs
Log tab → "Share live to GitHub" uploads new log lines every 20 s to the rider's private repo
`chitu98/RoninLink-logs` as `live/<session>/NNNN.txt` (+ `0000-report.txt`, `9999-report-end.txt`).
Follow a session with `gh api repos/chitu98/RoninLink-logs/contents/live/<session>`; list everything with
`gh api "repos/chitu98/RoninLink-logs/git/trees/main?recursive=1"`. A `SHARE beat` line every minute gives link,
speed, rpm, gear, frame count and nav. "Upload now" without a session writes `live/manual-<time>/{report,log}.txt`. Logs hold caller names and
destinations: never copy them into the public repo.

## Rider's workflow
Tests parked with the Lab tab, adds notes in the app, sends **Log → Export diagnostics** zips
(`logs/`, `crashes/`, `logcat.txt`, `report.txt`). `tools/ronin_decode.py` decodes logs to CSV.

## Don'ts
* Do not copy code from RideLink (source-available, view-only license). Facts verified on this bike are fine.
* Anything needing rider attention (games, tests) runs only when the bike is stopped.
