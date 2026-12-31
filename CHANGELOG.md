# Changelog

This file lists the changes in each release of Geppetto. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/). Version numbers follow
[Semantic Versioning](https://semver.org/).

How releases work: new changes go under "Unreleased". To make a release, rename "Unreleased" to
the new version and date, then push a tag such as `v1.2.3`. A GitHub Actions workflow builds the
Android app and Geppetto Helper for Mac, and publishes them on the releases page. The release
notes are the section for that version, and then a closed list of the commits since the last release.
[docs/RELEASING.md](docs/RELEASING.md) has the full steps.

## [Unreleased]

### Changed

- Geppetto now asks before it forgets a paired Mac or your Tailscale key, and says what that means.
- Several texts in the app and in Geppetto Helper now say more exactly what happens. For example, Settings says that dictation needs **Autocorrect and suggestions**.

### Fixed

- Dictate or paste text with several paragraphs in a chat box, and it stays one message. Before, each line break sent the message.
- With Geppetto Helper, tap a text field on the Mac to open the keyboard again after you close it. Before, this did not work while the field was still selected.

## [0.5.0] - 2026-12-30

Geppetto now notices text fields in web pages in Chrome and Firefox. It is also safer on a Mac that several people use. Both need the new Geppetto Helper on the Mac, so update it when Geppetto offers it.

### Type and dictate in your browser

- Click a text field in a web page in Chrome or Firefox, and the phone's keyboard opens by itself. You can also dictate there with Gboard. The first time after you connect can take a few seconds.
- In password fields on web pages, the microphone stays off.
- This should also work in Edge, Brave, Arc, Opera and Vivaldi, but nobody has tested them yet. Firefox was tested only with a small test page on the Mac, not from a phone.

| In a text field, the microphone works | In a password field, it stays off |
|---|---|
| <img src="https://static.sebastiano.dev/public/2c5c22a6-f555-4811-a4f2-42a05056472a.png" alt="A form on a web page on the Mac. Its message field is selected, the phone's keyboard is open and its microphone is on" width="260"> | <img src="https://static.sebastiano.dev/public/568be33d-ef05-48c7-96e2-22b550bc1c89.png" alt="A sign-in page on the Mac. Its password field is selected and the keyboard's microphone is crossed out" width="260"> |

The app and the keyboard in these pictures are real. The Mac and the website are made up.

### Macs that several people use

- If several people are logged in to the same Mac, Geppetto uses only the helper of the person that you signed in as. If it finds only the helper of another person, it tells you, and keeps looking for yours.
- If the Mac cannot say whose helper it is, the phone's keyboard does not learn what you type, and dictation stays off. This can happen with a helper from before 0.5.0 when you sign in with your full name or email address.

<img src="https://static.sebastiano.dev/public/0453fe33-7ba6-462d-9d71-e8a5704d896a.png" alt="Geppetto says: The helper on Mac Studio runs for another user of the Mac" width="360">

### Fixed

- In trackpad mode, a tap no longer clicks while the pointer is not in the picture. The first tap shows the pointer, and the next one clicks.
- When another app adds a display to the Mac while you fold or turn the phone, the picture gets the right size.

### Update from 0.4.1

Install the new APK over the old one. At your next session, Geppetto offers to update the helper on the Mac.

### Known issues

- While Jump Desktop shows the same Mac with a Fluid connection, Geppetto may show no picture, or clicks may do nothing. Close that connection first.
- If Jump Desktop was connected to the Mac before Geppetto, the Mac's Dock can be missing. Disconnect both, then connect Geppetto first.
- If you use an app that arranges windows on the Mac, it can put a browser window in a slightly wrong place while your phone is connected.
- The change for Macs that several people use was tested only with simulated helpers, not yet on a Mac with two people logged in.
- After a lost connection, macOS can refuse new connections for some seconds. Geppetto keeps trying.
- Showing the Mac on an external screen is built, but nobody has tested it yet.

## [0.4.1] - 2026-12-29

You can now dictate to your Mac with Gboard. The phone's keyboard also opens for text fields in Codex. Both need Geppetto Helper on the Mac, so update it when Geppetto offers it.

### Dictate to your Mac

- Select a text field on the Mac, and Gboard's microphone works. Before, it was always off.
- In password fields and terminals the microphone stays off. It also stays off without Geppetto Helper, because then Geppetto does not know which field is active.
- **Your keyboard can now learn words that you type in normal text fields on the Mac**, as it does in other apps. Gboard takes dictation only when it may learn. Geppetto still asks the keyboard not to learn from password fields and terminals, or when it does not know the field. For plain keys everywhere, turn off **Autocorrect and suggestions** in Settings.

### Fixed

- The phone's keyboard now opens by itself for text fields in Codex, and in apps that are built the same way. The first time can take about three seconds.
- The pointer now shows while you move it from the phone, also when the Mac hides it.
- When another remote desktop app adds a display to the Mac, the picture keeps its shape and the pointer is in the right place.

### Update from 0.4.0

Install the new APK over the old one. At your next session, Geppetto offers to update the helper on the Mac.

### Known issues

- While Jump Desktop shows the same Mac with a Fluid connection, Geppetto may show no picture, or clicks may do nothing. Close that connection first.
- If Jump Desktop was connected to the Mac before Geppetto, the Mac's Dock can be missing. Disconnect both, then connect Geppetto first.
- If several people are logged in to the same Mac, Geppetto can use the helper of another person. Do not rely on it to recognise password fields there.
- After a lost connection, macOS can refuse new connections for some seconds. Geppetto keeps trying.
- Showing the Mac on an external screen is built, but nobody has tested it yet.

## [0.4.0] - 2026-12-27

Geppetto can now list your Macs from Tailscale, without any app on the Mac. When something cannot work, it tells you
why. It is also easier to use with a screen reader or a hardware keyboard.

### Find your Macs on Tailscale

<img src="https://static.sebastiano.dev/public/f6dccdfe-c96a-43a4-8e34-f15f3f4edcb0.png" alt="The Mac list, with the section On your tailnet and three Macs in it" width="260">

- Add a key from Tailscale in Settings, and Geppetto lists the Macs on your tailnet. Tap one to add it. There are no
  addresses to type. The [user guide](https://github.com/rock3r/geppetto-android/blob/main/docs/USER-GUIDE.md#list-your-macs-from-tailscale) shows how to make the key.
- If you saved a Mac with its address at home, Geppetto offers to add its Tailscale address.
- The key can only read the list of your devices. It stays encrypted on the phone, and goes only to Tailscale.
- You do not need this for Macs that are paired with Geppetto Helper.

### Know why it does not work

<img src="https://static.sebastiano.dev/public/21714697-419f-4a46-ad49-5cb6818c88f0.png" alt="Geppetto says that a Mac does not offer High Performance mode, and which Macs it works on" width="260">

- Geppetto says clearly when it cannot use a computer: a Mac with an Intel processor or an old macOS, a Mac whose one
  High Performance session is in use, or a computer that is not a Mac.
- The list already marks a Mac that is known to have an Intel processor.
- When a Mac at a Tailscale address does not answer and Tailscale is off on the phone, Geppetto says to turn it on.

### Use it your way

- TalkBack can read all of Geppetto's own screens, click on the Mac and open the session's controls. To hear what is on the
  Mac, use VoiceOver on the Mac: its speech plays on the phone. The
  [user guide](https://github.com/rock3r/geppetto-android/blob/main/docs/USER-GUIDE.md#use-a-screen-reader) explains both.
- On a hardware keyboard, Control-Shift-Escape opens the session's controls. A ring shows which control is selected.
- On Android 17, shortcuts from a hardware keyboard reach the Mac again.

### Fixed

- Fast typing with capitals on a hardware keyboard no longer loses letters.
- On a busy phone, a short press on a hardware keyboard no longer types a letter twice. A held key now repeats at the
  speed that is set on the phone.
- On Android 16, Backspace on a hardware keyboard no longer stays pressed on the Mac.
- Geppetto no longer crashes when a session ends as soon as it starts.
- When the phone cannot decode the Mac's picture, Geppetto tries another decoder before it gives up. Then it offers to
  send a report.
- On phones with a small video decoder, the Mac gets a display without Retina, instead of no picture.
- When the phone cannot play the Mac's sound, the session goes on without it.

### Security

These changes come from a security review. Update the helper on your Macs to get all of them.

- A scanned code can no longer change a Mac that the phone already knows, unless the helper proves that it is that Mac.
- The phone keeps a pairing when a computer on the network claims not to know the phone. Before, it forgot the pairing.
- Stop Pairing on the Mac now also stops a phone that is pairing at that moment.
- The helper says so when it could not save that a phone was removed.
- The helper refuses updates that unpack to a very large size, and limits what unknown computers can send to it.
- The helper that you install no longer contains its development mode.

### Update from 0.3.0

Install the new APK over the old one. At your next session, Geppetto offers to update the helper on the Mac.

### Known issues

- While Jump Desktop shows the same Mac with a Fluid connection, Geppetto may show no picture, or clicks may do
  nothing. Close that connection first.
- After a lost connection, macOS can refuse new connections for some seconds. Geppetto keeps trying.
- Showing the Mac on an external screen is built, but nobody has tested it yet.

## [0.3.0] - 2026-12-25

Your Macs now open when you are away from home, with the same tap. Pairing takes one tap, and Geppetto
reconnects by itself when the network drops. The new
[user guide](https://github.com/rock3r/geppetto-android/blob/main/docs/USER-GUIDE.md) explains how to use it all.

### Open your Mac from anywhere

<img src="https://static.sebastiano.dev/public/3751caea-35c4-4163-be02-1df0668d1d9e.png" alt="The Mac list, with one Mac over Tailscale and one over another VPN" width="260">

- A saved Mac also opens over a VPN such as Tailscale. Connect once at home with the new Geppetto Helper, and
  Geppetto remembers the Mac's other addresses.
- Without the helper, you can type a VPN address for a Mac yourself.
- The list shows whether a Mac is on your network, over Tailscale or over another VPN. It also shows what kind of Mac
  it is.

### Set up with less typing

<img src="https://static.sebastiano.dev/public/98535881-4435-4bf7-975a-ad29f1d7133c.png" alt="A card with a Pair button for Geppetto Helper" width="360">

- Pair with Geppetto Helper with one tap. The Mac shows a code, and Geppetto reads it from the picture. You can still
  type the six digits.
- Add a Mac by scanning a code with the camera. In Geppetto Helper on the Mac, choose Pair a Phone. On the phone, tap
  Add a Mac, then Scan a code.
- Geppetto puts the helper straight into the Mac's Applications folder. There is no zip file to open any more.

### Stay connected

<img src="https://static.sebastiano.dev/public/bb35a52d-5063-48c0-ab06-7f1f45e199df.png" alt="Geppetto says: The connection was lost. Reconnecting…" width="260">

- When the phone loses the network, Geppetto says so and reconnects by itself for up to two minutes.
- When the helper connects or disconnects, a small pill at the top of the screen tells you.
- The session's controls have a Helper button. The helper's settings were hidden in the Shortcuts sheet before.

### Get help when something goes wrong

<img src="https://static.sebastiano.dev/public/c2027284-c349-42b1-b9b8-7774c8eb5fde.png" alt="The Report a problem screen, with buttons to send the report by email or share it" width="260">

- Report a problem is new, in Settings and on the screen that shows when a session fails. It makes a file that you can
  read first, and then send by email or share. Nothing is sent by itself.
- The report hides the names and addresses that Geppetto knows. It never holds passwords, typed text or the clipboard.
- Geppetto Helper has a settings window, with its version, the paired phones and its permissions.

### Fixed

- Geppetto finds the helper sooner, and more reliably on a Mac with a network filter such as Little Snitch.
- The code field no longer turns red after the helper has paired.
- Geppetto no longer says that it is resizing the display when the picture stops for another reason.
- The phone's keyboard no longer closes and opens again when you move to another field.
- "Open at login" in Geppetto Helper now says when macOS has switched it off, and opens the right settings page.
- When the Mac cannot start sound and picture, the message says what to check.

### Update from 0.2.0

Install the new APK over the old one. At your next session, Geppetto offers to update the helper on the Mac.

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
