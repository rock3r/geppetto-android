# Geppetto

<img src="docs/assets/icon-512.png" alt="Geppetto's icon: a Mac pointer on two strings in front of a white spotlight" width="128">

Geppetto shows and controls a Mac from an Android phone or tablet. It connects to the Screen
Sharing server that every Mac already has, in High Performance mode: the Mac sends its screen as
an HEVC video stream. The Mac needs no extra software.

![A Mac's desktop on a phone held sideways, with Geppetto's session controls open at the top](https://static.sebastiano.dev/public/30687881-9ab8-4399-9061-102be0b909d2.png)

| Your Macs | A session | The Mac's shortcuts |
|---|---|---|
| <img src="https://static.sebastiano.dev/public/cc739f34-4404-40bd-ad90-ce9e1e0155c0.png" alt="The list of Macs, with one on this network and a new one to add" width="260"> | <img src="https://static.sebastiano.dev/public/fb06faf7-2cd6-4390-b487-9f10294cd0fe.png" alt="A Mac's desktop in the shape of an upright phone, with the session controls open" width="260"> | <img src="https://static.sebastiano.dev/public/c3ba9379-0dc8-425f-9a11-54679384d4c3.png" alt="A sheet with Mac shortcuts such as Mission Control and Spotlight" width="260"> |

The app in these pictures is real. The Macs and the desktop are made up.

**New here? Read the [user guide](docs/USER-GUIDE.md).** It explains the setup, the gestures, access from
outside your home, and what to do when something does not work.

Status: early. Tested on a Pixel 7 Pro and a Pixel 11 Pro, both with Android 17, and a MacBook Pro
(M1 Max) and a Mac Studio with macOS 27. Other phones and Macs have not been tested yet.

## Install

Download the APK from the [releases page](https://github.com/rock3r/geppetto-android/releases) and
open it on the phone. Geppetto needs Android 12 or later, and a phone with a hardware HEVC decoder.
Then [set up the Mac](#set-up-the-mac).

## What works

- **Finding Macs.** Macs on the same network appear by themselves (Bonjour). Any other Mac can be
  added by host name or IP address, for example over a VPN. With Geppetto Helper, a Mac that you
  used at home also opens over a VPN such as Tailscale, with nothing to type. The helper can also show
  a code that adds the Mac when you scan it with the phone. Without the helper,
  Geppetto can list the Macs on your tailnet with a key from Tailscale, or you can give a saved Mac a second address for
  the VPN.
- **Signing in** with the user name and password of an account on the Mac. Geppetto can remember
  the password. It stays on the phone, encrypted with a key from the Android Keystore, and can
  ask for a fingerprint, face or screen lock before each use.
- **Touch.** In direct mode, a tap clicks where the finger is. In trackpad mode, the phone works
  like a Mac trackpad, including three-finger swipes. A precise mode with a magnifier helps with
  small targets.
- **Sound.** The phone plays the Mac's sound. A switch in Settings turns it off.
- **Keyboards.** Above the on-screen keyboard, a row adds the keys a phone keyboard lacks: Esc,
  Tab, Command, Option, Control, Shift, the arrows and the F-keys. A hardware keyboard and mouse
  work too. On Android 17, Command shortcuts such as Command-S go to the Mac instead of to
  Android.
- **Dictation.** With Geppetto Helper, you can dictate to the Mac with Gboard. The microphone stays off
  in password fields and terminals.
- **Mac shortcuts.** A sheet lists the Mac's own keyboard shortcuts, for example for Mission
  Control, so they work from a touch screen.
- **Clipboard.** Text, rich text and pictures go both ways. Text that Android marks as a password
  is never sent. A switch in Settings turns sharing off.
- **Files.** Send files to the Mac, get files from it, or share files to Geppetto from another
  app.
- **Screenshots and screen recordings** of the Mac's screen, saved on the phone.
- **Rotation and resizing.** The Mac's display follows the phone's shape. A rotation does not end
  the session.
- **Background.** The session stays open for a while when Geppetto goes to the background. The
  stream pauses until Geppetto comes back.
- **Reconnecting.** When the phone loses the network during a session, Geppetto connects again by itself.

Showing the Mac on an external screen is built but has not been tested.

The [user guide](docs/USER-GUIDE.md#control-the-mac) lists the gestures and buttons. The design behind them is in
[docs/INTERACTION.md](docs/INTERACTION.md).

## Set up the Mac

1. On the Mac, open System Settings › General › Sharing, and turn on Screen Sharing.
2. Under the (i) button next to it, allow access for your user account.

Geppetto uses only High Performance mode, which needs a Mac with Apple silicon and macOS 14 Sonoma or later. We tested
macOS 27 and Pixel phones. Other phones and macOS versions should work: if yours has a problem, please
[send a report](#report-a-problem). Then open Geppetto on the phone and tap your Mac. The [user guide](docs/USER-GUIDE.md) has the next steps.

## Optional: Geppetto Helper

Geppetto Helper is a small Mac app. Geppetto works without it. With it:

- The phone's keyboard opens when you click a text field on the Mac, also in web pages in Chrome and Firefox.
- You can dictate in those text fields.
- The Shortcuts sheet shows the Mac's own shortcuts.
- A saved Mac also opens over your VPN.

<img src="https://static.sebastiano.dev/public/2c5c22a6-f555-4811-a4f2-42a05056472a.png" alt="A form on a web page on the Mac. Its message field is selected, the phone's keyboard is open and its microphone is on" width="260">

During a session, Geppetto offers to copy the helper to the Mac. Open it there once, then tap Pair on the phone. The
[user guide](docs/USER-GUIDE.md#add-geppetto-helper) shows each step, and [docs/HELPER.md](docs/HELPER.md) explains
how the helper works inside.

## Report a problem

In Geppetto, open Settings › Report a problem. The same button is on the screen that shows when a
session fails. Geppetto makes a zip file with:

- a log of what it did in the last eight sessions
- Android's log of Geppetto, and why Android last closed it
- the phone's model, Android version and decoders
- the network type and, on Wi-Fi, the signal and speed, but never the network's name
- Geppetto's settings
- if Geppetto Helper is paired: the Mac's model and macOS version, its displays, which known remote desktop
  apps run on it, and what macOS wrote about Screen Sharing in the last 20 minutes

You can read every part before you send it. "Send by email" opens your email app with the file
attached. Nothing leaves the phone until you send it.

Geppetto replaces the names and addresses of your Macs with labels such as "Mac 1". It never logs
passwords, typed text, the clipboard or the names of files you send. The report also has lines that Android
and macOS write, so look through it before you share the file in public.

## Build

Geppetto needs Android 12 (API 31) or later, and a phone with a hardware HEVC decoder.

```bash
./gradlew :app:assembleDebug
```

The app is in `app/build/outputs/apk/debug/`. [docs/TESTING-ON-DEVICE.md](docs/TESTING-ON-DEVICE.md)
explains how to test it on a phone.

To run the unit tests:

```bash
./gradlew :ard:test :ard-session:test :app:testDebugUnitTest
```

To test the main flows and the accessibility of every screen, start an emulator. You do not need a Mac: the tests bring a scripted one. They delete the Macs saved
in the debug app, so use an emulator and not your own phone.

```bash
./gradlew :app:connectedDebugAndroidTest
```

| Module | What it holds |
|---|---|
| `ard` | The Screen Sharing protocol: messages, encryption and media formats |
| `ard-session` | The connection to a Mac and the High Performance session engine |
| `app` | The Android app |
| `gesture-tool` | A test app that sends gestures and clipboard content on a phone |
| `mac-helper` | Geppetto Helper for Mac (Swift) |

## Licence and credits

Geppetto is licensed under the [Apache License 2.0](LICENSE).

Parts of Geppetto are a Kotlin port of [Marionette](https://github.com/TuringSoftware/Marionette)
by Turing Software, LLC. Only files that are licensed under the Apache License 2.0 were ported.
[NOTICE](NOTICE) lists the work that Geppetto builds on, and
[docs/PROVENANCE.md](docs/PROVENANCE.md) says where each file comes from. The app shows the same
credits in Settings › About.

Geppetto is not made by Apple and is not connected to Apple. Mac and macOS are trademarks of
Apple Inc.
