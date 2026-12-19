<p align="center">
  <img src="docs/images/btmic/v2/hero.jpg" alt="Main screen and home-screen quick start panel; green means the Bluetooth headset microphone is in use" width="100%">
</p>

<h1 align="center">Bluetooth Mic Switch</h1>

<p align="center">
  Make Android voice typing use your Bluetooth headset's microphone.<br>
  Works with Typeless・No recording, no data collection・No root
</p>

<p align="center">
  <a href="README.md">繁體中文</a>｜<b>English</b>
</p>

<p align="center">
  <b><a href="https://bt-mic-switch.vercel.app/download/latest.apk">Download the latest APK</a></b>
  ・
  <a href="https://bt-mic-switch.vercel.app/">Website (Chinese)</a>
  ・
  <a href="#quick-start">Quick start</a>
</p>

## The problem

You are wearing a Bluetooth or helmet headset, but Typeless often still records from the **phone's built-in microphone**. With the phone in your pocket, it can barely hear you.

This small app moves recording to the **Bluetooth headset microphone**. Typeless needs no changes.

## Features

- **One tap to switch**: tap the big button. Green means it is in use.
- **Home-screen quick start**: switch without opening the app first.
- **Notification controls**: pause, resume or end without expanding the notification.
- **Dictation page**: opens a text box so the Typeless bubble has somewhere to appear.
- **Switch on connect**: a chosen headset switches over as soon as it connects (off by default).
- **Automation**: Samsung Modes and Routines and similar tools can trigger it.
- **Update notices**: update inside the app when a new version is out.

The app's interface is in Traditional Chinese only.

![Four states: not enabled, in use, paused, Bluetooth off](docs/images/btmic/v2/states.jpg)

## Quick start

You need Android 12 or later and a Bluetooth headset that supports calls.

1. [Download the APK](https://bt-mic-switch.vercel.app/download/latest.apk) on your phone and install it.
2. Connect the headset, open the app and allow "Nearby devices".
3. Tap the big button. Green means it has switched.
4. Open Typeless and speak.

![Home-screen panel, notification controls and dictation page](docs/images/btmic/v2/quick.jpg)

> Screenshots come from an emulator with a virtual headset.

## Why Typeless refused before

Most switching tools put the phone into call mode. When Typeless sees call mode as it starts recording, it refuses with error -30002.

This app selects the headset with `setCommunicationDevice()` and keeps a silent voice stream playing, but **never enters call mode**. See the [technical write-up](docs/技術方案.md) (Chinese).

## Privacy

- **No recording**: the app has no microphone permission.
- **Network for updates only**: it reads version information and the installer from the download site. You can turn automatic checks off.
- **Stays on the phone**: settings and drafts are never uploaded or backed up.

## Limits

- Music drops to call quality while the app is in use, and it uses a little more battery. It stays on until you end it.
- The optional "only while recording" mode keeps music quality but can miss the first second.
- You still tap the Typeless bubble yourself.
- An earlier version worked on a Samsung Galaxy S24+ with a helmet headset and Typeless. Version 1.3.0 has only been tested on an emulator. Other phones and headsets are untested.

## Build and contribute

- [Build and verify](docs/BUILDING.md), [how it works](docs/HOW-IT-WORKS.md), [security review](docs/SECURITY-REVIEW.md), [contributing](CONTRIBUTING.md) (all in Chinese)

## Credits and license

Based on [Bluetooth Mic Router](https://github.com/robertojrdev/bluetooth-mic-router) by Roberto Jr Dev, which derives from [BTMicFix](https://github.com/Endda/BTMicFix) by Doug Lynch (Endda). The GitHub icon is from [Octicons](https://github.com/primer/octicons) (MIT).

[Apache License 2.0](LICENSE). Keep the license and [NOTICE](NOTICE), and state your changes, when you redistribute it.

Not affiliated with Typeless, Samsung or the original authors.
