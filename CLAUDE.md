# RoninLink: notes for coding sessions

Open-source Android companion for one rider's **TVS Ronin** (BLE name `TVS0112232682`), replacing TVS Connect.
Kotlin + Compose, single `app` module. Read `PROTOCOL.md` first: it holds everything known about the cluster.

## Lessons: read before coding (rider 6 Dec 2026: "why do fixed things break again?")
General rules for any project are in `LESSONS.md` (read it too); the list below is this app's own history.
The aim: one rider on a moving bike, phone locked in a pocket, often no helmet. The app must never crash or lock the
rider out, must recover by itself, and everything on the cluster must be readable at a glance. A fault in the app must
never get in the way of riding.
1. **Prove the cause first.** Quote the log lines or code that show it before writing a fix; no "probably" fixes.
   (0.22.2 shipped a drag fix for overlapping Lab cards; the real cause, a Box stacking several cards since 0.21, was
   in the code. 0.22.3's "not found" fix for the companion dialog was also a guess.)
2. **Replay what the rider saw.** Before a release, decode a real ride log's `TO BIKE 5B 4C` text lines and spoken
   lines and read them as the rider would (gibberish `1 MN RD / P` and `> NOW` for 50 s survived the 4 Dec "clean
   text" fix because nobody read a whole ride).
3. **Every Android entry point is guarded.** Services, receivers, companion callbacks: runCatching + a log line,
   startForeground on every start, inputs normalised (companion MAC addresses are lower case; `getRemoteDevice`
   throws). `CrashGuard` turns presence off after 2 crashes; keep such a kill switch for any background feature.
4. **New connection = fresh state.** Per-connection state (ride mode, last speed frame, menu, gestures) is reset at
   connect; never compare against a value from the last session.
5. **Check interactions.** A new option must not silently switch off an older feature (the voice-device gate muted
   ENGINE/TRIP/STATUS answers). Every answer must also be visible on the cluster, not only spoken.
6. **One source per setting.** Remote config overrides app defaults (modeLongMs 4000 vs 2600 broke MODE hold): change
   both or neither.
7. **Cues must be distinct.** A cluster cue that looks like the normal icon is no cue (steady warm-up bars = phone
   battery). Use change (blink/pulse) and a clear end state.
8. **Think about restarts and updates**, not only the normal start (no reconnect after an in-app update, 5 Dec).
9. **Audit the whole app, not the diff.** CI only compiles and runs pure tests; Android glue is never exercised. Before
   a release run `tools/audit.sh` (also a CI step) and read every new Android call as if it fails. 7 Dec: Share crash
   (file outside the FileProvider folder) crashed 3x, and safe mode's Open normally looped (shared settings cached per
   process + `apply()` then process exit). Safety features need the same care as features.
10. **Two processes = no shared settings.** Anything `:safe` and the main process both read lives in a file.
11. **UI = the approved mockup, element by element.** Before saying a page "follows the mockup", list every element of
   the mockup and find it in the code; never put a new header on top of the old card (0.25.0 Log/Fuel did, rider 8 Dec).
   Nothing heavy while drawing: Bluetooth lists, TTS voices, files go to a background `produceState` (Voice page 100 ms).

## Build and release
* CI (`.github/workflows/build.yml`) runs `testDebugUnitTest` + `assembleRelease` (0.24.0: R8 on, `proguard-rules.pro` keeps
  all `dev.roninlink.**`) on every push to `main` and republishes the pre-release **`latest`** with the release APK, still
  named `RoninLink-debug.apk` (older updaters download that name: never rename it). The rider installs from
  `releases/download/latest/RoninLink-debug.apk`.
* `versionCode` = 1000 + GitHub run number (automatic). Bump the "0.12.0" name in both `app/build.gradle.kts` and
  the workflow's version.json line together.
* **Signing**: CI signs with the permanent key from repo secrets `SIGNING_KEYSTORE_B64` + `SIGNING_PASSWORD`
  (alias `roninlink`). Without them the release is not published. Never change the key: phones refuse the update.
* **In-app updater** (`Updater.kt`): reads `version.json` from the `latest` release, downloads the APK and installs
  through PackageInstaller. INTERNET is used for this only.
* `protocol/` is pure Kotlin (no Android) and has JUnit tests built from real bike frames. Keep it that way.
* **Screenshots** (0.25.2): `app/src/test/.../ScreenshotTest.kt` (Robolectric, sample data, S23 size) draws Home, Bike,
  Settings (+ Voice, Look), Log, Fuel, Rides, Lab into `app/build/screenshots`; CI step "Screenshots" (not a gate) uploads
  artifact `screenshots` and force-pushes them to branch `screenshots` (`git fetch origin screenshots`; the artifact host is
  blocked in cloud sessions). Before any UI release: fetch them and compare every page with the mockup (Lesson 11). New page = new `@Test` line. Gate = protocol tests only.

## Confirmed on the bike (30 Nov 2026)
Reading: all of `5A 10/11/18/19` as in PROTOCOL.md. Writing (XOR 0xEB on bytes 2..18): turn arrow `5A 4E` + checksum
(right arrow, code `03`), clock `5B 4A`, rider name `5B 52`, caller `5B 43` (10 characters wide, app scrolls longer
names), message line `5B 4C`.

## Open work (in order)
1. **Number displays**: the phone panel has two 0–99 numbers (missed calls, messages). Cluster tab → tap one → 30 s
   probe finds their status bytes; then the rider picks what they show (phone counts, Smooth score, engine °C, …).
   Turn text `5B 4F`: the Ronin has no text area in the nav panel (photo, 1 Dec), so it is closed.
2. **i-button**: 1 Dec test (stopped, idle): no switch byte changed and no 5B frame came. Next: status `[16]`
   voice-assistant flag on (Lab switch) and repeat. Lab "Button finder" logs every change of `5A10[11-13]`, `5A11`,
   `5A12` and any 5B frame. Then: call accept/reject
   (TelecomManager, ANSWER_PHONE_CALLS), favourite contacts by gesture (TelecomManager.placeCall, CALL_PHONE),
   voice assistant (may need SYSTEM_ALERT_WINDOW), Ride home on a gesture.
3. **Arrow codes**: only `03` confirmed; arrows disappear around `0x1D`. Map 00–1C with the Lab sweep + video, then fill `TurnCodes`.
4. **Signal/battery icons**: Lab icon test (0/0, 15/15). Rider wants the space reused (hide, or turn countdown).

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

## Done in 0.17.0 (3 Dec 2026)
Rider's picks M1 M2 M3 M5 + I1–I6 + I11 + smart order. `protocol/ModeGestures.kt` (Press/Single/Double/Many/Long
from 5A10[11]=3 edges and 5A11[17] toggles; `modeIdleMs`/`modeLongMs` in config.json), `MenuOrder.kt`, `WarmUp.kt`;
Rev Match from 40 °C once idle <=1600, >4000 targets only >60 °C; LiveShare.uploadNow retries 3x, newest first.
STOP NAV fires Maps' notification "Exit" action; ANSWER/REJECT need ANSWER_PHONE_CALLS; SHARE ETA needs SEND_SMS
(+ location optional). The app cannot set Urban/Rain: after MODE presses in the menu it tells the rider.
Remote bench scenarios: mode-hold, mode-double, mode-parked-info, mode-menu, menu-new-items.
0.17.1: `Trips.kt` + `protocol/TripMeter.kt`: Trip A/B snapshots (trips.jsonl, in backups), app "long ride" and
"since refuel" meters from Trip B increments (5A19 trips wrap at 999.9 in the frame), catch-up from ODO/Trip B
after riding without the phone, auto snapshot when a bike trip drops. No trip/ODO write exists: never add one.
Rider tried the Disha app before 1 Dec: it changed the clock and trip data.
0.17.2 (3 Dec ride: 6/7 NAV picks and ASSIST failed with the phone locked, screen off): `WakeActivity` (show when
locked + turn screen on + requestDismissKeyguard, then start Maps/assistant; hands-free voice search when locked).
Places flat in the main menu, `MenuLearn` (picks per hour, decay 0.97), MODE in menu = back one item, hold 2.6 s
= up/close (3.3 s hold did not toggle the mode), helmet beeps for presses, `menuIcons` in config (no home icon exists).
Icon picker (`protocol/Icons.kt`, Prefs `icon_COACH_*` / `icon_MENU_*`). Snoop 1 Dec 19:40 re-parsed: only 5B5C (city,
once at connect) is unused; no picture data, no nav-end, no trip/ride-mode/i-button-enable writes.
0.17.3: `protocol/FuelTank.kt` (fuel counter + logged litres + fixed points full/low-fuel blink, learned litres per
bar, range Checks), ride km from Trip B, ride km/l from 3 km, cluster labels RANGE (app range; bike DTE never on the cluster or spoken: rider 3 Dec) / RIDE / TRIP A.
3 Dec ride: DTE 145 -> 136 over 8.2 km, 4 bars, ~43 km/l: bike DTE looks ~45 % low (rider fills partly, 14 L tank).

