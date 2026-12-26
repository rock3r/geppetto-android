# Geppetto

Status: draft written without the product interview, because the owner was asleep. Facts the owner
stated are unmarked. Everything marked `(inferred)` needs the owner's confirmation.

## Platform & Form Factors
Android (Jetpack Compose). Phone first; foldables supported (inferred). Tablets, and Android devices with
a hardware keyboard and mouse, are supported (inferred). No Wear, TV or Auto.

## Users
People who want to see and control their own Mac from an Android phone or tablet (inferred). The first
user is the owner, who uses it from another country to reach Macs at home (inferred from how the owner
worked on 2026-12-07).

## Product Purpose
An Android client for the Screen Sharing server built into every Mac. It speaks Apple's own protocol,
including High Performance mode (HEVC video and sound over UDP), so the Mac needs no extra software.

## Positioning
Other Android apps reach a Mac through generic VNC, which is slow and has no sound. This app uses the
Mac's High Performance mode, as Apple's own Screen Sharing app does (inferred). Sound is part of that
mode, and the app plays it.

## Operating Context
- The Mac may be on the same network, or reached over a VPN or SSH tunnel (inferred).
- Another person may be signed in on the Mac. The app must then open a session of the user's own,
  or ask that person for permission.
- Connections can take more than 10 seconds when the Mac wakes up (inferred from upstream notes).

## Capabilities and Constraints
- Macs only. No VNC fallback.
- No GPL code. The app is a Kotlin port of the Apache-2.0 parts of Marionette.
- High Performance mode only, up to and including 1.0 (decided 2026-12-26). Standard mode may come later. Macs without
  High Performance mode get a clear message.
- No test on every phone and macOS version. Geppetto recovers from hardware problems where it can, and asks for a bug
  report where it cannot (decided 2026-12-26).
- Video is HEVC 4:2:0 (pixel format `420f`). Measured: the Pixel 7 Pro hardware HEVC decoder has no
  4:4:4 support, and a Mac streams 4:2:0 when asked.
- Sign-in uses the Mac account's user name and password. Passwords are stored only with the user's
  consent, encrypted with a key from the Android Keystore. The app can ask for a fingerprint, face or
  screen lock before it uses a password.
- The product is named Geppetto (decided 2026-12-08). "Marionette" is upstream's name and cannot be used for it.
  Check EU and US trademark records for "Geppetto" before publishing on the Play Store.

### What the App Does Today
Read from CHANGELOG.md and the code on 2026-12-15. Design must keep room for all of these.

- **Finding Macs:** Macs on the same network appear by themselves (Bonjour). A Mac can also be added by
  host name or IP address.
- **Someone else signed in:** the app offers a session of the user's own.
- **Touch input:** direct mode (a tap clicks under the finger), trackpad mode (with three-finger swipes),
  and a precise mode with a magnifier.
- **Keyboard:** a key row above the on-screen keyboard (Esc, Tab, Command, Option, Control, Shift,
  arrows, F-keys). Hardware keyboards and mice work, and Command shortcuts go to the Mac. A sheet lists
  the Mac's own shortcuts. The phone keyboard keeps the zoom and pans so the focused field stays
  visible.
- **Shared clipboard:** both directions, for text, rich text and pictures. Passwords copied on the
  phone are never sent. A switch in Settings turns it off.
- **Files:** send files to the Mac, get files from the Mac, and share files to the app from other apps.
- **Capture:** screenshots and screen recordings of the Mac's screen, saved on the phone.
- **Display size:** the Mac's virtual display follows the shape of the phone, or uses a fixed size the
  user picks (presets or a custom size, with or without Retina). A rotation does not end the session,
  and an overlay shows while the Mac resizes its display.
- **Background:** the session stays open for 3 minutes in the background, with the stream paused.
- **Geppetto Helper for Mac:** an optional menu bar app, paired with a code. It sends the Mac's current
  shortcuts and its desktops and displays, and tells the phone when a text field gets focus so the
  phone's keyboard opens.
- **External screen:** showing the Mac on an external screen is built but not tested.
- **Settings:** clipboard sharing, display size, Geppetto Helper, and an About section with the
  open-source licences.

- **Sound:** the phone plays the Mac's sound. A switch in Settings turns it off.

## Evidence on Hand
- A real High Performance stream captured from a Mac, and frames decoded from it:
  `../marionette-android-codec-probe/captures/`.
- Codec measurements for the Pixel 7 Pro: `../marionette-android-codec-probe/results/`.
- An app icon and a design system (`DESIGN.md`) exist. Not available yet: store screenshots, product copy.

## Product Principles
- The Mac's screen comes first. Controls stay out of the way until needed (inferred).
- Input must feel immediate. Never hold back input for an animation.
- Say what is happening while connecting, in plain words, on the session screen itself.
- A rotation, fold or window resize never drops the session.

## Accessibility & Inclusion
- Touch targets of at least 48 dp, and text that survives large font scales.
- Hardware keyboard, mouse and trackpad work fully (inferred).

## Explicit Non-Goals
- Generic VNC servers, Windows or Linux hosts.
- File browsing over SSH (inferred, for the first version). Screen Sharing's own file transfer is in
  the app.

## Screens & Flows in Mind
The screens that exist today:
- **Mac list**: saved Macs and Macs found on the network, with sheets to add, edit and sign in.
- **Settings**: display size, clipboard, saved passwords, Geppetto Helper, About.
- **Session**: the Mac's screen, a control strip, the key row, keyboard, shortcuts sheet, file transfer,
  capture, and the connection state.
- **Open-source licences**: the libraries and their licence texts.
