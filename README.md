<div align="center">

# 🖥️ Tablet as a Kiosk

**An Android tablet that shows only what it should: your website or the apps you choose.**
Visitors cannot get out to the system; you manage everything on the tablet, from a browser, over a REST API and from Home Assistant.

**English** · [Русский](README.ru.md)

[![Release](https://img.shields.io/github/v/release/Antonio112009/tablet-as-a-kiosk?label=release&color=2ea44f)](https://github.com/Antonio112009/tablet-as-a-kiosk/releases/latest)
![Android](https://img.shields.io/badge/Android-14%20→%2017-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Home Assistant](https://img.shields.io/badge/Home%20Assistant-MQTT-41BDF5?logo=homeassistant&logoColor=white)
![Tested](https://img.shields.io/badge/tested%20on-Galaxy%20Tab%20A11-1428A0?logo=samsung&logoColor=white)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

</div>

<p align="center">
  <img src="docs/screenshots/en/exit-and-pin.png" width="230" alt="Exit and PIN">
  &nbsp;
  <img src="docs/screenshots/en/gesture-test.png" width="230" alt="Gesture test">
  &nbsp;
  <img src="docs/screenshots/en/kiosk-off.png" width="230" alt="The kiosk is off">
</p>

---

## ✨ Features

| | |
|---|---|
| 🔒 **Real lockdown** | In full mode the app is the device owner: Home, the notification shade, the power menu and the way to Android settings are closed by the system itself |
| 🧩 **Tiles** | One website full screen, or a home screen with several sites and apps. A site's name and icon are picked up automatically |
| 🌐 **Smart browser** | Allow list of addresses, session reset for the next visitor, clear error pages, automatic switch to http for devices on the local network |
| 👆 **Secret exit** | A gesture in a corner of the screen, then a PIN. The gesture is set up and tested right on the tablet |
| 🔓 **Turn off for a while or for good** | 30 minutes, 2 hours or "until I turn it back on": the tablet becomes an ordinary one, and the kiosk comes back with one tap |
| 💤 **Screen and power** | Screen timers, screensaver (clock, picture, slides), wake on motion, sleep on battery |
| 📋 **Status and log** | Everything important in one line, a check of every site, an event log with export |
| 🖱️ **Web panel** | Manage the tablet from a browser over HTTPS: the same sections as on the tablet, in English and Russian |
| 🏠 **Home Assistant** | Sensors, buttons and settings over MQTT with auto-discovery |
| 🌍 **Two languages** | English and Russian, switched with one tap |

## 📱 Screens

<p align="center">
  <img src="docs/screenshots/en/turn-off.png" width="360" alt="Turn the kiosk off">
  &nbsp;&nbsp;
  <img src="docs/screenshots/en/language.png" width="360" alt="Language">
</p>

## ⬇️ Download

Get the signed APK from the [latest release](https://github.com/Antonio112009/tablet-as-a-kiosk/releases/latest). Each release lists its SHA-256 checksum.

> Updates must be signed with the same key, so an APK from these releases updates only an installation from these releases. If you build the app yourself, keep using your own key.

## 🚀 Quick start

### Build

You need **JDK 25** and the Android SDK with platform **37.2**.

```bash
./gradlew assembleDebug
```

For everyday use build a release with your own key. The key is created once and kept outside the repository: every update must be signed with the same key, or Android will not install it over the old version.

```bash
tools/make-keystore.sh
```

```bash
tools/release.sh
```

`tools/release.sh` runs the tests and lint and puts `dist/tablet-as-a-kiosk-<version>.apk` with its checksum next to it. The version is set in `gradle.properties` (`appVersionName`, and `appVersionCode`, which must grow with every release).

### Install on a tablet — full mode (recommended)

1. Factory-reset the tablet and go through the initial setup **without** Google or Samsung accounts.
2. Turn on developer options and USB debugging, connect the cable and accept the computer's key.
3. Run:

```bash
tools/provision.sh dist/tablet-as-a-kiosk-1.0.0.apk
```

4. A setup wizard opens on the tablet: language, PIN, what to show, gesture test.

> ✅ Tested on a Samsung Galaxy Tab A11 (One UI 9, Android 17).

<details>
<summary><b>Light mode and QR code</b></summary>

**Light mode.** Install the APK as an ordinary app and open it. The wizard asks to make the kiosk the home app and to grant permissions. In this mode the notification shade and the power menu cannot be closed completely.

**QR code** (a fallback way to full mode):

```bash
tools/provision-qr.sh app-release.apk https://example.com/kiosk.apk "Wi-Fi" "password"
```

Paste the resulting JSON into `tools/qr.html`, open the page in a browser and scan the code on a reset tablet (tap the welcome screen six times).

</details>

## 🧭 Day to day

| What you need | How |
|---|---|
| **Open the settings on the tablet** | By default 7 quick taps in the top-left corner or a 5 s hold in the bottom-right one, then the PIN. Gestures are changed in "Exit and PIN", which also has a "Test the gesture" button |
| **Use the tablet as an ordinary one** | Admin panel → "Turn the kiosk off" → for 30 min, 2 h or for a long time. The Samsung desktop opens |
| **Bring the kiosk back** | By itself on the timer, or open the **Kiosk** app → "Turn the kiosk on" |
| **Switch between sites** | The system Back button (swipe up from the bottom) returns to the tiles |
| **Change the language** | Admin panel → "Language" in the left rail, or the button on the PIN screen |
| **Update over the cable** | `tools/update.sh path/to/app.apk` — the settings are kept |
| **Forgot the PIN** | `tools/reset-pin.sh` while USB debugging is allowed, or change the PIN in the web panel |

> 💡 The **Kiosk** icon is in the app list. To have it on the desktop: long press → "Add to Home".

## 🖱️ Web panel and REST API

1. On the tablet: Settings → Remote access → turn on "Remote access" and "Web panel", set a password.
2. Open `https://<tablet IP>:8443`. The certificate is self-signed: compare its fingerprint with the Status screen and accept the browser warning.
3. REST tokens are created in the "Access" section. API description: `https://<IP>:8443/api/v1/openapi.json`.

```bash
curl -k -H "Authorization: Bearer tk_…" https://192.168.1.50:8443/api/v1/status
```

```bash
curl -k -X POST -H "Authorization: Bearer tk_…" -H "Content-Type: application/json" -d '{"text":"Back in 10 minutes","seconds":600}' https://192.168.1.50:8443/api/v1/commands/showMessage
```

## 🏠 Home Assistant

1. Home Assistant needs a working MQTT integration (for example Mosquitto on a Raspberry Pi).
2. On the tablet: Settings → Home Assistant → broker address, port, user and password.
3. Turn on "Remote access".

The tablet shows up as a device: sensors (battery, network, screen, motion, "Sleeping"), buttons (reload the page, reset the session, restart, reboot) and switches (screen, screensaver, maintenance). Settings marked "HA: yes" in appendix A of the specification can be changed straight from Home Assistant.

```yaml
automation:
  - alias: "Kiosks: screensaver in the evening"
    trigger: { platform: time, at: "21:00:00" }
    action:
      - service: mqtt.publish
        data: { topic: "kiosk/<tablet id>/command/startScreensaver", payload: "" }
```

Topics: `kiosk/<id>/state`, `…/availability`, `…/sleeping`, `…/event/<name>`, `…/command/<command>`, `…/settings/set/<key>`. More in [docs/home-assistant.md](docs/home-assistant.md).

## 🗂️ Project layout

| Path | What is there |
|---|---|
| `app/src/main/java/app/tabletkiosk/config` | Registry of every setting, storage, import and export |
| `…/lockdown` | Full and light mode, device owner, turning the kiosk off |
| `…/ui` | Visitor screens, screensaver, PIN, admin panel, setup wizard |
| `…/browser` | WebView, allowed addresses, errors and retries, site checks, the `window.kiosk` bridge |
| `…/remote` | Web panel and REST (HTTPS), MQTT and Home Assistant |
| `…/commands` | One command catalogue for the panel, REST, MQTT and the bridge |
| `…/log`, `…/state` | Event log, technical log, statistics, tablet state |
| `…/service`, `…/watch` | Background service, autostart, watch service |
| `…/update`, `…/maintenance`, `…/alerts` | Updates, maintenance, alerts and webhook |
| `app/src/main/assets/panel` | Web panel, its English texts and the API description |
| `tools` | Provisioning, release, update, PIN reset, QR generator |

## 📚 Documents

- [SPEC.md](SPEC.md) — the full specification (in Russian): what works and how, every setting (appendix A), where the implementation differs from the plan (18.6).
- [docs/device-test-protocol.md](docs/device-test-protocol.md) — how it was tested on the emulator and on a Galaxy Tab.
- [docs/home-assistant.md](docs/home-assistant.md) — Home Assistant integration.

## 📄 License

[MIT](LICENSE) — free to use, change and share, with no warranty.

<div align="center">
<sub>Android 14+ · full mode on Android 17 · made for tablets that work in plain sight</sub>
</div>
