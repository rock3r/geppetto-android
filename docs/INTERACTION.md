# Geppetto: session interaction spec

This spec says what every gesture, button and key does on the session screen. New features must
fit into it. If a feature needs a gesture or a button that is already taken, change this spec first.

Status: draft, 2026-12-14. Built so far: the control strip, the keyboard button and extra-keys row,
hardware mouse support, and the Shortcuts sheet (reading over SSH with a password, else the macOS
defaults), editing and hiding shortcuts, direct and trackpad mode, precise mode with its loupe,
and the drawn pointer, and three-finger swipes in trackpad mode.

## Principles

- The Mac's screen comes first. Controls are hidden until the user asks for them.
- Input goes out at once. No gesture waits for an animation.
- One gesture has one meaning in a given mode. A mode change is always visible on screen.
- Every action that a gesture does can also be done from a button. Gestures are a shortcut, not the
  only way.
- Mac shortcuts come from the Mac's own settings, not from a list built into Geppetto (see
  [Mac shortcuts](#mac-shortcuts)).

## Input sources

| Source | Today | Planned |
|---|---|---|
| Touch, direct mode | Built | Changed as below |
| Touch, trackpad mode | Built | No change |
| Hardware keyboard | Built. Command is Meta and Option is Alt. Shifted keys send the character they type. On Android 17 and later, a session takes Meta shortcuts such as Meta+S before Android does | No change |
| On-screen keyboard | Built, with a Keyboard button and an extra-keys row | No change |
| Hardware mouse | Built: hovering, both buttons and the wheel work | No change |

## Touch, direct mode

In direct mode the Mac's pointer jumps to the finger. This is the default mode.

| Gesture | Before 2026-12-14 | Now |
|---|---|---|
| Tap | Click | Click, at once |
| Two-finger tap | Nothing | Right-click |
| Press and hold, then lift | Right-click | Precise mode (below), no click |
| Press and hold, then move | Drag | Precise mode (below) |
| One finger moves | Moves the pointer, no button | Drags, with the button down |
| Two fingers move together | Scroll | Scroll |
| Two fingers pinch | Zoom the picture | Zoom the picture |

Right-click moved to the two-finger tap because press-and-hold became precise mode.

Drag is "press and move", as on any touchscreen. The first draft had "tap, then press and move",
but that cannot work without delaying every tap: the Mac would take the tap and the press that
follows for a double click, which selects words in text and zooms a window from its title bar.
Only trackpad mode accepts that delay, because a Mac trackpad has it too.

Tap twice for a double click. Two taps never land on exactly the same spot, and the Mac counts a
double click only when both clicks are close together. So a second tap within the double-tap time
and 40 dp clicks exactly where the first one did. A third tap does too, for a triple click.

The Mac's pointer is drawn on the phone in both modes. In High Performance mode the Mac leaves
the pointer out of the video (`isCursorCaptured=0` in its log), so before this the user could
not see it.

### Precise mode

Precise mode is for small targets: window edges, menu items, text selection.

- It starts when a finger is held still for the long-press time.
- The pointer then moves at half the speed of the finger.
- A loupe shows the area around the pointer, magnified, above the finger so the finger does not
  cover it. The loupe moves to the other side near a screen edge.
- Lifting the finger leaves the pointer where it is. Nothing is clicked.
- While the finger is down, other fingers click:

  | Other fingers | Action |
  |---|---|
  | One taps | Click. Quick taps make a double or triple click. |
  | Two tap together | Right-click |
  | One stays down | Holds the button. Moving the first finger drags. |

- The pointer stays still during these taps. A finger is never quite still, and without this a
  double click would become two single clicks. It follows again when the first finger moves on.
- A short vibration marks the start of precise mode.

## Touch, trackpad mode

In trackpad mode the phone's screen works like a Mac trackpad. The pointer moves by the finger's
movement and does not jump to the finger. A pointer is drawn locally so the user always sees it.

| Gesture | Action |
|---|---|
| One finger moves | Moves the pointer by the finger's movement, with acceleration |
| Tap | Click |
| Two-finger tap | Right-click |
| Tap while the pointer is not in the picture | Shows the pointer, without a click. This happens when the pointer is on another app's display. |
| Tap, then press and move | Drag. A tap's click waits for the double-tap time (about 300 ms) to see whether a drag follows, as tap-to-click does on a Mac trackpad. |
| Two fingers move together | Scroll |
| Two fingers pinch | Zoom the picture |
| Press and hold | Precise mode, the same as in direct mode |
| Three fingers swipe up | Mission Control |
| Three fingers swipe down | App windows |
| Three fingers swipe left or right | The desktop on the right or on the left, as on a Mac trackpad |

A three-finger swipe sends the action's key combination from the Shortcuts sheet, with the
user's edits. Hiding an action in the sheet does not turn off its swipe. One swipe sends one
action; the fingers must lift before the next. Built, and checked on a Pixel 7 Pro with a Mac
(2026-12-14): left and right change desktops, and up opens and closes Mission Control.

When the picture is zoomed in, it follows the pointer so the pointer stays on screen.

## Hardware mouse

- Hovering moves the pointer.
- The left, right and middle buttons are sent as they are.
- The wheel and a mouse's horizontal wheel scroll.
- Gestures from an Android touchpad (scroll and pinch) are treated as a Mac trackpad's.
- Optional: pointer capture, so the phone's own pointer is hidden and moves are relative. This
  matters on external screens and in desktop mode.

## Control strip

The controls are a small handle at the top edge of the screen. A tap on the handle opens the
strip. The strip closes when the user taps the Mac's screen. The handle can be dragged along the
edge so it does not cover what the user needs.

Each button has an icon and a name. When the screen is too narrow for one row, the buttons take more
rows, so that none of them is out of sight. The open strip holds, in this order:

| Button | Action | Phase |
|---|---|---|
| Keyboard | Opens or closes the on-screen keyboard | 1 |
| Shortcuts | Opens the Mac shortcuts sheet | 1 |
| Helper | Opens Geppetto Helper's sheet: its state, pairing, installing and updating | 1 |
| Files | Sends files to the Mac and gets files from it | Built, and checked with a Mac |
| Direct / Trackpad | Shows the current mode; a tap switches to the other one. Geppetto remembers the choice. | Built |
| Show on external screen / Show on phone | Moves the Mac's display to a second screen, and back. Shown only when one is connected | Built, not tried |
| Fit | Zooms out to fit the picture (shown only when zoomed in) | Built |
| Screenshot | Saves the Mac's screen to Pictures/Geppetto | Built |
| Record / Stop recording | Records the Mac's screen to Movies/Geppetto. A recording stops and is saved when another screen covers Geppetto (the home screen, the file picker, a screen lock), because the stream pauses then | Built |
| Disconnect | Ends the session | Built |

## On-screen keyboard

- The Keyboard button opens the phone's keyboard. Text goes to the Mac as it is typed.
- The keyboard corrects and suggests words. The Mac takes only keys, so a correction is sent as
  Backspace and the new letters. The Mac can change its text without telling the phone, so only the
  last three words typed can be corrected. A touch, a shortcut, an arrow, Return or a hardware key
  ends that. Password fields and terminals get plain keys, if the helper reports them. A switch in
  Settings turns corrections off. The keyboard is asked not to learn from what is typed, unless the
  helper reports a text field that is not for a password. Gboard takes dictation only when it may learn.
- Above the keyboard, a row adds the keys a phone keyboard lacks: Esc, Tab, ⌘, ⌥, ⌃, ⇧, the four
  arrows, and a key that opens the F-keys and Delete-forward.
- A modifier key is "sticky". One tap holds it for the next key only. Two taps lock it until it is
  tapped again. A locked modifier is drawn filled.
- The row stays while the keyboard is open, and it also works with a hardware keyboard attached.

With the [Mac helper](HELPER.md), the keyboard opens by itself when a text field on the Mac gets focus, and
closes again if Geppetto opened it. Without the helper, the user opens it with the button: we know of no message
in the High Performance protocol that says a text field has focus (not checked in depth).

## Mac shortcuts

The Shortcuts sheet lists actions, not key combinations: Mission Control, application windows,
show desktop, the desktop to the left or right, desktop 1 to 9, the application switcher,
Spotlight, the Launchpad or Apps view, and Lock Screen.

The key combination for each action comes from the Mac. A user can change or turn off any of these
in System Settings › Keyboard › Keyboard Shortcuts, so a built-in list would be wrong.

- Where the combinations live: the Mac stores them in the `com.apple.symbolichotkeys` preferences,
  under `AppleSymbolicHotKeys`. Each entry has an ID, an `enabled` flag, and the key code and
  modifiers. Checked on Coso on 2026-12-14: Mission Control (ID 32) is ⌃↑ and is on; Spotlight
  (ID 64) is **off** on that Mac. A built-in ⌘Space would have done nothing there.
- How Geppetto reads them: nothing in the ARD protocol, as far as is known, reads a Mac's
  settings. Geppetto tries these sources in order and uses the first one that works:
  1. The Mac helper, if it is installed and paired (see [HELPER.md](HELPER.md)).
  2. SSH (Remote Login) with the session's user name and password. Geppetto runs one fixed,
     read-only command. Built, with JSch (BSD licence). Measured on Coso on 2026-12-14: its SSH
     server accepts only public keys (`Auth fail for methods 'publickey'`), so this source does
     not work there. Geppetto will not hold its own SSH key; the helper replaces that idea.
  3. The user's own edits in Geppetto, per Mac. Built on 2026-12-14: the sheet's Edit button
     lists every action with a tick box to show or hide it. Tapping an action opens a dialog to
     pick its modifiers and its key (a typed character, or a named key such as an arrow or F1 to
     F20). "Use the Mac's" drops one edit; "Undo all my changes" drops them all. An action the
     Mac has turned off, or that has no default (Desktop 1 to 9, Apps), can get keys this way.
  4. The macOS defaults. The sheet then says the combinations may not match the Mac.
- The user can change or hide any action for a Mac. An edit applies on top of sources 2 and 4.
- An action that is turned off on the Mac is hidden.
- Geppetto reads the combinations again at the start of each session, so changes on the Mac show
  up without any action in Geppetto.

Switch apps (⌘⇥) and Lock Screen (⌃⌘Q) have no entry in `AppleSymbolicHotKeys`, so Geppetto always
sends their fixed macOS combinations. Neither is checked on a Mac yet.

## Later work

These do not change the gestures above. Each gets its own spec section when it starts.

1. **Seamless clipboard.** Built for text, on 2026-12-14, and checked on a Pixel with Coso in both
   directions. What the Mac copies arrives on the phone as soon as the Mac announces it. What the
   phone copies goes to the Mac when Geppetto has the window focus: Android lets only the focused
   app read the clipboard, so a copy made in another app goes over when the user comes back.
   Each phone copy goes over once: a later session does not send it again, and a clip that came
   from the Mac never goes back to it. Clips that Android marks as sensitive (password managers
   mark theirs) are never sent. A switch in Settings turns sharing off. The sensitive clips and
   the switch were checked on a Pixel with Coso (2026-12-15), and so was a 20 MB picture: it
   was left out, and its caption still went. Pictures and rich text were added later the same day: HTML
   goes both ways next to the plain text, and one picture goes as PNG or JPEG (other formats
   from the phone become PNG). A picture from the Mac is kept in Geppetto's cache and offered to
   other apps through a content URI. A picture too large for the Mac's limit (about 7 MB
   compressed) is left out, and the text still goes. Checked with a Mac (2026-12-14): a picture
   copied on the Mac arrives on the phone, and a picture copied on the phone arrives on the Mac
   (2026-12-15). Rich text goes both ways too (2026-12-15).
