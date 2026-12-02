# RoninLink

Open-source Android companion for the **TVS Ronin**, replacing TVS Connect: Google Maps turns on the cluster, clock,
caller name, i-button menu, ride stats, fuel tracking and live bike data. No account, no TVS servers.
Internet is used only for app updates, remote Lab tests/settings from this repo, and (opt-in) uploads to your own
private GitHub repo (live logs, backups).

**Status: 0.16.0, in daily use on one Ronin.** Reading and writing are confirmed on the bike. See
[CHANGELOG.md](CHANGELOG.md) for what changed per version and [PROTOCOL.md](PROTOCOL.md) for the cluster protocol.

## Install

Download `RoninLink-debug.apk` from the [`latest` release](../../releases/tag/latest) and allow installs from your
browser. Every push to `main` builds and republishes it; the app offers the update itself (Log tab → Update).

## Features

**Navigation (Google Maps, English)**
* Turn arrows from Maps' own turn type: full arrow table from sweep videos, roundabout exits by direction, India U-turn.
* Distance as the cluster can draw it: below 100 m it counts down in tens (`09` = 90 m … `00` = now).
* Text line: the road you are on, then the next road within 400 m / 30 s; shrinking arrows (`<<<<<` → `<`) near the turn.
* Side icons as a turn countdown (signal = left, battery = right). Route preview on the phone.

**Cluster**
* Clock sync, caller name (scrolls past 10 characters), rider name and welcome message, song title on track change.
* i-button long press opens a menu on the text line: CALL (favourites), NAV (saved places), music, assistant, mark.
* Brightness (20/30/40/50 %/Max), ride mode (Urban/Rain) shown, cluster replica tab with link health.
* **Test bench** (Cluster tab, parked): scenarios, replays of logged rides and routes to any place are stepped on
  the phone and sent to the real cluster; the replica shows what the app expects; mark each step ✓/✗ with a note.

**Ride and bike**
* Live speed, rpm, gear, odometer, DTE, ride mode; ride score with a red/amber/green strip per ride.
* Ride breakdown: gear and rpm use, Urban/Rain split, climb from air pressure.
* Fuel: per-ride and instant km/l, ₹ cost, Refuel form, tank-to-tank mileage, the app's own range that learns
  from full fills (and how honest the bike's DTE is).
* Chain reminder, spoken health alerts through the helmet intercom, ride-end summary, opt-in auto-reply SMS.

**Data**
* Backup and restore (file, or your private GitHub repo, optionally after every ride), rides export as CSV.
* Live log sharing to a private repo, diagnostics zip, in-app notes stamped into the log.

## First run

1. **Force-stop TVS Connect.** The cluster talks to one phone at a time.
2. Ride tab → allow Bluetooth and notifications → enable notification access for RoninLink.
3. Ignition on → *Scan* → tap your bike (`TVSxxxx`). It is starred and auto-connects whenever the app opens.
4. Start navigation in Google Maps (English). Turns appear on the Ride tab and on the cluster.

## What we learned about the Ronin cluster

Short version (evidence and frame details in [PROTOCOL.md](PROTOCOL.md)):
* **Link freeze:** the bike's Bluetooth freezes ~10 s after the phone's last write and repeats one frame. A
  keep-alive status write every ≤3 s prevents it; a watchdog reconnects if the same frame repeats for ≥10 s.
* **Too many writes hurt:** 4 acknowledged writes/s made the bike drop its speed frames for 7–12 s. Arrows are now
  sent only on change plus every 2 s. There is no "navigation ended" frame (TVS Connect just stops).
* **Arrow pictures** exist only at codes 00–19, 22–25, 28–29, 32–39, 41–47, 4D–58; above 58 is ignored.
* **Distance** below 100 m: the cluster shows only the last digit, so the app counts down in tens.
* **Text:** message line is 11 ASCII characters, caller 10; bytes 01–1F draw garbage, 80–FF CJK-like glyphs
  (Japanese names and real arrows do not work). The caller screen has no clear frame; it times out after 5–10 s.
* **i-button:** only a long press is reported (the bike holds it 5–6 s). MODE press and Urban/Rain are readable.
* **Brightness** only dims at levels 2–5; the ETA spot is computed by the cluster itself and cannot be drawn.
* **Not solved yet:** the two 0–99 number displays, the missed-call mark (does not clear), AM/PM under ETA in the
  morning, indicator/high-beam bits (read only).

## Troubleshooting

Log tab:
* **Export diagnostics**: one zip with session logs (every frame to and from the bike, Maps notifications, notes),
  crash reports, the app's own logcat and `report.txt` (phone, permissions, Bluetooth, current bike data).
* **Share live to GitHub**: uploads new log lines every 20 s to your private repo (fine-grained token, one repo).
* **Note**: type what the cluster shows during a test; it is stamped between the frames.
* **Lab tab**: parked-only tests, downloaded from the `remote` branch without a new build.

Logs and crash reports older than 30 days are deleted automatically.

## Build

Android Studio (Ladybug or newer), or `./gradlew assembleDebug`. Unit tests (real Ronin frames): `./gradlew test`.
CI signs with a permanent key from repo secrets; without them the release is not published.

## Layout

```
app/src/main/java/dev/roninlink/
  protocol/        pure Kotlin, no Android: frame codec, telemetry, frame builders, Maps parser, scoring (JUnit tests)
  RoninBle.kt      GATT client: one saved bike, write queue, keep-alive, watchdog, auto-reconnect
  RideService.kt   foreground service: connect sequence, clock, nav frames, i-button menu, alerts
  NotificationReader.kt  Google Maps turn-by-turn, calls, media
  MainActivity.kt, SettingsUi.kt, RideViews.kt, ClusterScreen.kt   Compose UI (ui/theme: Material 3 theme)
  Backup.kt        backup/restore (file + GitHub), rides CSV
  TestBench.kt     Cluster-tab test bench (scenarios, log replay, OSM routes); protocol/SimRoute.kt
  LiveShare.kt, Diagnostics.kt, Remote.kt, Updater.kt
tools/ronin_decode.py  decode logs to CSV
```

Not affiliated with TVS Motor Company. "TVS" and "Ronin" are their trademarks, used here only to say which bike
this works with.
