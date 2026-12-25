# Changelog

This file lists the changes in each release of Geppetto. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/). Version numbers follow
[Semantic Versioning](https://semver.org/).

How releases work: new changes go under "Unreleased". To make a release, rename "Unreleased" to
the new version and date, then push a tag such as `v1.2.3`. A GitHub Actions workflow builds the
Android app and Geppetto Helper for Mac, and publishes them on the releases page. The release
notes are the section for that version, followed by the list of commits since the last release.
[docs/RELEASING.md](docs/RELEASING.md) has the full steps.

## [Unreleased]

## [0.3.0] - 2026-12-25

Problem reports, Macs that also open when you are away, and easier pairing.

### Added

- Report a problem, from Settings or from the screen that shows when a session fails. Geppetto makes a
  zip file that you can read first, and then send by email or share. Nothing is sent by itself.
- A report also has the Mac's side when Geppetto Helper is paired: the macOS version, the displays, other
  remote desktop apps that run, and what macOS logged about Screen Sharing in the last 20 minutes. If that
  is too much, errors and Screen Sharing's own lines are kept first.
- Geppetto keeps a small log of the last eight sessions on the phone, for these reports. It hides the
  names and addresses it knows, and never holds passwords, typed text or the clipboard. On Wi-Fi it
  notes the signal and the link speed, because a weak network is a common cause of a missing picture.
- A saved Mac also opens when you are away and use a VPN such as Tailscale, with the same tap. Geppetto
  Helper tells the phone the Mac's other addresses, so connect once at home with version 0.3.0 of both.
  Before it uses another address, Geppetto checks that it reached the same Mac.
- A saved Mac can have a VPN address that you type, for a Mac without the helper. Geppetto uses it when the
  usual address does not answer, so one entry works at home and away.
- Add a Mac by scanning a code. Choose Pair a Phone in Geppetto Helper on the Mac, then Add a Mac and
  Scan a code on the phone. This saves the Mac with all its addresses and pairs the phone, with nothing
  to type but the password. Geppetto asks for the camera only on that screen.
- Pair with Geppetto Helper during a session with one tap. The Mac shows its code, and Geppetto reads it from
  the picture. You can still type the six digits.
- When the phone loses the network during a session, Geppetto says so and reconnects by itself. It tries for
  two minutes, and at once when the phone gets another network, also under a VPN.
- A moving shape shows that Geppetto is busy while it connects or reconnects.
- The Mac list says "Over Tailscale" or "Over VPN" for a Mac that answers there, with an icon for each.
- The Mac list shows what each Mac is: a laptop, an iMac, a Mac mini, a Mac Studio or a Mac Pro. Geppetto
  learns it on the Mac's own network, or from Geppetto Helper, and remembers it.
- Geppetto puts Geppetto Helper straight into the Mac's Applications folder. There is no zip file to
  unpack any more, unless the account on the Mac may not add apps there.
- Geppetto Helper has a settings window, with its version, the paired phones and its permissions.
- When the helper connects or disconnects during a session, a small pill around the camera says so. Tap it
  to open the helper's sheet.

### Changed

- Geppetto looks for the helper while it signs in, not after the picture arrives, so the helper is ready sooner.
- The session's controls have a Helper button, with a dot when the helper needs you. Its state, pairing and
  updates were at the end of the Shortcuts sheet before.
- When the Mac cannot start sound and picture, the message says what to check instead of "NoConfiguration".

### Fixed

- If the helper ran on the Mac but showed no code, Geppetto said that it was ready to pair, and only in the helper's
  sheet. Geppetto now offers to pair by itself, and the Mac shows the code when you tap Pair.
- Geppetto often got no answer from the helper on a Mac with Little Snitch or another network filter. It now
  waits a moment before its first message, and tries up to three times.
- The code field turned red for a moment after the helper had paired. Pairing now also shows that it is working.
- When the picture stopped, Geppetto said that it was resizing the Mac's display. It now says that it is getting
  the picture back.
- The keyboard no longer closes and opens again when you move to another field, for example while you edit a Mac.
- "Open at Login" in Geppetto Helper could do nothing and not say why. The switch is now in the settings
  window, which says when macOS has the login item switched off, and opens the right page.

### Known issues

- While Jump Desktop shows the same Mac with a Fluid connection, Geppetto may show no picture, or clicks may do
  nothing. Close that connection first.
- After a lost connection, macOS can refuse new connections for some seconds. Geppetto keeps trying.

## [0.2.0] - 2026-12-24

Pairing over a VPN, and clicks that work better.

### Added

- Geppetto Helper works over a VPN such as Tailscale. Before, the phone found the helper only on the
  same local network. This needs version 0.2.0 of the app and of the helper. The VPN and the Mac's
  firewall must let TCP ports 43788 to 43791 through.
- In precise mode, tap with two more fingers for a right-click.
- When the helper shows a pairing code on the Mac, the phone asks for it by itself. The Shortcuts
  sheet has a new button, "Pair with the helper", which says what to check if no helper answers.

### Fixed

- A double tap in direct mode is now a double click. Before, the second tap moved the pointer, so
  the Mac often saw two single clicks.
- In precise mode, the pointer stays still while another finger taps, so double and triple clicks work.

### Changed

- When no picture arrives from the Mac, the message now suggests closing other remote desktop apps.

### Known issues

- Geppetto cannot find Geppetto Helper 0.1.0 over a VPN, so it cannot update it there. Install the new
  helper from this page, or choose "Add the helper to this Mac" in the Shortcuts sheet and open it
  on the Mac.
- While Jump Desktop shows the same Mac with a Fluid connection, Geppetto may show no picture. Close
  that connection first.

## [0.1.0] - 2026-12-24

The first release.

### Added

- Geppetto shows and controls a Mac from an Android phone or tablet. It uses the Screen Sharing
  server that every Mac already has, in High Performance mode. The Mac sends its screen as an
  HEVC video stream. The Mac needs no extra software.
- Macs on the same network appear in the list by themselves (Bonjour). You can also add a Mac by
  host name or IP address, for example over a VPN.
- You sign in with the user name and password of an account on the Mac. Geppetto can remember
  the password. The password stays on the phone, encrypted with a key from the Android Keystore.
  Geppetto can ask for a fingerprint, face or screen lock before it uses the password.
- The phone plays the Mac's sound. A switch in Settings turns it off.
- Touch input has two modes. In direct mode, a tap clicks where the finger is. In trackpad mode,
  the phone works like a Mac trackpad, with three-finger swipes. A precise mode with a magnifier
  helps with small targets.
- A row above the on-screen keyboard adds the keys that a phone keyboard does not have: Esc, Tab,
  Command, Option, Control, Shift, the arrow keys and the F-keys.
- The on-screen keyboard can correct and suggest words while you type on the Mac. With the helper,
  password fields and terminals get plain keys. A switch in Settings turns this off.
- A hardware keyboard and mouse work. On Android 17, Command shortcuts such as Command-S go to the
  Mac and not to Android.
- A sheet lists the Mac's own keyboard shortcuts, for example for Mission Control, so you can use
  them from a touch screen.
- The clipboard works in both directions for text, rich text and pictures. Geppetto never sends
  passwords that you copy on the phone. A switch in Settings turns clipboard sharing off.
- You can send files to the Mac, get files from the Mac, and share files to Geppetto from other
  apps.
- You can save screenshots and screen recordings of the Mac's screen on the phone.
- The Mac's display follows the shape of the phone. Rotating the phone does not end the session.
- When Geppetto goes to the background, the session stays open for 3 minutes. The stream pauses
  until Geppetto comes back.
- Geppetto Helper for Mac is a new, optional menu bar app. It gives Geppetto the Mac's current
  keyboard shortcuts, tells Geppetto when a text field gets focus so that the phone's keyboard
  opens, and lists the Mac's desktops and displays. The phone and the Mac pair with a code.
  Geppetto works without the helper.
- Geppetto brings the helper with it. During a session it offers to copy the helper to the Mac, where
  you open it once. When the app has a newer helper than the Mac, it offers to update it.
- Settings › About lists every open-source library in the app, with its full licence text.

### Known limits

- Screen recordings have no sound.
- Showing the Mac on an external screen is built, but nobody has tested it yet.
- Geppetto was tested only on a Pixel 7 Pro and a Pixel 11 Pro, both with Android 17, and a MacBook
  Pro (M1 Max) with macOS 27. High Performance mode needs a Mac with Apple silicon.
