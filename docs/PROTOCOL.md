# M01N lamp BLE protocol

Reverse-engineered from the original app by Gudsen, shown as "Mirfak" on the phone (app ID `com.gudsen.moin`, version 1.1.4), and verified on real lamps (firmware 1.0.0).
The lamps are sold as Mirfak / Gudsen MOIN; this project calls them M01N.

## Transport

- The advertised device name contains `MOIN_` (e.g. `MOIN_a1c0`), the advertisement lists service `ffe0`.
- Service `0000ffe0-0000-1000-8000-00805f9b34fb`, characteristic `0000ffe1-…`:
  write without response for commands, notify for replies. Packets ≤ 20 bytes.
- No pairing or bonding. Several clients can be connected to different lamps at the same time;
  the original app keeps up to 6 connections.

## Frames

```
AA 55 | cmd | len (2 bytes, big-endian) | payload (len bytes) | crc
```

`crc` is the lowest byte of an STM32 hardware CRC32 (polynomial `0x04C11DB7`, init `0xFFFFFFFF`,
no reflection, no final XOR) over `cmd | len | payload`. The bytes are fed as 32-bit words read
**little-endian**; a last partial word is padded with zero bytes. Reference implementations:
[`Protocol.kt`](../android/app/src/main/java/de/m01n/light/protocol/Protocol.kt),
[`m01n.cpp`](../esphome/components/m01n/m01n.cpp), [`tools/m01n.py`](../tools/m01n.py).

| Frame | Bytes |
|---|---|
| handshake | `aa55000001f151` |
| light on / off | `aa5501000101fc` / `aa55010001004b` |
| warm 50 % / cool 50 % | `aa550200013219` / `aa5503000132ae` |
| status request | `aa550700007e` |
| strobe on, ½ s / ½ s | `aa55080003010303ac` |

## Commands

| cmd | Function | Payload |
|-----|----------|---------|
| 00 | Connect (handshake, send first) | `F1` |
| 01 | Light on/off | `01` / `00` |
| 02 | Warm white level | 0–100 (%) |
| 03 | Cool white level | 0–100 (%) |
| 04 / 05 / 06 | Morse send / start / read | |
| 0C | Morse repetition | 00 once, 01 loop |
| 07 | Query status (reply 14 bytes) | – |
| 08 | Strobe | on (0/1), flash-time index, dark-time index |
| 0A | Triple-click function | 00 Morse, 01 strobe |
| 0B | Auto-off after N minutes without a connection | 1–100 (minutes; never 0) |
| 0D | Name | `"MOIN_"` + name + CR LF |
| 0E / 0F | Overheat protection set / read (reply byte 0: 1 = on) | 0/1 |
| 11 / 12 | Super brightness ("super bright mode", up to +100 %) set / read; state also in status byte 13 | 0/1 |
| 13 | Version code | – |
| B1–B5 | **Firmware update – do not use** | |

Strobe time indices: 0 = 1/100 s, 1 = 1/20 s, 2 = 1/10 s, 3 = 1/2 s, 4 = 1 s, 5 = 2 s, 6 = 3 s, 7 = 4 s.

## Replies

- Reply checksums follow the same rule as the commands.
- Handshake reply: cmd 00, 14 bytes. Bytes 2–5 little-endian = version code a·10⁶ + b·10³ + c (1000000 = 1.0.0).
- On/off and level commands (01, 02, 03) are acknowledged with an echo of the command frame.
- Status, cmd 07, 14 bytes (older firmware: 13, without byte 13). The lamp also sends it
  unprompted after every change and now and then in between.

| Byte | Meaning |
|---|---|
| 0 | Warm white 0–100 |
| 1 | Cool white 0–100 |
| 2 | Battery % |
| 3 | Light 0 off / 1 on |
| 4 | Strobe type (1 manual, otherwise preset) |
| 5 | Morse active |
| 6 | Strobe active |
| 7 / 8 | Strobe flash / dark time (index) |
| 9 | Triple-click function (0 Morse, 1 strobe) |
| 10 | Auto-off after N minutes (1–100) |
| 11 | Morse mode (0 once, 1 loop) |
| 12 | Charging |
| 13 | Boost |

Example: `aa5507000e 0a0a5a00000000000002000201 0000 fb` → warm 10, cool 10, battery 90 %, light off.

## Behaviour (observed)

- Setting a non-zero warm or cool level also switches the light on.
- With warm and cool both at 0 the lamp switches itself off (byte 3 becomes 0).
- On/off (01) only changes byte 3; the levels are kept.
- While the strobe runs, byte 3 is mostly 0. Switching the strobe off leaves the light **off**;
  send 01 01 to get steady light again.
- Notifications can arrive cut off (once only `aa5507000e0000` arrived and an echo was missing).
  Buffer incoming bytes, re-synchronise on `AA 55`, check length and checksum, drop broken frames.
- The battery value drops under load (90 → 72 % at warm 100 + cool 50) and recovers afterwards.
- A scan needs up to ~15 s until the lamps' names show up.
- Without a connection a lamp switches itself off after about a minute; while connected
  (or while its light is on) it stays awake. A connected lamp does not advertise, so it cannot be found
  by a scan until the connection is closed.

## Groups ("synchronous control")

There is **no** grouping command in the protocol. The original app calls it "Synchronous
control" / "matrix": one lamp is the master, up to five more get copies of every frame, sent
right after each other. Each lamp then runs its strobe on its own timer, so lamps drift apart.

M01N Light does the same. (An app-clocked strobe that switched all lamps with command 01 was
tried and dropped: over BLE it looked worse than the lamps' own timers started together.)
