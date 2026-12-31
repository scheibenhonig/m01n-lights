# M01N Lights – app and Home Assistant bridge for Mirfak / Gudsen MOIN Bluetooth lights

**Open-source replacement for the discontinued Mirfak app by Gudsen** (shown as **"Mirfak"** on the
phone, app ID **`com.gudsen.moin`**), for the Mirfak / MOIN pocket LED photo and video lights with Bluetooth. Control the lamps from Android,
or put them into **Home Assistant** with an ESP32 running **ESPHome**.

The official app has disappeared from the Google Play Store. The lamps still work; they only
need something to talk to. This project is that something. It is spelled "M01N" (zero and one)
to keep it apart from the original brand.

| | |
|---|---|
| **[M01N Light](#m01n-light-android-app)** | Android app: find lamps, switch, dim warm/cool white, strobe, super brightness, groups |
| **[M01N Bridge](#m01n-bridge-esphome--home-assistant)** | ESPHome firmware: an ESP32 connects up to three lamps to Home Assistant |
| **[Protocol](docs/PROTOCOL.md)** | The Bluetooth LE protocol, documented for other projects |
| **[tools/m01n.py](tools/m01n.py)** | Command-line control from any computer with Bluetooth |

**Downloads:** the [latest release](../../releases/latest) has the Android app (`.apk`) and the bridge
firmware for ESP32, ESP32-C3 and ESP32-S3 (`.factory.bin`). The [project website](https://scheibenhonig.github.io/m01n-lights/)
has a direct app download and flashes the bridge straight from the browser.

<p align="center">
  <img src="docs/img/home.png" width="230" alt="M01N Light: list of Mirfak MOIN lamps">
  <img src="docs/img/lamp.png" width="230" alt="M01N Light: warm and cool white control of a MOIN lamp">
  <img src="docs/img/group.png" width="230" alt="M01N Light: two lamps controlled as a group">
</p>

### Is this for my lamp?

Most likely, if your lamp
- was controlled with the **Mirfak** app by **Gudsen** (app ID `com.gudsen.moin`),
- shows up in a Bluetooth scan with a name like **`MOIN_a1c0`**,
- has warm white and cool white LEDs, a strobe and a "super bright" mode.

Tested with lamps on lamp firmware 1.0.0. If yours works (or does not), please
[tell us](../../issues/new/choose) so the list of known lamps grows.

### Also known as

People look for this under: Mirfak app, Mirfak app download, Mirfak APK, Mirfak light app, Gudsen Mirfak app, Gudsen MOIN app, MOIN app download, MOIN APK,
com.gudsen.moin, Mirfak MOIN Bluetooth, Gudsen Mirfak LED, MOIN pocket light, MOIN video light,
bi-colour LED photo light Bluetooth app, Mirfak Home Assistant, MOIN ESPHome.

## M01N Light (Android app)

- Finds lamps nearby (name `MOIN_…`) and remembers them; reconnects on start.
- On/off, warm white and cool white 0–100 %, presets (candle, warm, neutral, cool, max).
- Strobe with the lamp's flash and dark times (1/100 s … 4 s).
- **Groups**: long-press lamps, *Synchronise*, and they switch, dim and flash together.
  The protocol has no group command (the original app also just sends every command to all lamps),
  so groups live in the app and are saved there.
- **Debug**: a live log of every frame sent and received, *Save report* / *Share* (lamp states,
  groups, log, last crash), and a raw command sender. Firmware-update commands are blocked.
- **Demo lamps** (in Debug) to try the app without lamps.
- Android 8 or newer, English and German.

**Install:** download the APK from the [releases](../../releases) (or the latest build from the
*Android app* workflow run) and open it on the phone.

**Build:** JDK 17 and the Android SDK (platform 35):

```bash
cd android
./gradlew :app:testDebugUnitTest :app:assembleRelease   # -> app/build/outputs/apk/release/
```

Release builds are signed with the debug key unless you configure your own keystore.

## M01N Bridge (ESPHome / Home Assistant)

An ESP32 running ESPHome talks to up to three lamps over Bluetooth and offers each one to
Home Assistant as a light with colour temperature, plus these entities per lamp:

| Entity | |
|---|---|
| light | on/off, brightness, colour temperature, strobe effects |
| strobe | slider 0–10 like the strobe channel of a DMX fixture: 0 off, 1 slow (1 s on / 4 s off) … 10 fast (1/100 s / 1/20 s) |
| super brightness | up to twice the brightness; switches itself off after *super brightness time* (10–300 s, default 60 s). The lamp's overheat protection is switched on first and never off |
| battery, charging | battery level in %, charging yes/no (unknown while disconnected) |
| connected, signal | connection state and signal strength (dBm, every 30 s) to judge the range |
| auto-off | minutes (1–100) after which the lamp switches itself off without a connection |
| triple-click function, Morse repetition | what three clicks on the lamp's button do (Morse / strobe) and whether Morse repeats |
| firmware, address, forget | diagnostics; *forget* frees the slot for another lamp |

The bridge has three lamp slots; the entities of the third are disabled in Home Assistant until you enable them.

Signal strength rule of thumb: better than −70 dBm is solid, −80 to −90 dBm works but may drop out. Light effects start the lamp's strobe. Groups are done in Home Assistant
(e.g. a [light group](https://www.home-assistant.io/integrations/group/)).

The lamps are **found automatically**: each slot binds itself to the first M01N lamp it sees that
no other slot has taken and remembers it. *Lamp N forget* releases a slot again.

### Flash from the browser

Open the **[project website](https://scheibenhonig.github.io/m01n-lights/#bridge)** in Chrome or Edge,
connect an ESP32, ESP32-C3 or ESP32-S3 by USB and click *Connect & install*. Enter your Wi-Fi
afterwards; Home Assistant then finds the new ESPHome device.

No web flasher at hand? Download `m01n-bridge-<chip>.factory.bin` from the releases and install it
with [ESPHome Web](https://web.esphome.io/) (*Connect → Install*), then set up Wi-Fi there.

### With the ESPHome dashboard

Copy [`esphome/m01n-bridge.yaml`](esphome/m01n-bridge.yaml) into your ESPHome folder, set the board,
and install. It pulls the component from this repository:

```yaml
external_components:
  - source: github://scheibenhonig/m01n-lights@main
    components: [m01n]
```

To build your own configuration, the pieces are:

```yaml
esp32_ble_tracker:
  scan_parameters:
    active: true                       # needed to see the lamps' names for auto-discovery

ble_client:
  - id: studio_client
    mac_address: "AA:BB:CC:DD:EE:01"   # your lamp, or 00:00:00:00:00:00 to bind automatically

m01n:
  - id: studio
    ble_client_id: studio_client
    auto_discover: true                # default; only used when the MAC above is 00:…
    update_interval: 30s               # status poll (battery etc.)

light:
  - platform: m01n
    m01n_id: studio
    name: Studio lamp
    cold_white_color_temperature: 6500K   # defaults
    warm_white_color_temperature: 2700K
    effects:
      - m01n_strobe: { name: Strobe, flash_time: 500ms, dark_time: 500ms }

sensor:
  - { platform: m01n, m01n_id: studio, battery_level: { name: Studio battery } }
  - { platform: ble_client, type: rssi, ble_client_id: studio_client, name: Studio signal, update_interval: 30s }
binary_sensor:
  - { platform: m01n, m01n_id: studio, charging: { name: Studio charging }, connected: { name: Studio connected } }
text_sensor:
  - { platform: m01n, m01n_id: studio, firmware: { name: Studio firmware }, mac_address: { name: Studio address } }
button:
  - { platform: m01n, m01n_id: studio, forget: { name: Studio forget } }
switch:
  - { platform: m01n, m01n_id: studio, boost: { name: Studio super brightness, boost_time_id: studio_boost_time } }
number:
  - platform: m01n
    m01n_id: studio
    strobe: { name: Studio strobe }
    boost_time: { id: studio_boost_time, name: Studio super brightness time }
    auto_off: { name: Studio auto-off }
select:
  - { platform: m01n, m01n_id: studio, triple_click: { name: Studio triple-click }, morse_repeat: { name: Studio Morse repetition } }
```

Strobe times are rounded to the nearest time the lamp supports (10 ms, 50 ms, 100 ms, 500 ms, 1 s, 2 s, 3 s, 4 s).
Changes made on the lamp itself (button) are reported back to Home Assistant.
*Lamp N connected* shows whether a lamp is reachable; while it is not, its battery level is *unknown*.
An ESP32 keeps up to three BLE connections by default; for more lamps add
`esp32_ble: max_connections: 5` or use a second bridge.

### Microphone (optional, INMP441)

With an INMP441 I2S microphone on the ESP32 (S3 recommended) the bridge also reports the sound level
and can make the lamps react to sound. Add the package next to `common.yaml`:

```yaml
packages:
  m01n: github://scheibenhonig/m01n-lights/esphome/common.yaml@main
  mic: github://scheibenhonig/m01n-lights/esphome/packages/microphone-inmp441.yaml@main
```

| INMP441 | ESP32-S3 |
|---|---|
| VDD | 3V3 |
| GND, L/R | GND |
| WS | GPIO4 |
| SCK | GPIO5 |
| SD | GPIO6 |

Other pins: set the substitutions `mic_ws_pin`, `mic_sck_pin`, `mic_sd_pin`.
Entities: *Sound level* and *Sound peak* (dBFS, 0 = loudest), *Sound reaction* (Off / Follow / Flash)
and *Sound sensitivity*. *Follow* scales each lamp's brightness with the loudness, *Flash* gives a
short full flash on loud sounds; both only touch lamps that are on and restore their setting afterwards.
With the *Beat events* switch on, the bridge fires the event `esphome.m01n_beat` on each detected beat.
It follows the bass and adapts to the music; *Beat sensitivity* (1–10) gives fewer or more beats, and
nothing below the level set with *Sound sensitivity* counts.
Expect 30–100 ms Bluetooth delay, so this is a light organ, not beat-exact.

## Command line

```bash
uv run --with bleak tools/m01n.py scan
uv run --with bleak tools/m01n.py warm 60 AA:BB:CC:DD:EE:01
uv run --with bleak tools/m01n.py strobe 0.5 0.5 AA:BB:CC:DD:EE:01 AA:BB:CC:DD:EE:02
```

## FAQ

**The Mirfak app is gone from the Play Store. Can I still use my lamps?**
Yes. Install M01N Light from the releases. Your lamps need no changes and no firmware update.

**Do I lose anything compared with the original Mirfak app?**
The Morse text functions are not in the app yet. Everything else (light, strobe, super brightness,
groups of lamps) is there; Home Assistant also gets the lamp settings (auto-off, triple click).

**Can the app and the Home Assistant bridge be used at the same time?**
Not for the same lamp: a lamp accepts one connection at a time and is invisible to others while connected.

**Is this an official app?**
No. It is an independent project, see below.

## Safety

Nothing in this project sends the firmware-update commands (B1–B5). Use at your own risk; the
protocol was worked out from the original app and by observing real lamps.

## Licence and trademarks

MIT, see [LICENSE](LICENSE).

M01N Lights is an independent project and is not affiliated with, endorsed by or supported by
Gudsen or Mirfak. "Gudsen", "Mirfak" and "MOIN" are names of their owners and are used here only
to say which lamps this project works with. The protocol was documented to make the lamps work with
other software (interoperability); this repository contains no code, images or text from the
original app.
