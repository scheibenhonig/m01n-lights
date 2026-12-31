# Changelog

App and bridge are released together under one version number (tag `vX.Y.Z`).

## 0.2.0 – unreleased

First public release.

### M01N Light (Android)
- Find, connect and remember lamps; on/off, warm and cool white, presets.
- Strobe with the lamp's flash and dark times.
- Super brightness with automatic switch-off after 30 s, 1 min or 2 min; the lamp's overheat protection
  is always switched on first.
- Groups: control several lamps together, saved in the app.
- Bridge with microphone: *Beat events* for Home Assistant, detected on the bass with automatic adaptation
  and a *Beat sensitivity* slider.
- Debug screen: live log, report to save or share, raw commands (firmware-update commands blocked), demo lamps.
- English and German.

### M01N Bridge (ESPHome)
- Up to three lamps per ESP32, found automatically and remembered.
- Per lamp: light with colour temperature and strobe effects, strobe slider (0–10), super brightness with a
  time limit, battery, charging, connection, signal strength, firmware, auto-off minutes, triple-click
  function, Morse repetition, *forget*.
- Optional INMP441 microphone: sound level and sound-reactive lamps.
- Builds for ESP32, ESP32-C3, ESP32-S3; web flasher.
