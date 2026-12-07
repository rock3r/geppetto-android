# Marionette for Android: build plan

## Goal

An Android app that connects to a Mac's built-in Screen Sharing server in High Performance mode.
It shows the Mac's screen and sends touch, mouse and keyboard input to the Mac.

## Constraints from the owner

- No GPL code. Marionette as a whole is GPL-3.0 because it links LibVNCClient. Every package we port
  (`AppleScreenSharing`, `SwiftSRTP`, parts of `RemoteDesktopCore` and `RemoteDesktopTransport`) has an
  `SPDX-License-Identifier: Apache-2.0` header on every source and test file. We port only those files.
  We never read or port `SwiftVNCClient` or `ThirdParty/`.
- Kotlin, not the Swift SDK for Android.
- Macs only. No VNC fallback. High Performance mode first.

## Facts measured on real hardware (2026-12-07/08)

- A viewer can offer only pixel format `420f` (protobuf field 8 of the video settings = `0x1`).
  The Mac then encodes HEVC Main, 4:2:0, full range. We captured such a stream from mac-studio and it
  decodes with ffmpeg (209 of 209 frames, `yuvj420p`).
- The Pixel 7 Pro hardware HEVC decoders do not advertise the RExt profile, so 4:4:4 is not an option
  there. The app offers `420f` only, until a device proves it decodes 4:4:4.
- `tilesPerFrame` must be 1. With 4 tiles, the Marionette receiver misread the stream.
- When another user holds the console, the viewer must use session select (`logInAsSelf`).

## Licence handling

The port is a derivative work of Apache-2.0 code. The repository keeps:

- `LICENSE` (Apache-2.0) and a `NOTICE` that credits Turing Software, LLC, and names the upstream commit.
- An SPDX header on every Kotlin file, and a line that says the file was ported and changed.

## Architecture

| Module | Kind | Contents |
|---|---|---|
| `:ard` | Kotlin/JVM library | Wire format, handshake, SRP and Diffie-Hellman login, record-layer encryption, server and client messages, display layout, session select, media negotiation (protobuf offer), RTP, SRTP, reorder buffer, HEVC/H.264 depacketizer, keysyms, encrypted input. No Android dependency, so it runs in plain JUnit tests. |
| `:ard-session` | Kotlin/JVM library | Coroutine-based connection: TCP control channel, UDP media legs, the session state machine (log in, select session, open, layout, offer, answer, stream), and keyframe requests. |
| `:app` | Android application | Compose UI: list of Macs (saved and found with NSD `_rfb._tcp`), sign-in sheet, session screen. `MediaCodec` HEVC decoding to a `SurfaceView`, AAC-ELD audio to `AudioTrack`, touch and keyboard input, credential storage with the Android Keystore. |

Crypto uses only the JDK: AES (ECB, CBC, CTR), SHA-1/256/512, HMAC, MD5, `BigInteger`, `java.util.zip`.

## Order of work

1. Project skeleton that builds (`:ard`, `:ard-session`, `:app`).
2. Port `:ard` file by file, with the upstream tests ported alongside as JUnit tests. Each file is done
   when its ported tests pass.
3. `:ard-session` with a JVM command-line runner (`ardctl`). It does the same as `marionettectl hp` and
   writes the HEVC stream to a file, so the owner can check the whole path from a Mac without a phone.
4. `:app`: Compose UI following the owner's `android-ux-skills` (PRODUCT.md, adaptive layout, motion rules).
5. Decoding and input on the Pixel 7 Pro.

## What cannot be verified overnight

Logging in to a real Mac needs the owner's password. The owner types it. Everything up to the network
is checked with ported unit tests and captured fixtures. Live checks wait for the owner.

## Changes after review (Fable, 2026-12-08)

An independent review of this plan against the upstream source found these points. They change the
plan as follows.

1. **SRTP is new code, not a port.** Upstream `SwiftSRTP` only wraps Cisco libsrtp. We write
   AES-CM-256 with HMAC-SHA1-80 (RFC 3711, RFC 6188) ourselves: key derivation, the SRTCP index, a
   per-SSRC replay window of 2048, the rollover counter, and `unprotectAfterJump`. We test it against
   RFC test vectors and the ported `SwiftSRTPTests`.
2. **Some RTCP traffic is required, not optional.** Without it the Mac streams badly or stops:
   - a receiver report with a real report block, once a second, on every leg including sound;
   - rate reports (`RCTL`) every 50 ms, each alone in its datagram (port `ReceiveBandwidthEstimator`);
   - a picture acknowledgement after each decoded picture, alone in its datagram;
   - a picture-loss request at start, every 500 ms until a keyframe, never within 1050 ms of the last one.
   The sound leg must be opened and reported on, even before the app plays sound.
3. **`MediaStream.swift` is the core of `:ard-session`.** We also port the test double
   `Tests/AppleScreenSharingTests/ScriptedMac.swift`, so the session can be tested without a password.
4. **The SRP login's first write must be one TCP write** (type byte 36 and message 1 together). Split
   writes made macOS 15.6 `screensharingd` loop until it was restarted.
5. Also port `Compression.swift` and `CursorCache.swift` (cursor shapes), the input holds (about 2.6 s
   after login, about 1 s after each new layout), viewer-side key repeat, and the control-channel
   heartbeat (every 2.1 s; 15 s of silence means the connection is lost).
6. Add `RemoteDesktopInteraction` (gesture and pointer mapping) and `DecodeStallDetector` for the app.
7. `ModularPower.swift` is replaced by `BigInteger.modPow`, which is not constant-time. This is
   recorded as a known limitation.
8. UDP: send to the exact address that TCP reached, read back the granted `SO_RCVBUF`, and use a
   dedicated receive thread.
9. Licence: keep upstream's copyright line in every file, carry the MIT notices of remotex and
   rootshell-vnc, ship `LICENSE` and `NOTICE` in the APK, and keep `docs/PROVENANCE.md`.
   **The name "Marionette" belongs to upstream; Apache-2.0 grants no trademark rights.** The app
   needs its own name before it is published. Until the owner picks one, the code uses the package
   `dev.sebastiano.marionette` as a working name only.
10. UX (owner's `android-ux-skills`): write `PRODUCT.md` before Compose design work (draft only; the
    interview needs the owner). The session must survive rotation and resizing by sending a new display
    configuration. Navigate to the session screen at once and show the connection state there.

## Decisions made overnight (2026-12-08)

- **Target SDK 36 for now.** With target 36, local network access comes with `INTERNET`. Android 17
  blocks the local network for apps that target SDK 37, unless the user grants `ACCESS_LOCAL_NETWORK`
  (doc: kb://android/privacy-and-security/local-network-permission). The NSD picker path does not fit,
  because users also connect to saved addresses and over VPN. So moving to target 37 means asking for
  `ACCESS_LOCAL_NETWORK` at run time before the first connection, and explaining it on the Mac list.
- **Commits are unsigned.** The owner's signing key is in 1Password, which cannot sign unattended.
  Re-sign before pushing: `git rebase --exec 'git commit --amend --no-edit -S' --root`.