## 0.18.0 restructure (3 Dec 2026): how to add things now
* Tabs: Ride (live only), Bike (data/chain + cluster/bench), Settings (`SettingsScreen.kt`: sections + search),
  Tools (Lab/Games/Log). Do not put settings back on the Ride tab.
* A simple on/off option = one line in `SettingsRegistry.toggles` (key, title, help, default); read it with
  `Prefs.bool(ctx, key, default)`. Custom settings go into a Settings section.
* A feature = a class in `features/` implementing `RideFeature` (onSample, onLinkLost) + one entry in
  `RideService.features`; it talks to the bike only through `RideHost` (flashText with a priority, say).
* Text line: `flashText(text, seconds, priority)`; `protocol/LineArbiter` decides (MENU > ALERT > TURN > GUIDE >
  INFO > SONG > COACH; nothing ≤ TURN near a turn; while a caller shows only ALERT/MENU).
* Checks: open/keep the draft PR from the work branch: CI compiles + tests without releasing; merge to main = release.
* 0.19.0 written (A–I below; G = `menuResendMs` in config.json, try 2000 to see if the 3–6 s frame gaps drop).
  Agreed list: A voice choice, B spoken menu (on/off), C clean text (no `|`), D safer calls (grace ≤ 1/3 item,
  "Calling X" 2 s, MODE cancels), E fast connect (direct connect retries instead of autoConnect only: RETRY took
  5 min on 3 Dec), F+I value/bike finder (Lab), G fewer writes test (remote), H audible cues (spoken ok/ready or
  longer beep on the TTS audio path). SHARE ETA unchanged (rider likes it).
