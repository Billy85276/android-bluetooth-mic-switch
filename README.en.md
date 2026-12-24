<p align="center">
  <img src="docs/images/btmic/v2/hero.jpg" alt="Main screen and notification controls; green means the Bluetooth headset microphone is in use" width="100%">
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

- **Smart switching**: music keeps its normal quality. While an app records, music pauses and the headset microphone takes over; music continues when you finish.
- **One tap, in the background**: put the icon in a Samsung edge panel, on the home screen or in Quick Settings. It never leaves the app you are using.
- **Notification controls**: pause, resume or end without expanding the notification.
- **Dictation page**: opens a text box so the Typeless bubble has somewhere to appear.
- **Switch on connect**: a chosen headset is ready as soon as it connects (off by default).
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

**While listening to music**: tap the 「耳機麥克風」 (headset microphone) icon, speak, and the music returns about 4 seconds after you finish. If you say nothing, it returns after 20 seconds.

**Headset button**: play/pause keeps working. While the headset microphone is on, one press ends it and pauses any music still playing.

**Calls**: when a phone or internet call rings or starts, the app lets go of the headset. Choose headset, phone or speaker on the call screen. Afterwards the app returns to its previous state.

**Pause**: in standby, tap Pause in the notification to stop automatic switching without disconnecting Bluetooth. A reconnecting headset does not undo it; tap Continue to return to standby.

![Three ways to enable, notification controls and dictation page](docs/images/btmic/v2/quick.jpg)

> Screenshots come from an emulator with a virtual headset.

## Why Typeless refused before

Most switching tools put the phone into call mode. When Typeless sees call mode as it starts recording, it refuses with error -30002.

This app selects the headset with `setCommunicationDevice()` and keeps a silent voice stream playing, but **never enters call mode for dictation**. See the [technical write-up](docs/技術方案.md) (Chinese).

## Privacy

- **No recording**: the app has no microphone permission.
- **Network for updates only**: it reads version information and the installer from the download site. You can turn automatic checks off.
- **Stays on the phone**: settings and drafts are never uploaded or backed up.

## Limits

- A Bluetooth headset cannot play high-quality music and act as a microphone at once, so music pauses while you speak. With smart switching off, the microphone stays on and music stays at call quality.
- If you start speaking without tapping the icon first, the first second may be missed.
- The blue microphone in the status bar needs Android 16, or One UI 8.5 on Samsung, and is not yet confirmed on a real phone.
- You still tap the Typeless bubble yourself.
- An earlier version worked on a Samsung Galaxy S24+ with a helmet headset and Typeless. The button and call handling in 1.5.0 has only been tested on emulators with simulated calls, not with a real internet call app. Other phones and headsets are untested.

## Build and contribute

- [Build and verify](docs/BUILDING.md), [how it works](docs/HOW-IT-WORKS.md), [security review](docs/SECURITY-REVIEW.md), [contributing](CONTRIBUTING.md) (all in Chinese)

## Credits and license

Based on [Bluetooth Mic Router](https://github.com/robertojrdev/bluetooth-mic-router) by Roberto Jr Dev, which derives from [BTMicFix](https://github.com/Endda/BTMicFix) by Doug Lynch (Endda). The GitHub icon is from [Octicons](https://github.com/primer/octicons) (MIT).

[Apache License 2.0](LICENSE). Keep the license and [NOTICE](NOTICE), and state your changes, when you redistribute it.

Not affiliated with Typeless, Samsung or the original authors.
