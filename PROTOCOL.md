# TVS Ronin cluster protocol notes

Everything here comes from captures of one TVS Ronin (BLE name `TVS0112232682`): an nRF Connect log (4 May 2026, parked)
and Disha app logs (28–30 Nov 2026, including an 8-minute ride). **Verified** means checked against those captures.

## Link

| Item | Value |
|---|---|
| BLE name | starts with `TVS` followed by digits |
| Service | `5456534d-5647-5341-5342-454e544f5251` (ASCII `TVSMVGSASBENTORQ`) |
| Write | `00005352-0000-1000-8000-00805f9b34fb`, write with response |
| Notify | `00005354-0000-1000-8000-00805f9b34fb` (CCCD `0x2902`) |
| MTU | default; every frame is 20 bytes |
| Handshake | none needed for telemetry: the bike streams as soon as notifications are on (verified) |

## Frame

```
byte  0     1    2 .......... 17   18        19
      start id   data (16)         checksum  FF
```

* start: `5A` (data / navigation), `5B` (text / status)
* bytes 2–18 are XORed with **0xEB**; bytes 0, 1, 19 are plain
* checksum (before XOR) = `255 − (sum of bytes 0..17) mod 256`

Verified on all 1,372 `5A` frames from the bike across both capture dates (0 failures). The key is fixed and is the same in May and November.
The bike sends all-zero frames before it starts streaming; ignore them.

## Bike → phone (verified unless marked)

| Frame | Byte(s) | Meaning |
|---|---|---|
| `5A 10` | 2 | speed km/h |
| | 3–5 | odometer, 0.1 km |
| | 6 | fuel: 7 near full, 2 low (bars? check against the gauge) |
| | 7 | average speed km/h (plausible) |
| | 9 | top speed km/h (plausible) |
| | 10 | throttle, raw (plausible) |
| | 16–17 | rpm |
| `5A 11` | 5 | gear in low nibble, 0 = neutral |
| `5A 11` | 13 | lamps: bit0 on with ignition/engine (low beam?), bit1 left, bit2 right indicator (both = hazard), bit3 high beam (5 Dec 2026, engine idling). Brakes and PASS are not sent |
| `5A 18` | 16–17 | **fuel used, microlitres**, 16-bit wrapping counter (39.2 and 42.0 km/l on two rides) |
| | 7 | intake air °C + 40 |
| | 8 | engine °C + 40 |
| | 9–10 | barometric pressure hPa |
| | 11 | battery volts × 10 |
| `5A 19` | 5–6 | trip A, 0.1 km (plausible) |
| | 8–9 | trip B, 0.1 km (plausible) |
| `5A 12` | | mostly zero while riding; not decoded |
| `5B 42` | | bike ID frame with its BLE address; not scrambled the same way; not decoded |

## Phone → bike

Confirmed on the bike (30 Nov 2026, RoninLink 0.2 Lab):
* `5A 4E` turn frame, scrambled + checksum: **right arrow (code `03`) shown**.
* `5B 4C` message, scrambled, no checksum: **text shown**.
* `5B 4F` turn text, scrambled + checksum: **not shown** (variants being tested).
* `5B 4A` status / clock, scrambled, no checksum: **cluster clock set correctly** (12 h phone). Byte [3] = 120 lit the
  missed-call and message icons (1 Dec 2026); keep it 0.
* Rider's photo (1 Dec 2026, 11:15): the phone panel shows, top row, a missed-call number (`50`), a message number
  (`99`), signal bars and a battery icon; bottom row the turn arrow, distance (`350m`) and `ETA-11:20 AM`. The cluster
  turns the ETA minutes of `5A 4E` into an arrival time on its own clock. **There is no turn-text area**, so `5B 4F`
  turn text is not shown on the Ronin. The two numbers were lit by status byte [3] = 120; which byte feeds which number
  is found with the app's Cluster tab test (candidates [3], [5], [10], [15] get 11/44/22/33).
* **Keep-alive required (1 Dec 2026, 13 of 13 cases):** the bike's Bluetooth freezes 9–10 s after the phone's last
  write and then repeats one frame ~4×/s. Write something at least every 3 s (the app sends the status frame).
* `5A 11` [17] = `0x41` Urban, `0x43` Rain. `5A 10` [11] = 3 for ~2 s while MODE is pressed.
* Status battery nibble above 5 blanks both the signal and battery icons.
* After navigation ended (1 Dec 2026, riding) the bike's Bluetooth froze: it repeated one `5A 11` frame 4×/s with no
  `5A 10` for 90 s, then dropped the link (status 8). The app now reconnects after 10 s without speed frames.
* `5B 52` rider name, scrambled, no checksum: **shown**.
* `5B 43` caller, scrambled, no checksum: **call icon + name shown, 10 characters wide** (longer names are scrolled by the app).

Layouts (the rows not listed above are unconfirmed):

Assumed to use the same XOR. Navigation frames always carry a checksum; whether other frames need one is a Lab toggle.

| Frame | Layout |
|---|---|
| `5B 4A` status / clock | [2] signal<<4 \| battery 0–4 · [3] overspeed km/h · [6] hour · [7] min · [8] sec · [9] 24 h: `10` AM / `11` PM, 12 h: `0`/`1` · [10] missed calls · [12] day · [13] month · [14] year%100 · [15] missed SMS |
| `5A 4E` turn | [2–3] metres to turn · [4–5] ETA minutes · [9] arrow code · [10] 1 · [11] 1 · [14] stage (1 ahead, 3 left close, 4 right close, 5 straight, 8 arrived) |
| `5B 4F` turn text | up to 16 ASCII characters |
| `5B 52` rider name | up to 16 ASCII characters, sent 3× at connect |
| `5B 43` caller | up to 16 ASCII characters |
| `5B 4C` message | up to 16 ASCII characters |

Arrow codes seen on the wire (sent by Disha for real Google Maps instructions): left `00`, right `03`, exit/ramp right `25`,
arrived `08`, roundabout `47`. Straight `07` is a guess. Run the Lab sweep to map the rest.

## What went wrong with Disha on the Ronin

Disha writes its frames **unscrambled and without a checksum**, which is right for newer Raider firmware. The Ronin
unscrambles everything it receives, so Disha's clock frame turned into wrong values (clock drift) and its turn frames
were rejected (no arrows).