2. **Screenshots and screen recording.** Screenshots are built (2026-12-14): the strip's
   Screenshot button saves the Mac's screen as the phone last drew it, at the stream's full size,
   to Pictures/Geppetto. As on a Mac, the pointer is left out. Checked on a Pixel with Coso: a
   1440 × 2976 PNG. Recording is built too: the strip's Record button writes the Mac's HEVC stream into
   an MP4 file in Movies/Geppetto, without decoding and encoding it again. While it records, a red
   Stop button shows in the corner. The file starts at a keyframe (Geppetto asks the Mac for one)
   and ends when the session ends or the Mac's picture changes size. Pictures are timed by when
   they arrived, because the Mac does not announce its RTP clock rate and on Coso it is not 90 kHz.
   Checked on a Pixel with Coso: a 12.5-second HEVC Main file at 1440 × 2976 that ffmpeg decodes
   without errors. The pointer is not in the recording, and neither is sound.
3. **Displays and desktops.** What High Performance mode allows, read in upstream source: the Mac
   does not stream its own screens in this mode. It makes new virtual displays at the size the
   viewer asks for, one per video stream. So "which screen to show" means "where to show the
   Mac's virtual display, and at what size". Built on 2026-12-14:
   - **Foldables and resizing.** When the window changes shape (a fold, an unfold, a rotation,
     split screen), Geppetto asks the Mac for a display of the new shape. This was already in
     place for rotation; folding uses the same path.
   - **External screens.** When the phone has a second screen (a monitor by cable, or a wireless
     display), the strip shows "Show on external screen". The Mac's display then takes that
     screen's size: 2x (Retina) for a screen of 2560 pixels or more, 1x below that, so text on a
     1080p television is readable. Geppetto draws the Mac's pointer there too. The phone becomes
     a trackpad, and its keyboard still types. "Show on phone" brings it back. Unplugging the
     screen also brings it back. **Not tried yet**: the Pixel 7 Pro has no video output, so this
     needs another phone or Android's simulated secondary display (Developer options).
   - **Not built: two displays at once** (one on the phone, one on the external screen). The Mac
     supports it with a second video stream; Geppetto's session handles one stream today.
   - **Desktops (Spaces).** The Shortcuts sheet already has Mission Control, the desktop on the
     left and right, and desktops 1 to 9 (where the Mac has those shortcuts turned on). With the Mac
     helper paired, the sheet also lists the desktops and marks the current one; tapping one sends
     its shortcut. Adding or removing desktops is not possible (see HELPER.md).