* 0.20.0 (4 Dec): Bike finder results: 5A11[13] indicators (bit1 L, bit2 R, hazard both), 5A11[2] bit4 side stand,
  5A11[6] bit0 run flag (kill switch; the 3 Dec 20:24 stop = kill switch next to MODE), 5A11[3] 64/65 clutch or horn,
  5A11[14] info page, 5A19[14] = cluster average speed. Not sent by the bike: engine hours, brakes, high beam (engine
  off; retest engine on). No missed-call/message counters on the Ronin, 5B5C city text shows nothing, battery icon
  0-4 only (5+ blank), signal max 4, brightness pulse clearly visible. Pending rider tests: i-button hold length, MODE
  fast switching (bench). Reports in reports.jsonl (menu REPORT, SpeechRecognizer, RECORD_AUDIO).
* 0.21.0: `protocol/MenuPlan.kt` (boosts: last pick 2 min, ENGINE warming, FUEL low, TRIP/SMOOTH just stopped; NEXT only
  with music; moving = max 5 + MORE submenu), late-window picks not learned, first item +1 s; `Dropdown` in SettingsUi
  for long choice lists; every tab reorderable via `ReorderColumn` + `Prefs.cardOrderFor(page)`.
* 0.22.0: `BikePresence.kt` (CompanionDeviceManager association of the saved bike + startObservingDevicePresence;
  `BikePresenceService` starts RideService on onDeviceAppeared), `RoninBle.giveUp` stops after the 10 direct tries
  when presence is on, `HelmetReceiver` (ACL_CONNECTED of a voice device starts the connect), connect notice.
  Rider declined (5 Dec): JioTag Air (Apple Find My only), parked-location pin.
* 0.22.1 (5 Dec ride: ENGINE/TRIP/STATUS only spoke; helmet not connected = silent): `protocol/ActionPages.kt` pages on
  the text line (GUIDE priority, 3 s each) for ENGINE/TRIP/STATUS/SMOOTH; warm-up time (UP / WARM 6M57S) from
  `WarmUp.sinceStartS/secondsTo`; log line when TTS is muted by the voice-device gate.
* 0.22.2: `ReorderColumn` drags only by the ≡ handle (try/finally ends cut-off drags); `LabToRun.kt` To run card
  (`RideHub.goTo` = "bench:<id>" opens the bench scenario; Prefs `bench_ran_<id>`); delete Undo. 5 Dec finder (engine
  idling): 5A11[13] bit3 = high beam; front brake and PASS not sent.
* 0.22.3: `ReorderColumn` wraps each slot in a Column (Lab extras emits several cards: they were stacked in the Box);
  character test removed; `ClusterSlots.warmCue` on battery + signal (blink every 2 s while warming, 4 bars 60 s after
  80 °C; status every 2 s only then); brightness pulse at a real i-button long press (bike's listening screen covers
  text); signal = strongest cell, 0 -> 4; voice device = Dropdown; presence Turn on disconnects first + TVS name filter;
  `UpdateReceiver` (MY_PACKAGE_REPLACED reconnects); 3 s settle after connect (`ModeGestures.reset`); stall watch from READY.
