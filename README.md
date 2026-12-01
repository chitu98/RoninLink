# RoninLink

Open-source companion app for the **TVS Ronin**: Google Maps turn arrows on the cluster, clock sync, caller name,
and live bike data. No account, no TVS servers. Internet is used only to check for and download app updates from this repo.

Status: **0.1, first build.** Reading bike data is verified against real captures. Sending (clock, arrows, text)
follows the expected format but has not been confirmed on a Ronin yet. The **Lab** tab exists to confirm it quickly.

## Build

1. Install Android Studio (Ladybug or newer).
2. File → Open → this folder. Let Gradle sync (it downloads Gradle 8.14.3, AGP 8.7.3, Kotlin 2.0.21).
3. Plug in your phone with USB debugging on and press Run, or Build → Build APK(s).

Command line: `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`.
Unit tests (real Ronin frames): `./gradlew test`.

## First run

1. **Close TVS Connect and Disha** (Force stop). The cluster talks to one phone at a time.
2. Ride tab → *Allow Bluetooth and notifications* → *Open notification access* → enable RoninLink.
3. Ignition on → *Scan* → tap the name that matches your bike (`TVSxxx`). The app only ever connects to that address.
4. Bike data should start moving within a second. The clock is sent at connect and every minute.
5. Start navigation in Google Maps (English language). Turns appear on the Ride tab and are sent every 500 ms.

## First test session (parked, ignition on)

Do these in order and note what the cluster shows. Export the logs afterwards (Log tab).

1. Lab → *Time 24 h*. Does the cluster clock change to the phone's time?
2. Lab → *Rider*, *Caller*, *Message* with the default text. Does any of them appear?
3. Lab → Turn arrow test → code `03`, 200 m, stage 1 → *Hold 10 s*. Do you see a right arrow and "Turn right"?
4. If nothing in 1–3 shows: turn **Checksum on every frame** on and repeat. Then try with **Scramble** off.
5. Once 3 works: Arrow code sweep `00`→`50`, 3 s each, and film the cluster. Tell me which code draws which arrow
   and fill in `TurnCodes` in `protocol/Navigation.kt`.

## Troubleshooting (built in, no other apps needed)

Log tab:
* **Export diagnostics** shares one zip: session logs (every frame to and from the bike, Maps notifications,
  your notes), crash reports, the app's own system log (logcat) and `report.txt` (phone, permissions,
  notification access, battery optimisation, Bluetooth state, the bike's GATT services, current bike data and nav).
* **Note**: type what the cluster shows ("clock 03:45", "no arrow") during a test. It is stamped in the log
  between the frames, so it is clear which frame caused what.
* **Verbose**: also logs every Google Maps notification field and Bluetooth callback.
* **Report**: shows the state report on screen.

Logs and crash reports older than 30 days are deleted automatically.

## Layout

```
app/src/main/java/dev/roninlink/
  protocol/      pure Kotlin, no Android: frame codec, telemetry decoder, frame builders, Google Maps parser
  RoninBle.kt    GATT client: scan, connect to one saved bike, notifications, write queue, auto-reconnect
  RideService.kt foreground service: connect sequence, clock every 60 s, nav frames every 500 ms, Lab actions
  NotificationReader.kt  Google Maps turn-by-turn + incoming call notifications
  MainActivity.kt        Compose UI: Ride, Lab, Log
  Diagnostics.kt         log collector: crash capture, own logcat, state report, export zip
tools/ronin_decode.py    decode Disha / nRF Connect / RoninLink logs to CSV
```

Logs use the same `HH:mm:ss FROM BIKE ..` / `TO BIKE ..` format as Disha, so `tools/ronin_decode.py` reads them.

See [PROTOCOL.md](PROTOCOL.md) for everything known about the cluster.

Not affiliated with TVS Motor Company. "TVS" and "Ronin" are their trademarks, used here only to say which bike this works with.
