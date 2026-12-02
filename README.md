<div align="center">

# Tablet as a Kiosk

Turn an Android tablet into a kiosk that shows only your website or the apps you choose.

**English** · [Русский](README.ru.md)

[![Release](https://img.shields.io/github/v/release/Antonio112009/tablet-as-a-kiosk?label=release&color=2ea44f)](https://github.com/Antonio112009/tablet-as-a-kiosk/releases/latest)
![Android 14+](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

<br>

<img src="docs/screenshots/en/exit-and-pin.png" width="260" alt="Exit and PIN settings">
&nbsp;&nbsp;
<img src="docs/screenshots/en/kiosk-off.png" width="260" alt="The kiosk is off">

</div>

## What it does

- **Locks the tablet for real.** As the device owner, the app closes Home, the notification shade, the power menu and the way into Android settings.
- **Shows one site or a home screen of tiles.** Tiles are websites and installed apps. A site's name and icon are picked up automatically.
- **Lets only you out.** A secret gesture in a corner of the screen, then a PIN.
- **Steps aside when you need the tablet.** Turn the kiosk off for 30 minutes, 2 hours or until you turn it back on.
- **Is managed from anywhere.** On the tablet, from a browser over HTTPS, over a REST API, or from Home Assistant over MQTT.
- **Looks after itself.** Screen timers, a screensaver, checks that every site still opens, and an event log.

The interface is in English and Russian.

## Install

Full mode gives the strongest lockdown and needs a factory-reset tablet and a computer with `adb`.

1. Download the APK from the [latest release](https://github.com/Antonio112009/tablet-as-a-kiosk/releases/latest) and clone this repository for the scripts in `tools/`.
2. Factory-reset the tablet and go through the initial setup **without** adding Google or Samsung accounts.
3. Turn on developer options and USB debugging, connect the cable and accept the computer's key.
4. Run:

```bash
tools/provision.sh tablet-as-a-kiosk-1.0.0.apk
```

A setup wizard opens on the tablet: language, PIN, what to show, gesture test.

<details>
<summary>Other ways: light mode and QR code</summary>

**Light mode.** Install the APK as an ordinary app and open it. The wizard asks to make the kiosk the home app and to grant permissions. In this mode the notification shade and the power menu cannot be closed completely.

**QR code** (another way into full mode, without a cable):

```bash
tools/provision-qr.sh app-release.apk https://example.com/kiosk.apk "Wi-Fi" "password"
```

Paste the resulting JSON into `tools/qr.html`, open the page in a browser and scan the code on a reset tablet (tap the welcome screen six times).

</details>

## Everyday use

| To do this | Do that |
|---|---|
| Open the admin panel | 7 quick taps in the top-left corner, then the PIN. The gesture is changed and tested in "Exit and PIN" |
| Use the tablet as an ordinary one | Admin panel → "Turn the kiosk off" |
| Bring the kiosk back | It returns on the timer, or open the **Kiosk** app → "Turn the kiosk on" |
| Go back to the tiles from a site | The system Back button (swipe up from the bottom edge) |
| Change the language | "Language" in the admin panel, or the button on the PIN screen |
| Update the app over the cable | `tools/update.sh path/to/app.apk` keeps the settings |
| Recover from a forgotten PIN | `tools/reset-pin.sh` while USB debugging is allowed |

<p align="center"><img src="docs/screenshots/en/turn-off.png" width="380" alt="Turn the kiosk off"></p>

## Remote control

**Web panel.** On the tablet, open Settings → Remote access, turn on "Remote access" and "Web panel" and set a password. Then open `https://<tablet IP>:8443`. The certificate is self-signed: compare its fingerprint with the Status screen before accepting the browser warning.

**REST API.** Tokens are created in the panel's "Access" section. The API is described at `https://<tablet IP>:8443/api/v1/openapi.json`.

```bash
curl -k -H "Authorization: Bearer tk_…" https://192.168.1.50:8443/api/v1/status
```

**Home Assistant.** Enter the MQTT broker in Settings → Home Assistant. The tablet appears as a device with sensors, buttons and switches. Examples are in [docs/home-assistant.md](docs/home-assistant.md) (in Russian).

## Build from source

You need JDK 25 and the Android SDK with platform 37.2.

```bash
./gradlew assembleDebug
```

A release must be signed with your own key, created once with `tools/make-keystore.sh` and kept outside the repository. Android installs an update only if it is signed with the same key as the installed version.

```bash
tools/release.sh
```

The script runs the tests and lint and writes `dist/tablet-as-a-kiosk-<version>.apk` with its SHA-256 checksum. The version is set in `gradle.properties`; `appVersionCode` must grow with every release.

## Documentation

- [SPEC.md](SPEC.md) describes every feature and setting (in Russian).
- [docs/device-test-protocol.md](docs/device-test-protocol.md) records how the app was tested on an emulator and a Samsung Galaxy Tab A11.
- [docs/home-assistant.md](docs/home-assistant.md) has Home Assistant examples.

## License

[MIT](LICENSE)