* 0.22.4 (crash loop after presence association, 6 Dec): `AssociationInfo.deviceMacAddress` is lower case and
  `getRemoteDevice` throws on it: `RoninBle.connect` upper-cases + `checkBluetoothAddress`; `onStartCommand` always
  startForeground + runCatching; `CrashGuard` (App start: logs `ApplicationExitInfo` as EXIT lines, 2 crashes in 10 min
  -> presence off, Prefs `presenceAutoOff`), Log page crash card + Share. `StreetText.short` tries readable first
  (drops "/ second name"), `NOW_MAX_MS` 8 s for steps without a distance (`RoadTracker.stepAgeMs`). Share live interval
  `protocol/ShareInterval` (AUTO: 10 s riding/nav, 60 s parked, 300 s no bike; Prefs `shareEvery`).
* 0.22.5: crash reports uploaded at the crash (`CrashGuard.uploadAtCrash`, live/crash-<file>, pending ones at next start);
  `SafeActivity` in process `:safe` (App.onCreate starts nothing there), launcher shortcut "Safe mode"; 3 crashes in 10 min
  -> Prefs `safeMode` (MainActivity redirects, RideService/receivers/presence do nothing) until "Open normally".
* 0.22.6: `protocol/MenuSlots` (4 fixed slots AUTO/PLACE/CALL/MUSIC + MORE, Prefs `menuSlots`, `placeSwitchHour` 14,
  toggle `fixedSlots`), `protocol/DashPages` + `features/IdleLineFeature` (Dash at Priority.IDLE on a free line, toggle
  `dashIdle`, menu DASH = `RideHub.dashSession` for the ride), `protocol/LineQueue` (GUIDE/ALERT that could not show wait
  90 s; RideHost.lineFree/takeQueued), `Perms.kt` (one permission list, `failText` for the cluster), Settings sections
  Permissions / What's new / Reports (moved from Log), voice sections merged, icons under the menu section, Lab dev cards
  behind toggle `devTools`; `lookWatch` stops the service after `stopLookingMin` (3) without the bike (replaces the
  presence giveUp); ACTION_CONNECT ignored while connecting (<15 s) / connected; presence wake-ups deduped (3 s);
  `protocol/IButtonAnswer` A/B/C via remote config `iAnswer`, `IBUTTON hold x s` logged; warm cue wins over turn hints
  farther than `hintWindowM`; empty ReorderColumn slots take no space.
* 0.22.7: `SafeOpen` (only place for startActivity/getUriForFile; share copies into cache/export), safe mode = file
  `files/safe_mode` (+ `safe_cleared`), update ends it, safe screen Install update; crash files carry `Visible:`, only
  background crashes count; service scope + LiveShare + hub scopes have CoroutineExceptionHandler, service loops via
  `keepRunning` (restart after 2 s); GATT connect/write and notification callbacks guarded; `tools/audit.sh` in CI.
