# RoninLink: notes for coding sessions

Open-source Android companion for one rider's **TVS Ronin** (BLE name `TVS0112232682`), replacing TVS Connect.
Kotlin + Compose, single `app` module. Read `PROTOCOL.md` first: it holds everything known about the cluster.

## Build and release
* CI (`.github/workflows/build.yml`) runs `testDebugUnitTest` + `assembleDebug` on every push to `main` and
  republishes the pre-release **`latest`** with `RoninLink-debug.apk`. The rider installs from
  `releases/download/latest/RoninLink-debug.apk`.
* Bump `versionCode`/`versionName` in `app/build.gradle.kts` and `BuildInfo.VERSION` in `RideHub.kt` together.
* `protocol/` is pure Kotlin (no Android) and has JUnit tests built from real bike frames. Keep it that way.

## Confirmed on the bike (30 Nov 2026)
Reading: all of `5A 10/11/18/19` as in PROTOCOL.md. Writing (XOR 0xEB on bytes 2..18): turn arrow `5A 4E` + checksum
(right arrow, code `03`), clock `5B 4A`, rider name `5B 52`, caller `5B 43` (10 characters wide, app scrolls longer
names), message line `5B 4C`.

## Open work (in order)
1. **Turn text** `5B 4F` never shows. Lab "Turn text test" A–H tries 8 ways; H sends it as a `5B 4C` message. Waiting for results.
2. **i-button**: Lab "Button finder" logs every change of `5A10[11-13]`, `5A11`, `5A12`. Then: call accept/reject
   (TelecomManager, ANSWER_PHONE_CALLS), favourite contacts by gesture (TelecomManager.placeCall, CALL_PHONE),
   voice assistant (may need SYSTEM_ALERT_WINDOW), Ride home on a gesture.
3. **Arrow codes**: only `03` confirmed; arrows disappear around `0x1D`. Map 00–1C with the Lab sweep + video, then fill `TurnCodes`.
4. **Signal/battery icons**: Lab icon test (0/0, 15/15). Rider wants the space reused (hide, or turn countdown).

## Rider's workflow
Tests parked with the Lab tab, adds notes in the app, sends **Log → Export diagnostics** zips
(`logs/`, `crashes/`, `logcat.txt`, `report.txt`). `tools/ronin_decode.py` decodes logs to CSV.

## Don'ts
* Do not copy code from RideLink (source-available, view-only license). Facts verified on this bike are fine.
* Anything needing rider attention (games, tests) runs only when the bike is stopped.
