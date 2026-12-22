<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/carlink-mark-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/carlink-mark-light.svg">
  <img alt="CarLink logo" src="docs/assets/carlink-mark-light.svg" width="120">
</picture>

# CarLink

**CarPlay and Android Auto in one app, for Android car stereos and tablets.**

[![Release](https://img.shields.io/github/v/release/jkaberg/CarLink?label=release)](https://github.com/jkaberg/CarLink/releases)
[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)
[![Android 7.1+](https://img.shields.io/badge/Android-7.1%2B-3DDC84?logo=android&logoColor=white)](#install)

[**Download**](https://github.com/jkaberg/CarLink/releases/latest) ·
[User guide](docs/USER_GUIDE.md) ·
[Troubleshooting](docs/TROUBLESHOOTING.md) ·
[Changelog](CHANGELOG.md) ·
[Docs](docs/README.md)

</div>

> [!NOTE]
> **This is a fork of [F-e-n-y-x/CarLink](https://github.com/F-e-n-y-x/CarLink)** with two goals:
> **performance** (a fast first picture, low delay, stable wireless) and **BYD DiLink 3**
> compatibility. It is developed against a BYD Tang (DiLink 3, Android 10), with BYD's own CarPlay
> and Android Auto apps as the baseline. Other head units should still work, but are not tested here.
>
> Notable changes from the original:
>
> - **Faster connections:** the Wi-Fi Direct link is kept ready between sessions, and dropped
>   sessions reconnect sooner.
> - **Lower delay:** sound, video and Wi-Fi are tuned the way BYD's own apps do it, and Android Auto
>   skips to the newest picture when several arrive at once.
> - **Adapts by itself:** picture quality and sound buffer follow the connection.
> - **Steadier Wi-Fi on DiLink 3:** leaves a 2.4 GHz network while a phone is connected, and rejoins
>   it afterwards. \*
> - **Charge planning on DiLink 3:** Google Maps in Android Auto shows the charge on arrival and plans
>   charging stops, and Apple Maps warns at a low charge. Automatic car detection now works on older
>   BYDs like the Tang. \*
> - **Learns your car's consumption:** Google Maps' charge on arrival follows what your car really uses,
>   and it counts on more in the cold. \*
> - **Speed and gear shared with the phone:** CarPlay keeps your position moving in tunnels. \*
> - **BYD integration:** song and caller on the dashboard \*, calls answered on the phone's own
>   screen \*, directions on the navigation volume, and the AC bar kept on screen.
> - **Wheel buttons on a BYD:** answer and hang up work for CarPlay and Android Auto calls without
>   setup. With no call, the answer button opens Siri or Google Assistant \*.
> - **Better screen rotation:** Android Auto changes between portrait and landscape sooner, and is no
>   longer cut off after the turn.
> - **Android Auto on DiLink 3:** uses the full screen, and music plays through CarLink instead of the
>   car's Bluetooth.
> - **Simpler:** a new Home, a one-tap phone switcher and fewer settings.
> - **Measurable:** optional performance logging, to judge each change from a real drive.
>
> \* Needs ADB enabled on the car and approved for CarLink.

An iPhone gets CarPlay and an Android phone gets Android Auto, by USB cable or wirelessly. No
dongle, account or ads.

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/home/home_ready-phone_car-landscape_dark.webp" alt="Home: a card for each phone"><br><sub>Pick a phone</sub></td>
    <td width="50%"><img src="docs/screenshots/switcher/switcher_panel_car-landscape_dark.webp" alt="The floating button's list of phones"><br><sub>Switch phone from the floating button</sub></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/home/home_connected-carplay_car-landscape_dark.webp" alt="Home with a phone connected"><br><sub>Connected</sub></td>
    <td><img src="docs/screenshots/settings/settings_root_car-landscape_dark.webp" alt="Settings"><br><sub>Settings</sub></td>
  </tr>
</table>

<sub>Rendered from the app with sample data.</sub>

## Features

- **Automatic:** detects the phone, reconnects the last one, and adapts picture and sound to the link.
- **Wireless over Wi-Fi Direct:** no router or hotspot needed. The car's hotspot or a shared Wi-Fi
  network also work.
- **Portrait and landscape:** CarPlay, Android Auto and CarLink's own screens follow a rotating screen.
  On a BYD the phone reconnects after a turn.
- **Several phones:** switch with the floating button.
- **Steering-wheel buttons:** voice, calls, media and navigation knob.
- **Diagnostics:** a shareable log that shows what went wrong, and how the connection performed.

- **BYD extras:** charge planning, turn-by-turn directions on the dashboard and head-up display, and
  the integration listed above.

## Install

You need Android 7.1 or newer on the car stereo or tablet. Install CarLink there, not on your phone.

1. Download an APK from the [latest release](https://github.com/jkaberg/CarLink/releases/latest):
   `arm64-v8a` for most stereos, or the one without a suffix if unsure.
2. Open it, and allow installs from that source when Android asks.
3. Open CarLink and follow the setup. For wireless, pair from the phone's Bluetooth settings.

**Coming from the original CarLink?** Uninstall it first. This fork is signed with its own key, so it
cannot update the original. Certificate SHA-256:
`42:E4:BF:51:95:21:B3:7B:EE:35:BD:D2:35:C7:E6:9B:B7:D7:E4:A6:75:96:E3:B3:54:49:3F:1A:0E:26:E0:2C`

**CarPlay** uses an accessory identity recovered from public Carlinkit firmware. CarLink is not
Apple-certified, so an iOS update may stop CarPlay working. Android Auto does not depend on it.

Problems? See [troubleshooting](docs/TROUBLESHOOTING.md), or
[open an issue](https://github.com/jkaberg/CarLink/issues) with the log from **Diagnostics**.

## Development

[Building](docs/BUILDING.md) · [Architecture](docs/ARCHITECTURE.md) ·
[Performance log](docs/perf/LEDGER.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

## Credits and license

CarLink was created by [F-e-n-y-x](https://github.com/F-e-n-y-x/CarLink); you can
[support the original project](https://github.com/F-e-n-y-x/CarLink#support-carlink). It is built on
[DiPlay](https://github.com/shihabal3amri/DiPlay) (CarPlay, based on
[xcertplay](https://github.com/shilapi/xcertplay)) and
[DiAuto](https://github.com/shihabal3amri/DiAuto) (Android Auto, based on
[Open Headunit](https://github.com/andreknieriem/open-headunit) and
[Michael Reid's headunit](https://github.com/mikereidis/headunit)).

Licensed under the [AGPL-3.0](LICENSE). DiPlay is GPL-3.0 and DiAuto is AGPL-3.0.

Not affiliated with or endorsed by Apple, Google or BYD. CarPlay is a trademark of Apple Inc.;
Android Auto is a trademark of Google LLC; BYD and DiLink belong to their owner.