* 0.22.8: `IconThumb(code)` (ClusterScreen.kt, reuses `drawArrow`) in the icon list and as `Dropdown(leading = …)`; drawings for 25/44/4D/52/55/56/57.
* 0.23.0 (new look, rider's mockup v4 C, 7 Dec): `ui/theme/Look.kt` (accent list + 5 background levels, every grey derived
  from the background; prefs file `look`), `RoninTheme` always uses it, `cardBorder()` = null, Corner 16 dp;
  `ui/theme/LineIcons.kt` (own thin line ImageVectors); `HomeScreen.kt` (HomeTab, StatusCard, BikeHero + shadow,
  BottomBar, LookSettings); Ride tab = HomeTab + detail pages (connection/rides/fuel/trips/chain; the old Ride body is
  `ConnectionDetail`, without its own scroll); `BikePhoto.kt` (files/bike_photo.png, never in the repo: TVS photo is
  TVS's; `Backup.pushPhoto`/pull on restore to backups/bike-photo.png); toggle `homeNumbers` (C/A). Nav: WakeActivity
  "lock screen stayed" -> `speakLocked` (UNLOCK PHONE + pulse), `expectNav` 20 s check (NAV FAILED), Perms row `unlock`
  (Prefs `unlockSeen`).
* 0.23.1 (step 2): `Pages.kt` (PageTitle, ListRow, RowsCard, ThinBar, BikeLive, RidesList, ToolsSwitch); BikeTab = BikeLive +
  ChainCard (bar) + rows to cluster/all data; Settings = one RowsCard, a row opens the section as a page (no reorder);
  Tools = ToolsSwitch; home chevron icon, bottom bar 76 dp.
* 0.23.2: TRIP + SMOOTH merged into DASH (rider 8 Dec): `DashPages` ends with SMOOTH; menu DASH = one round now + spoken
  (`dashText`), no per-ride on/off (`dashSession` gone); `IAction.merged()` maps saved TRIP/SMOOTH to DASH; MenuPlan justStopped -> DASH.
* 0.24.0 (8 Dec ride + "UI fluidity, 120 Hz"): release build + profileinstaller; `FrameWatch` (top refresh mode while
  visible, `FRAMES <tab/page>` log per minute); `RideHost.roadNameOnly` (only the road name holds the line, turn > 400 m):
  queued GUIDE/ALERT and, toggle `dashOverRoad`, one Dash page per 20 s when the turn is > 1 km cover it; `lineFree` is
  false while navigation owns the line; flashText pauses the road line; long road names scroll once (`scrolledRoad`,
  reset at READY) then hold `StreetText.short`; `WarmUp.spoken` (toggle `warmUpVoice`), `WarmUp.HOT_C` 110 for page +
  `HotEngineFeature` (toggle `hotEngineAlert`, rearm < 100 °C, 10 min gap); UNLOCK (was 12 chars); USED/COST from 10 ml.
  Look stores ARGB (`accentArgb`/`backgroundArgb`, old index keys migrated), presets incl. Black, `ColorPickerDialog` +
  `SwatchRow` (ColorPicker.kt), background capped at HSV value `BG_MAX_VALUE` 0.30 (text is always light).
* 0.25.0 (page mockups v5): `ui/theme/Controls.kt` PillButton/TonalButton replace Button/OutlinedButton everywhere
  (use them, not Material's); switch rows = label (weight 1) then Switch; `AppShapes` medium 22 dp (cards), extraSmall 14 dp
  (fields); Pages.kt: PageTitle round Back, SectionLabel, Chip, RollText, PageSwitch (slide pages; Ride tab `RidePage`,
  Settings sections), FuelHero; Log lines in one card (no LazyColumn spacing; blocks get a Spacer); manifest
  enableOnBackInvokedCallback (predictive back; never override onBackPressed, use BackHandler).
* 0.25.1: `SoftField` (filled TextField) + `AppSlider` (thin track, round knob) in Controls.kt replace OutlinedTextField/Slider
  (ColorPicker keeps its gradient Slider); `FuelPage` (FuelHero, REFUELS list, Add refuel / Fuel price dialog, FuelCard
  details with `showActions = false`); Log = LiveShareCard (dot/status/switch, setup row) + Upload now/Export zip + chips
  + `LogLine` preview of 40 (`LOG_PREVIEW`) + RowsCard (crash/notes/backup/advanced); `ToggleRow` + grouped `FeatureToggles`.
* 0.25.2 (9 Dec logs): `RoninBle.recoverFreeze` (close, link down 3/10/30 s, then `onStuck` = spoken + notification;
  `FREEZE` log line with repeated frame type, last write, speed/rpm/switch, menu, nav) replaces the instant `reconnect` that
  looped 70x; clock: `clockBurst` at READY (+4/+8/+15 s) and on switchCode 128 -> other (+3/+6/+12 s), status at every
  minute start; fuel history: `FuelModel.logRefuel` (keeps tank before/after in Prefs `refuelSnap`), `editRefuel`,
  `deleteRefuel` + `redoRefuel` (Prefs `refuelRedo`), `recalibrate` (counter scale from all full-to-full pairs, rides
  before the second fill only), `reapplyLast` (before-level + corrected fill - used since; old entries: wrong full ->
  `forgetLevel`); RefuelForm(initial) edits; never call `Refuels.add` directly for a real fill-up.
* Undecoded (survey 3 Dec): 5A10[7] avg speed?, [9]=116 top?, [8]/[13]=37, 5A11[3] brake/clutch?, [5] hi nibble,
  5A19[13..14] 7964/7965; found: 5A12[6] accel −2..+2, 5A11[6]/[15] + 5A19[7] engine-running flags.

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
Rider declined: last parked location, document vault / DigiLocker, service booking, tour planner.
Later, own build: crash alert. Not wanted now: papers reminders, expense log, ride sharing, rain check.

## Live logs
Log tab → "Share live to GitHub" uploads new log lines (every 10 s riding, 1 min parked by default; Upload every) to the rider's private repo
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