4. **File transfer.** Built on 2026-12-14, with Screen Sharing's own file transfer (message `0x22`,
   ported from upstream `FileTransfer.swift` and `ARDFileTransfers.swift`). The strip's Files button
   opens a sheet with two parts:
   - **Send to the Mac.** The user picks one or more files on the phone. Each goes into a folder on
     the Mac, `~/Downloads` unless the user types another. The Mac makes a missing folder, and
     gives a taken name a number.
   - **Get from the Mac.** Screen Sharing cannot list the Mac's folders, so the user gives a full
     path, or copies files in Finder (Command-C) first: the sheet then lists the copied files.
     A file or a whole folder is saved to Download/Geppetto on the phone. Symbolic links and
     resource forks are left out. A path that starts with `~` is first sent as it is; if the Mac
     does not find it, Geppetto tries it inside `/Users/<user name>`.

   - **Share to Geppetto.** Another app can share files with Geppetto ("Send to Mac" in Android's
     share sheet). Until the user picks a Mac, a card at the top of the Mac list names what is
     waiting and offers "Don't send". They wait until a session shows the Mac; the Files sheet then
     opens and offers to send them, or not.

   One transfer runs at a time. It goes on with the sheet closed, and a small "Files" button at
   the top right shows how far it has got. Checked with unit tests against upstream's recorded
   messages from macOS 27, and tried against a Mac on macOS 27: sending, getting by path, and
   sharing from Android's Files app all worked.
5. **The Mac helper.** An optional companion app on the Mac. See [HELPER.md](HELPER.md). Built
   and wired on 2026-12-14: it pairs from its own sheet, which the Helper button opens, gives the Mac's shortcuts and
   desktops, and opens the phone's keyboard when a text field on the Mac gets focus. Checked on a
   Pixel 7 Pro with a Mac (2026-12-14): pairing, the shortcuts, the desktops and the keyboard
   opening all work.
