#!/usr/bin/env python3
"""Decode TVS Ronin (SmartXonnect, service 5456534d-...-544f5251) frames from Disha logs.

Bike->phone frame (20 bytes): 5A <type> <16 data bytes> <cs> FF
  - data bytes and cs are XOR-masked with 0xEB
  - cs (unmasked) = ~(sum of bytes 0..17, with data unmasked) & 0xFF
Field map is from one ride; confidence noted per field.
"""
import sys, re, csv

MASK = 0xEB

def parse(path):
    for line in open(path, encoding="utf-8", errors="replace"):
        line = line.strip()
        m = re.match(r"(\S+) FROM BIKE ((?:[0-9A-F]{2} ?)+)$", line)  # Disha log
        if not m:  # nRF Connect log
            m = re.match(r"I\s+(\S+)\s+Notification received from .*value: \(0x\) ([0-9A-F-]+)$", line)
        if not m:
            continue
        b = bytes.fromhex(re.sub(r"[ -]", "", m.group(2)))
        if len(b) != 20 or b[0] != 0x5A or b[19] != 0xFF:
            continue
        p = [c ^ MASK for c in b[2:18]]
        cs_ok = ((~(b[0] + b[1] + sum(p))) & 0xFF) == (b[18] ^ MASK)
        yield m.group(1), b[1], p, cs_ok

def main(path, out):
    state, rows, bad = {}, [], 0
    for t, typ, p, ok in parse(path):
        if not ok:
            bad += 1
            continue
        if typ == 0x10:
            state.update(speed_kmh=p[0], odo_km=((p[1] << 16) | (p[2] << 8) | p[3]) / 10,
                         fuel_bars=p[4], avg_kmh=p[5], top_kmh=p[7], throttle_raw=p[8],
                         rpm=(p[14] << 8) | p[15])
            rows.append({"time": t, **state})
        elif typ == 0x11:
            state.update(gear=p[3] & 0x0F, gear_flags=f"{p[3] & 0xF0:02X}")
        elif typ == 0x18:
            state.update(intake_c=p[5] - 40, engine_c=p[6] - 40,
                         baro_hpa=(p[7] << 8) | p[8], battery_v=p[9] / 10)
    cols = ["time", "speed_kmh", "rpm", "gear", "gear_flags", "odo_km", "fuel_bars", "avg_kmh",
            "top_kmh", "throttle_raw", "engine_c", "intake_c", "battery_v", "baro_hpa"]
    with open(out, "w", newline="") as f:
        w = csv.DictWriter(f, fieldnames=cols, extrasaction="ignore")
        w.writeheader(); w.writerows(rows)
    print(f"{len(rows)} rows written, {bad} frames failed checksum")

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
