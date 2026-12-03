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

## HANDOVER (3 Dec 2026): start here in a new session
**Released: 0.16.0 (build 33)** on main (test bench in the Cluster tab: built-in + remote `scenarios.json`
scenarios, replay of logged rides, route to any place via Geocoder + OSRM, ✓/✗ marks logged as `TEST …` lines,
MODE-button counters). 0.15.1 (theme, backup/restore, menu order, timing settings, flyover fix, auto-verbose nav,
diag-zip upload) is merged into it. Work branch `ccr-7db8dfe8-xdqvnz` = main. Build only when the rider says "go".
Branches: `main` builds + releases, `plan/next-build` notes (no build), `remote` config/recipes/scenarios (no build).
Keep replies short, avoid reading big files whole (grep).

**Waiting for the rider:** test-bench results + MODE test via Log → "Upload diagnostics zip"
(`live/diag-<time>/RoninLink-diag.zip` in `chitu98/RoninLink-logs`). Last live uploads (manual-20261202-2236xx)
stop at part 11 / 20:33:36, so they hold no TEST lines.

**Next build = section "Next build after 0.16.0" below** (upload retry, warm-up guide, rev test thresholds) plus:
* **MODE button + i-menu ideas (offered 2 Dec, rider has NOT picked yet; ask).** Every MODE press toggles
  Urban/Rain (5A11[17] 0x41/0x43, press = 5A10[11]=3), so only harmless uses: M1 double press = configurable
  shortcut (mode ends unchanged); M2 single press while i-menu open = next item, app restores ride mode;
  M3 parked press = cycle info line (DTE/fuel, trip, engine °C/warm-up, battery V, ETA); M4 Rain mode on = speak it,
  earlier turn warnings, rain auto-reply text; M5 long hold (if it doesn't toggle) = back/cancel.
  New menu items (current: STATUS ASSIST MUSIC NEXT SONG CALL NAV MARK; `IAction` in Prefs.kt, `topMenu()` in
  RideService.kt): I1 NAV INFO (speak next turn/dist/ETA), I2 STOP NAV, I3 SHARE ETA (SMS + location to a
  contact), I4 FUEL (nearest pump + range), I5 TRIP stats, I6 ENGINE temp/warm-up, I7 PREV SONG / VOL±, I8 DND
  (auto-reply + block calls), I9 VOICE NOTE (15 s + time/location), I10 BRIGHTNESS day/night, I11 ANSWER/REJECT
  while ringing. Context ordering: ringing → answer/reject; navigating → NAV INFO/SHARE ETA/FUEL/STOP NAV;
  music → NEXT/PREV; else rider's order. Recommended: M1 M2 M3 + I1 I2 I3 I4 I11 + context ordering.
  Parked-location was declined earlier by the rider: don't add it.

**Privacy:** never put addresses, destinations, caller names or log road names into the public repo (a commit was
blocked once for this; tests use made-up "Sample …" names). `GuidanceTest.kt` ~78–94 still has a real road name:
replace before sharing widely.

## Older handover (2 Dec 2026)
Released: **0.15.0** (2 Dec). Branches: `main` (code, every push builds + releases), `plan/next-build` (this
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


## Next build after 0.16.0 (agreed 2 Dec 2026 night; build only when the rider says go)
0.16.0 (build 33, test bench) is on main and published. Waiting for the rider's test-bench results (diag zip).
1. **Live "Upload now" stops at part 11** (both 22:36 uploads end at 20:33:36; no TEST lines visible). `LiveShare.uploadNow`
   breaks on the first failed part. Fix: retry each part 3x with backoff, ~1 s pause between parts, show the failed part
   in the UI, upload newest part first. "Upload diagnostics zip" (one file) is the workaround meanwhile.
2. **Warm-up guide** (rider: rev test's 50 °C felt too high). Evidence (2 Dec log, 5A18[8]-40 = engine °C, [7]-40 = intake):
   10:56 start, air 24 °C, fast idle ~1640 rpm: engine 31/43/52/60 °C at 1/2/3/4 min idling (~10 °C/min), idle
   settles ~1500 near 60 °C. 20:21 start, air 27 °C: 30 -> 42 °C in 1 min. 14:22 ignition on, engine OFF: stuck at 35 °C
   for 13 min (likely the rider's "stuck at 34" case). Riding: 70 °C ~5 min, 90 °C ~10 min, fully warm 100–114 °C.
   Agreed rules (targets are engine °C, same in every season; only the time changes):
   * Ride off when engine >= 35–40 °C **or** 60 s idle (air > 25 °C: 30–45 s; air < 15 °C: 90–120 s), idle steady.
   * Below 70 °C: gentle, < 4000 rpm, no hard throttle. 70–80 °C: normal, no redline. >= 80 °C: fully warm.
   * Rpm is an indicator, not a target: fast idle (~1700+ cold, higher in BLR winter mornings 14–17 °C) dropping to
     ~1500 = ECU says warm enough. Never rev a cold engine in neutral; long idling only wastes fuel.
   * Air temp = intake °C at key-on (no internet needed). Winter estimate: ~7–8 °C/min idle, 40 °C in ~3 min.
   Build: start guide on cluster text line + phone (WARMING UP -> RIDE EASY <4000 -> WARM), log warm-up per start
   (air, start °C, time to 40/70/80 °C, fast-idle rpm) to tune the table with real winter data.
3. **Rev test** (`protocol/Games.kt` MIN_ENGINE_C = 50): require engine running (rpm > 0, else "Start the engine"),
   allow from 40 °C once fast idle has dropped, targets > 4000 rpm only above 60 °C.
4. Later, depending on the MODE-button test: MODE as "next item" in the menu, nav info on press, stats cycle, double press.
5. Before sharing the repo widely: replace the real road name in `GuidanceTest.kt` (~lines 78–94).

## 0.15.1 (2 Dec 2026, branch `ccr-7db8dfe8-xdqvnz`, not merged/built yet: merge to main when the rider says go)
Material 3 theme (`ui/theme/`: dark-first #0D0F12 / cards #161A20 + outlineVariant border / amber #E8A33D, light
scheme, `RoninTheme.ext` good/ok/bad/stopped, `LiveValue` tnum, `Corner` 12 dp on cards and buttons; cluster face
colours kept). `Backup.kt`: backup JSON (prefs "ronin" minus shareToken/shareRepo + rides.jsonl + refuels.jsonl),
save/restore via SAF, push/pull `backups/backup-<time>.json` in the log repo (opt-in after each ride from
`Rides.save`), restore merges rides/fill-ups by start/t; rides CSV. README rewritten, CHANGELOG.md added; CI release
notes = top CHANGELOG section. Never compiled here: check the first CI run.

**Before sharing the repo widely (rider 2 Dec, not now):** `GuidanceTest.kt` (~lines 78–94) uses a real road name
from the rider's rides; replace with made-up names. Never put log addresses/destinations in new code or tests.
In-app Timing (0.15.1): `Remote.Local` overrides menuItemMs / textArrowBelowM / arrowFlashMs (prefs `local_*`).
Rider asked: flyover cue sticky on the text line (proposal sent 2 Dec, awaiting answer; need a log with a flyover).

## Done in 0.13.0 / 0.14.0 (2 Dec 2026)
0.13.0: shortDistanceMode "tens" (remote config set to tens: 90 m -> "09"), text-line arrows within 100 m
(`turnArrows`, `textArrowBelowM`), no caller frame for outgoing calls (callType / Actions.lastCallAt), i-button
menu waits for the bike's release (listening screen) and picks the previous item if the press came <2 s after a
change (`menuPickGraceMs`, `menuReleaseWaitMs`). 0.14.0: arrows shrink 5→1 (one per 20 m) and flash with the street
every 1.5 s (`arrowFlashMs`), fuel card + Refuel form (`Fuel.kt`, refuels.jsonl, per fuel type, tank to tank),
release notes popup + Log tab card (`ReleaseNotes.kt`: add notes every build), drag-to-rearrange Ride cards
(`ReorderColumn`), ride colour strip (`Slice`/`TimelineTracker`, 15 s), Lab Done/Delete.
Settled 2 Dec: cluster rotates AVG SPEED / ride time itself (TVS too); ETA spot = arrival time computed by the
cluster (can't draw); Japanese / CJK arrows don't work; empty caller frame doesn't clear the missed-call mark.
0.14.1: assistant/Ride to need SYSTEM_ALERT_WINDOW (background activity starts), stop stats on the text line
(`stopStatsAfterMs`, ride km/l, km, app range), ride-end notification, app range (`Fuel.range`: fill-up tracking
clamped to gauge bars ±1.5 L × recent 300 km km/l, `Calibration` learnt per full-to-full fill), DTE honesty
(`dteRatio`). 0.15.0: Cluster tab = replica (`ClusterScreen.kt`, `Mirror` decodes every sent frame, route preview, link health;
layout from owner's manual p.46–47). Manual: missed-call/message numbers are per-ride counts; Info long press
answers calls, short rejects. Next session: Material 3 theme pass (rider's prompt); later idle nudge, tyre reminder;

indicator / high-beam bits (rider to toggle parked with notes; read only, never control lights).
Open: AM/PM under ETA wrong in the morning (test idea: clock 10:00 + AM flag with ETA 10 / 150 min, other [9]
values); `clock-24h`, `turn-hints` not run; missed-call mark clear (try ignition off/on); cluster tab A/B; stats.

## Key facts (details and evidence in HISTORY.md: grep it, don't read it whole)
* Link: bike's BLE freezes ~10 s after the phone's last write → keep-alive status 5B4A every ≤3 s; watchdog = same
  frame repeated ≥10 s. Nav: 5A4E on change + every 2 s, no 5B4F. No nav-end frame (TVS just stops).
* Status (TVS): `5B 4A 44 50 00 00 HH MM SS 01 00 00 DD MM YY 00 xx 00 00`, 12 h, [9]=01 PM. [16] 0x20 busy / 0x50
  done (i-button answer). Brightness `5A F1 LL` no checksum; only levels 2–5 dim, ≥6 = max.
* Bike frames: 5A10[11] = 4 i-button long press (bike latches 5–6 s), 3 MODE. 5A11[17] low nibble 1 Urban / 3 Rain.
  5A11[14] info page. DTE 5A19[11..12]. Fuel/mileage 5A18[16..17].
* Arrow codes: pictures only at 00–19, 22–25, 28–29, 32–39, 41–47, 4D–58 (>58 ignored). 00 L · 03 R · 07 straight ·
  08 destination · 13/14 keep L/R · 18 U-turn (India) · 32–39 roundabout exits by direction (32 straight) ·
  24 ferry · 28 no entry · 4E–51 café/food/restaurant/fuel. Full list in HISTORY.md.
* Distance below 100 m shows only the last digit: send 1–99 m as 100 m. Maps steps: 0.1 km >1 km, 50 m to 300 m,
  10 m below; "now" has no number.
* Text: message line 5B4C ASCII, 11 chars; 01–1F garbage, 80–FF CJK-like glyphs. Caller 5B43 10 chars, cluster
  drops it 5–10 s after the last frame (no clear frame).
* Maps notification (Android 16 ProgressStyle): progress/progressMax = metres done/route; secondaryInfo = street.
  Street parse: drop "(...)", then last onto > stay on > toward; flyover/underpass words.
* Text line on nav: current road far out, next road within 400 m or 30 s; scroll ~0.7 s/char. Side icons: left =
  signal, right = battery, 4 bars at 400 m → 0, blink <50 m; straight = both empty.
* Remote: branch `remote` (`config.json`, `recipes.json`), recipe frames `{"hex","checksum"}`, runs only at speed 0.
* Rider declined: parked location, document vault, service booking, tour planner, papers reminders, expense log,
  ride sharing, rain check. Later own build: crash alert.

## On hold (rider, 1 Dec 2026): build when asked
* Navigation cues: side blink from ~150 m (signal bars blink = left turn, battery icon blinks = right; full/empty
  toggle, faster under 50 m; ~1.4 writes/s), roundabout exit number on a number display, exact 10 m steps below
  100 m, tune the street-name flash. Arrow pictures need the rider's sweep video (codes 00–19); 0x28 is a ferry/ship.
* Fuel tank tracking (Ronin tank 14 L): Refuel button ("Filled to full" / "Added __ litres", optional ₹), since-refuel
  card (km, fuel used, km/l, litres left, range), fill-up-to-fill-up mileage history; fill gaps when the app was not
  connected using average km/l. Optional: km/l on a cluster number display.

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
* Keep token use low: don't re-read CLAUDE.md/HISTORY.md/PROTOCOL.md whole (grep), check logs with a commit list
  first. Keep work local; push only what the app needs (main / remote) plus notes here.
