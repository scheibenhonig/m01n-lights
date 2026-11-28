# Releasing

App and bridge share one version. To release `X.Y.Z`:

1. Set the version in `android/app/build.gradle.kts` (`versionName`, and raise `versionCode`) and in
   `esphome/common.yaml` (`esphome.project.version`); add the changes to `CHANGELOG.md`.
2. Commit, then tag and push: `git tag vX.Y.Z && git push origin main vX.Y.Z`.
3. The workflows build and attach to the GitHub release:
   - `m01n-light-vX.Y.Z.apk`, the same as `m01n-light.apk` (fixed name for the website's download link), `SHA256SUMS-app.txt`
   - `m01n-bridge-<chip>.factory.bin` (first install) and `.ota.bin` (update), `SHA256SUMS-firmware.txt`
   - the project website with the web flasher on GitHub Pages, built from `website/` (needs a public
     repository and Pages set to "GitHub Actions").

## App signing key

Every release must be signed with the same key, or phones refuse the update. Keep the keystore and its
passwords outside the repository (password manager plus an offline copy). Create it once:

```bash
keytool -genkeypair -v -keystore m01n-release.jks -alias m01n -keyalg RSA -keysize 4096 -validity 36500
base64 -w0 m01n-release.jks   # -> secret M01N_KEYSTORE_B64
```

Repository secrets: `M01N_KEYSTORE_B64`, `M01N_KEYSTORE_PASSWORD`, `M01N_KEY_ALIAS`, `M01N_KEY_PASSWORD`.
A tag build without them fails on purpose.

## Repository settings

- Description: *Open-source app and Home Assistant (ESPHome) bridge for Mirfak / Gudsen MOIN Bluetooth LED lights*
- Topics: `mirfak`, `gudsen`, `moin`, `led-light`, `photography`, `video-light`, `bluetooth-low-energy`,
  `ble`, `android`, `jetpack-compose`, `esphome`, `home-assistant`, `esp32`, `reverse-engineering`
- Pages: source "GitHub Actions" (web flasher).
