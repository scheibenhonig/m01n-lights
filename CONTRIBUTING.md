# Contributing

Thanks for helping! The most useful things right now:

- **Tell us about your lamp.** Open a [lamp report](../../issues/new?template=lamp_report.yml): model,
  Bluetooth name (`MOIN_…`), lamp firmware (shown in the app under the lamp's *Info*), what works.
- **Report bugs** with a debug report: in the app, the wrench icon → *Save report* or *Share*, and attach
  the file. For the bridge, attach the ESPHome log.

## Ground rules for code

- Never send the firmware-update commands (B1–B5) to a lamp, not even for testing.
- Keep the protocol in one place per language and covered by tests:
  `android/.../protocol/Protocol.kt` (JVM tests), `esphome/components/m01n/m01n_protocol.*` (host tests),
  `tools/m01n.py` (`selftest`). New frames go into [docs/PROTOCOL.md](docs/PROTOCOL.md) with a real capture.
- No code, images or text from the original app.

## Building

```bash
# app (JDK 17, Android SDK platform 35)
cd android && ./gradlew :app:testDebugUnitTest :app:assembleDebug

# bridge (pip install esphome)
cd esphome && esphome compile firmware/esp32.yaml

# protocol tests of the bridge on your PC
cd esphome && g++ -std=c++20 -I components tests/test_protocol.cpp components/m01n/m01n_protocol.cpp -o t && ./t
```
