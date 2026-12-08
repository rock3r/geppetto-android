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
Mac's High Performance mode, as Apple's own Screen Sharing app does (inferred).

## Operating Context
- The Mac may be on the same network, or reached over a VPN or SSH tunnel (inferred).
- Another person may be signed in on the Mac. The app must then open a session of the user's own,
  or ask that person for permission.
- Connections can take more than 10 seconds when the Mac wakes up (inferred from upstream notes).

## Capabilities and Constraints
- Macs only. No VNC fallback.
- No GPL code. The app is a Kotlin port of the Apache-2.0 parts of Marionette.
- High Performance mode first. Standard mode is an open decision.
- Video is HEVC 4:2:0 (pixel format `420f`). Measured: the Pixel 7 Pro hardware HEVC decoder has no
  4:4:4 support, and a Mac streams 4:2:0 when asked.
- Sign-in uses the Mac account's user name and password. Passwords are stored only with the user's
  consent, protected by the Android Keystore (inferred).
- The product is named Geppetto (decided 2026-12-08). "Marionette" is upstream's name and cannot be used for it.
  Check EU and US trademark records for "Geppetto" before publishing on the Play Store.

## Evidence on Hand
- A real High Performance stream captured from a Mac, and frames decoded from it:
  `../marionette-android-codec-probe/captures/`.
- Codec measurements for the Pixel 7 Pro: `../marionette-android-codec-probe/results/`.
- Not available yet: screenshots, brand assets, product copy, an app icon.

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
- File browsing over SSH (inferred, for the first version).

## Screens & Flows in Mind
Hints only (inferred):
- **Mac list**: saved Macs and Macs found on the network.
- **Sign in**: user name and password, with an option to remember them.
- **Session**: the Mac's screen, a control strip, keyboard, and the connection state.
