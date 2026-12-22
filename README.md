<div align="center">

# Tablet as a Kiosk

Turn an Android tablet into a kiosk that shows only your websites and the apps you choose.

**English** · [Русский](README.ru.md)

[![Release](https://img.shields.io/github/v/release/Antonio112009/tablet-as-a-kiosk?label=release&color=2ea44f)](https://github.com/Antonio112009/tablet-as-a-kiosk/releases/latest)
![Android 14+](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

<br>

<img src="docs/screenshots/en/home.png" width="250" alt="Home screen with tiles: Home Assistant, Wikipedia, Calendar, Clock, Calculator">
&nbsp;
<img src="docs/screenshots/en/pin.png" width="250" alt="PIN entry after the secret gesture">
&nbsp;
<img src="docs/screenshots/en/kiosk-off.png" width="250" alt="The kiosk is off">

</div>

<br>

Tablet as a Kiosk locks a tablet to the content you pick. Mount it on a wall with a Home Assistant dashboard next to a calendar and a clock, run a single booking site at a reception desk, or give visitors a handful of apps and nothing else. The tablet stays there until someone who knows the secret gesture and the PIN lets it out.

## Highlights

<table>
<tr>
<td width="33%" valign="top">

**🔒 Real lockdown**

As the device owner, the app closes Home, the notification shade, the power menu and the way into Android settings.

</td>
<td width="33%" valign="top">

**🧩 Sites and apps as tiles**

One tile opens full screen. Several tiles become a home screen. A site's name and icon are picked up automatically.

</td>
<td width="33%" valign="top">

**🔑 A secret way out**

A gesture in a corner of the screen, then a PIN. Visitors see nothing that hints at it.

</td>
</tr>
<tr>
<td valign="top">

**⏸️ Off when you need it**

Turn the kiosk off for 30 minutes, 2 hours or until you turn it back on, and use the tablet as usual.

</td>
<td valign="top">

**🌐 Remote control**

A web panel over HTTPS, a REST API and Home Assistant over MQTT, next to the admin panel on the tablet itself.

</td>
<td valign="top">

**🩺 Looks after itself**

Screen timers, a screensaver, checks that every site still opens, and an event log you can export.

</td>
</tr>
</table>

The interface is in English and Russian.

## A closer look

### Your content as tiles

<table>
<tr>
<td width="42%" align="center"><img src="docs/screenshots/en/add-site.png" width="330" alt="Adding a website: the name and icon are detected"></td>
<td valign="top">

A tile is a website or an app installed on the tablet. With one tile the kiosk opens it full screen; with several, visitors get a home screen and choose.

When you add a website, the tablet opens the address itself and:

- fills in the site's name and icon;
- tells you at once whether the site loads from the tablet;
- tries `https` first and falls back to `http`, which devices on a local network such as Home Assistant often need.

Every site tile is then checked every 5 minutes, and the status screen names any site that stopped opening.

</td>
</tr>
</table>

### A way out that only you know

<table>
<tr>
<td valign="top">

The admin panel opens with a gesture followed by a PIN of 4 to 12 digits. Wrong PINs lock the entry for a while.

You choose the gesture:

- quick taps in a corner;
- holding a finger in a corner;
- a series of swipes with one, two or three fingers.

A changed gesture is saved only after you perform it on a test screen, so you cannot lock yourself out with a gesture you cannot do. "Test the gesture" lets you try the current one at any time.

</td>
<td width="42%" align="center"><img src="docs/screenshots/en/exit-and-pin.png" width="300" alt="Exit and PIN settings"></td>
</tr>
</table>

### The tablet is yours when you need it

<table>
<tr>
<td width="42%" align="center"><img src="docs/screenshots/en/turn-off.png" width="330" alt="Turn the kiosk off: 30 min, 2 h or for a long time"></td>
<td valign="top">

"Turn the kiosk off" hands the tablet back: the usual desktop opens, and Home, apps and Android settings work again.

- **For 30 minutes or 2 hours** the kiosk turns itself back on afterwards.
- **For a long time** it stays off until you turn it on, even after a reboot.

To bring it back sooner, open the **Kiosk** app and tap "Turn the kiosk on".

</td>
</tr>
</table>

### Manage it on the tablet or from a browser

<table>
<tr>
<td width="34%" align="center" valign="top"><img src="docs/screenshots/en/overview.png" width="250" alt="Admin panel on the tablet"></td>
<td align="center" valign="top"><img src="docs/screenshots/en/web-panel.png" width="520" alt="Web panel in a browser"></td>
</tr>
<tr>
<td align="center"><sub>Admin panel on the tablet</sub></td>
<td align="center"><sub>Web panel in a browser</sub></td>
</tr>
</table>

Both panels have the same sections: an overview with one-tap actions, settings, status, and the event log. Each action says what it does in plain words. The web panel adds a technical log, statistics and API tokens.

## Full mode and light mode

| | Full mode | Light mode |
|---|---|---|
| **How it is set up** | Factory reset, then one command over USB | Installed like any app |
| **Home and recent apps** | Blocked by the system | The kiosk is the home app and returns from other apps |
| **Notification shade** | Blocked | Closed as soon as it opens |
| **Power menu** | Blocked, or allowed in settings | Cannot be blocked |
| **App updates** | Installed silently | Confirmed on the screen |
| **Reboot from the panel** | Yes | No |

Full mode is the one to use for a tablet that works unattended. Light mode is for trying the app or for a tablet you cannot reset.

## Install

**What you need**

- A tablet with Android 14 or newer. For full mode it must be freshly reset: Android lets an app become the device owner only before any account is added.
- A computer with [`adb`](https://developer.android.com/tools/releases/platform-tools) and a USB cable.

**Steps for full mode**

1. Download the APK from the [latest release](https://github.com/Antonio112009/tablet-as-a-kiosk/releases/latest) and clone this repository for the scripts in `tools/`.
2. Factory-reset the tablet and go through the initial setup **without** adding Google or Samsung accounts.
3. On the tablet, turn on developer options and USB debugging, connect the cable and accept the computer's key.
4. On the computer, run:

   ```bash
   tools/provision.sh tablet-as-a-kiosk-1.1.0.apk
   ```

5. Follow the setup wizard on the tablet: language, PIN, what to show, who uses the tablet, gesture test.

The kiosk now starts by itself after every reboot.

<details>
<summary>Other ways: light mode and QR code</summary>

<br>

**Light mode.** Install the APK as an ordinary app and open it. The wizard asks to make the kiosk the home app and to grant permissions.

**QR code** (another way into full mode, without a cable):

```bash
tools/provision-qr.sh app-release.apk https://example.com/kiosk.apk "Wi-Fi" "password"
```

Paste the resulting JSON into `tools/qr.html`, open the page in a browser and scan the code on a reset tablet (tap the welcome screen six times).

</details>

### After setup: USB debugging

USB debugging was needed to install the kiosk. Whether to leave it on depends on where the tablet lives.

| | Leave it on | Block it |
|---|---|---|
| **Good for** | A tablet at home or in a place only you can reach | A tablet that visitors can touch |
| **Updates** | Over the cable with `tools/update.sh`, or from the web panel | From the web panel only |
| **Forgotten PIN** | `tools/reset-pin.sh`, or a new PIN from the web panel | A new PIN from the web panel only |

With debugging on, only a computer whose key you already accepted on the tablet can connect.

To block it, open Settings → Exit and protection → "For specialists" and turn on "Block USB debugging" (full mode only). The search field at the top of Settings finds it faster: type "debugging".

> [!WARNING]
> Before blocking USB debugging, turn on the web panel and make sure you remember its password. With debugging blocked, the web panel off and the PIN forgotten, the only way back in is a factory reset from the recovery menu.

## Everyday use

| To do this | Do that |
|---|---|
| Open the admin panel | 7 quick taps in the top-left corner, then the PIN |
| Use the tablet as an ordinary one | Admin panel → "Turn the kiosk off" |
| Bring the kiosk back | It returns on the timer, or open the **Kiosk** app → "Turn the kiosk on" |
| Go back to the tiles from a site | The system Back button (swipe up from the bottom edge) |
| Stay signed in on your own dashboard | Settings → Visitors and session → turn off "Reset the session when idle" |
| Change the language | "Language" in the admin panel, or the button on the PIN screen |
| Update the app over the cable | `tools/update.sh path/to/app.apk` keeps the settings |
| Recover from a forgotten PIN | `tools/reset-pin.sh` while USB debugging is allowed |

## Remote control

**Web panel.** On the tablet, open Settings → Network and control, turn on "Remote access" and "Web panel" and set a password. Then open `https://<tablet IP>:8443`. The certificate is self-signed: compare its fingerprint with the Status screen before accepting the browser warning.

**REST API.** Tokens are created in the panel's "Access" section. The API is described at `https://<tablet IP>:8443/api/v1/openapi.json`.

```bash
curl -k -H "Authorization: Bearer tk_…" https://192.168.1.50:8443/api/v1/status
```

**Home Assistant.** Enter the MQTT broker in Settings → Network and control. The tablet appears as a device with sensors, buttons and switches. Examples are in [docs/home-assistant.md](docs/home-assistant.md) (in Russian).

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
