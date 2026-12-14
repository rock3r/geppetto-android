# Geppetto Helper for Mac: design

Status: design draft, 2026-12-14. Nothing here is built.

The Geppetto Helper is an optional, small Mac app. It gives Geppetto the facts and actions that
the screen-sharing protocol does not offer: the Mac's keyboard shortcuts, which text field has
focus, the Mac's desktops and displays. Geppetto must work fully without it. With it, some
features work better, and a few become possible at all.

## Why a helper

The screen-sharing protocol carries the picture, sound, input, the clipboard and file transfer.
It has no way to read a Mac's settings or to ask what is on the screen. Three needs from
[INTERACTION.md](INTERACTION.md) depend on that:

| Need | Without the helper | With the helper |
|---|---|---|
| Mac shortcuts | SSH with a password (often refused, as on Coso), the user's own edits, or the macOS defaults | Read from the Mac's settings at each session |
| Open the phone's keyboard when a text field gets focus | Not possible; the user taps the Keyboard button | The helper reports focus changes, and Geppetto opens or closes the keyboard |
| Manage desktops (Spaces) | Only "left", "right" and "desktop N" shortcuts, if they are turned on | List, switch to, add and remove desktops |
| Choose which displays to show | Not known which displays exist | The helper lists them |

The helper does not replace the protocol for clipboard or files. It is a fallback there only if
the protocol's own messages turn out not to work in High Performance mode.

## What the helper does, and what it never does

The helper answers a fixed list of requests (see [Messages](#messages)). Nothing else.

It never:

- runs a command or a script that Geppetto sends,
- reads or sends files, except through a file request that the user starts on the phone,
- sends keys or clicks to the Mac (Geppetto does that over the screen-sharing session),
- accepts a connection from a device that is not paired.

## Install and first run

Getting the helper onto the Mac can use the session. Starting it cannot: the protocol has no way
to run a program, and Geppetto will not type commands into Terminal, because those keys go to
whatever window has focus at that moment.

1. During a session, Geppetto offers the helper once, with one sentence about what it adds. The
   user can say "Not now" or "Don't ask again for this Mac".
2. If the user accepts, Geppetto copies `Geppetto Helper.app` (zipped) to the Mac's Downloads
   folder with the protocol's file transfer. This depends on porting file transfer (see
   [INTERACTION.md, later work](INTERACTION.md#later-work)). Until then, the user downloads the
   helper from the project's releases page.
3. The user opens the app on the Mac, through the session. The helper is signed with Developer
   ID and notarized, so Gatekeeper shows only the normal "downloaded from the internet" question.
4. The helper asks to move itself to the Applications folder, and adds itself as a login item
   (`SMAppService`), so it starts with the user's session.
5. The helper asks for the Accessibility permission, and explains it in one sentence. The user
   grants it in System Settings, through the session. Only focus reporting needs it. The other
   features work without it.
6. Pairing starts (next section).

## Discovery and pairing

- The helper runs per user session, as a login item, with a small menu bar icon. One Mac can
  run several helpers at once if several users are signed in.
- It advertises itself with Bonjour as `_geppetto-helper._tcp`. The record names the Mac (its
  computer name) and the signed-in user's short name, so Geppetto can pick the helper of the user
  whose screen it shows.
- Pairing uses a six-digit code. The helper shows the code on the Mac. The user reads it on the
  session screen and types it on the phone. Both sides use the code in a password-authenticated
  key exchange (SPAKE2 or SRP-6a; Geppetto already has an SRP implementation for sign-in). Each
  side then stores the other's long-term public key. A wrong code fails, and the helper allows at
  most three tries per pairing.
- After pairing, every connection is TLS 1.3 with mutual authentication. Each side checks that the
  other presents the stored key. No certificate authority is involved.
- The menu bar menu lists paired phones and can remove any of them. Geppetto's Mac settings can
  remove the pairing from the phone's side.

## Connection

- Geppetto connects to the helper on the local network when a session starts, and closes the
  connection when the session ends. A session never waits for the helper: if the helper does not
  answer within two seconds, Geppetto goes on without it.
- The helper listens only while at least one phone is paired.
- Messages are JSON objects, one per frame, each frame prefixed with its length (32-bit, big
  endian). JSON keeps both sides easy to debug. The volume is small.
- The first message from each side is `hello`, with the protocol version and the features it
  supports. Each side uses only the features both support, so the two apps can be updated
  separately.

## Messages

Requests from Geppetto, and the helper's answers:

| Request | Answer | Permission needed |
|---|---|---|
| `shortcuts.get` | The `AppleSymbolicHotKeys` entries, as in `com.apple.symbolichotkeys` | None |
| `focus.watch` / `focus.unwatch` | Starts or stops `focus` events | Accessibility |
| `displays.list` | Each display: ID, name, size in points and pixels, whether it is built in, main, or a screen-sharing virtual display | None |
| `spaces.list` | The desktops on each display, and which one is showing | None (see risks) |
| `spaces.switch`, `spaces.add`, `spaces.remove` | Done, or an error with a reason | To be found out (see risks) |

Events from the helper:

| Event | Meaning |
|---|---|
| `focus` | A text field got or lost focus. For a field, it carries the field's frame in screen points, so Geppetto can keep the field visible above the phone's keyboard. It never carries the field's text. Secure fields (passwords) are reported as focused text fields, with nothing more. |
| `shortcuts.changed` | The user changed a shortcut on the Mac. Geppetto reads them again. |
| `spaces.changed`, `displays.changed` | Desktops or displays changed. |

## Building and releasing

- Language: Swift, with AppKit. It is a menu bar app (`LSUIElement`), with no Dock icon.
- Licence: Apache-2.0, like Geppetto. No code from the GPL parts of Marionette.
- It lives in this repository, under `mac-helper/`, so one change can update both sides of a
  message.
- Signing and notarization follow Spectre's setup (`~/src/spectre/docs/NOTARIZATION.md`):
  Developer ID signing with the hardened runtime, `notarytool submit --wait`, then
  `stapler staple`, from a keychain profile on Coso for local release builds, and from a GitHub
  Actions workflow for tagged releases. Local development builds are signed ad hoc.
- The bundle ID stays `dev.sebastiano.geppetto.helper` and the Developer ID identity stays the
  same across releases. macOS ties the Accessibility permission to the bundle ID and the
  signature (as Spectre documents for Screen Recording), so changing either makes the user grant
  it again.
- Updates: the menu bar menu checks the project's releases for a newer version and offers it. No
  automatic install in the first version.

## Risks and open questions

- **Desktops (Spaces) have no public API.** Listing them is possible from private CoreGraphics
  (SkyLight) functions. Switching, adding and removing may need those private functions too, or
  driving Mission Control through Accessibility. Private functions can break in any macOS update.
  Build a small test on Coso before promising these features.
- **Focus reporting coverage.** The Accessibility API reports focus well for AppKit apps. Some
  apps (Electron apps, terminals, games) report it badly or not at all. Measure with the apps the
  owner uses before relying on it.
- **File transfer in High Performance mode** is not checked. If it does not work, step 2 of the
  install falls back to the releases page.
- **Several users on one Mac.** Geppetto must match the helper to the user whose session it
  shows. The Bonjour record carries the user name for this. Check it when Geppetto shows another
  user's session ("Use my own session").
- **Network.** The helper needs the phone and the Mac on the same local network, like Bonjour
  discovery of Macs today. Geppetto sessions over other networks work without the helper.
