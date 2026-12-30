# Geppetto user guide

Geppetto shows your Mac on your Android phone and lets you control it. This guide takes you from the
first setup to daily use. It describes version 0.5.0.

![A Mac's desktop on a phone held sideways, with Geppetto's controls open](https://static.sebastiano.dev/public/30687881-9ab8-4399-9061-102be0b909d2.png)

The app in these pictures is real. The Macs and the desktop are made up.

- [What you need](#what-you-need)
- [Set up the Mac](#set-up-the-mac)
- [Connect for the first time](#connect-for-the-first-time)
- [Control the Mac](#control-the-mac)
- [Type on the Mac](#type-on-the-mac)
- [Move files, text and pictures](#move-files-text-and-pictures)
- [Add Geppetto Helper](#add-geppetto-helper)
- [Connect when you are away](#connect-when-you-are-away)
- [Change the settings](#change-the-settings)
- [Solve a problem](#solve-a-problem)

## What you need

| | You need |
|---|---|
| Phone | Android 12 or later, with a hardware HEVC video decoder |
| Mac | Apple silicon (M1 or later) and macOS 14 Sonoma or later |
| Network | Both on the same network, or connected through a VPN such as Tailscale |

Geppetto uses the High Performance mode of the Mac's own Screen Sharing.
[Apple lists the same requirements for the Mac](https://support.apple.com/guide/remote-desktop/use-high-performance-screen-sharing-apdf8e09f5a9/mac).
So far, Geppetto was tested only with macOS 27, on a MacBook Pro and a Mac Studio, and with two Pixel phones.

Download the APK from the [releases page](https://github.com/rock3r/geppetto-android/releases) and open it
on the phone. Android can ask you to allow the app that opened the file to install apps.

## Set up the Mac

You do this once for each Mac.

1. On the Mac, open **System Settings › General › Sharing**.
2. Turn on **Screen Sharing**.
3. Click the (i) button next to it, and make sure that your account is allowed to connect.

## Connect for the first time

<img src="https://static.sebastiano.dev/public/cc739f34-4404-40bd-ad90-ce9e1e0155c0.png" alt="The Mac list, with a saved Mac on this network and a new Mac mini to add" width="300">

1. Open Geppetto. New Macs on your network are under **Also on this network**.
2. Tap your Mac. If it is not there, tap **Add a Mac** and type its host name or IP address.
3. Sign in with the user name and password of your account on the Mac.

Geppetto can remember the password. It stays on the phone, encrypted, and is never backed up.

**The Mac's own screen goes dark during a session.** macOS does this in High Performance mode. The screen
comes back when you disconnect.

If another person is signed in at the Mac, Geppetto asks before it goes on. You can open a session of your own.
The other person stays signed in and does not see your screen.

## Control the Mac

Tap the small handle at the top of the screen to open the controls. Tap the Mac's screen to close them. You can
drag the handle to the side if it covers something.

<img src="https://static.sebastiano.dev/public/fb06faf7-2cd6-4390-b487-9f10294cd0fe.png" alt="The session's controls, open over a Mac's desktop" width="300">

| Button | What it does |
|---|---|
| Keyboard | Opens or closes the phone's keyboard |
| Shortcuts | Lists Mac shortcuts such as Mission Control and Spotlight. Tap one to use it. |
| Files | Sends files to the Mac and gets files from it |
| Helper | Shows Geppetto Helper: its state, pairing and updates |
| Direct or Trackpad | Shows how touch works now. Tap it to change to the other way. |
| Fit | Zooms out again. You see it only after you zoom in. |
| Screenshot | Saves the Mac's screen in Pictures/Geppetto on the phone |
| Record | Records the Mac's screen, without sound, in Movies/Geppetto on the phone |
| Disconnect | Ends the session |

### Choose how touch works

In **direct** mode, you touch the thing you want to click. In **trackpad** mode, the phone works like a Mac
trackpad: your finger moves the pointer from where it is.

| To do this | Direct mode | Trackpad mode |
|---|---|---|
| Click | Tap | Tap |
| Double-click | Tap twice | Tap twice |
| Right-click | Tap with two fingers | Tap with two fingers |
| Drag | Press and move one finger | Tap, then press and move |
| Scroll | Move two fingers | Move two fingers |
| Zoom the picture | Pinch | Pinch |
| Open Mission Control | Use Shortcuts | Swipe up with three fingers |
| Change desktop | Use Shortcuts | Swipe left or right with three fingers |

In trackpad mode, if you cannot see the pointer because it is on another display, the first tap only brings it back.

### Click something small

Use precise mode for window edges, small buttons and text.

1. Hold one finger still until the phone vibrates. A magnifier opens.
2. Move the finger. The pointer moves at half its speed.
3. Keep that finger down and tap with another finger to click. Tap with two other fingers for a right-click.

To drag, hold the second finger down and move the first one. When you lift the first finger, the pointer
stays where it is and nothing is clicked.

### Use Mac shortcuts

<img src="https://static.sebastiano.dev/public/c3ba9379-0dc8-425f-9a11-54679384d4c3.png" alt="The Mac shortcuts sheet, with actions such as Mission Control and Spotlight and their keys" width="300">

Tap **Edit** to hide an action or to give it other keys. Geppetto keeps your changes for that Mac.

## Type on the Mac

Tap **Keyboard** in the controls. A row above the keyboard adds the keys that a phone does not have, such as
Esc, Tab, Command, Option, Control and the arrows.

- To use Command-C, tap ⌘ and then C. One tap holds ⌘ for the next key only.
- To keep a key such as ⌘ held, tap it twice. Tap it again to let it go.
- To type in a terminal without Geppetto Helper, first turn off **Autocorrect and suggestions** in Settings. With
  the helper, Geppetto does this by itself in terminals and password fields.
- To dictate with Gboard, you need Geppetto Helper. Select a text field on the Mac first. In terminals and password
  fields, and when Geppetto does not know which field is active, Gboard keeps its microphone off.
  It is also off when you turn off **Autocorrect and suggestions** in Settings.

| In a text field, the microphone works | In a password field, it stays off |
|---|---|
| <img src="https://static.sebastiano.dev/public/2c5c22a6-f555-4811-a4f2-42a05056472a.png" alt="A form on a web page on the Mac. Its message field is selected, the phone's keyboard is open and its microphone is on" width="300"> | <img src="https://static.sebastiano.dev/public/568be33d-ef05-48c7-96e2-22b550bc1c89.png" alt="A sign-in page on the Mac. Its password field is selected and the keyboard's microphone is crossed out" width="300"> |

A keyboard and a mouse that are connected to the phone work too. Every key goes to the Mac. To use Geppetto's own
controls from that keyboard, press Control-Shift-Escape. Then use Tab and Enter, and press Escape to go back to the Mac.

## Use a screen reader

TalkBack reads all of Geppetto's own screens and controls. It cannot read the Mac's screen, because the phone gets that
as video.

In a session, select the Mac's screen with TalkBack. Double-tap to click where the Mac's pointer is. TalkBack's actions
menu can also right-click and open the session controls.

To hear what is on the Mac's screen, use **VoiceOver** on the Mac. Its speech plays on the phone, even when the Mac's own
sound is muted. With a hardware keyboard connected to the phone, VoiceOver's shortcuts work as they do on the Mac. For
example, Control-Option-Right Arrow moves to the next item. They also work while TalkBack is on.

Turn VoiceOver on in the Mac's **System Settings > Accessibility > VoiceOver**. You can also press Command-F5, if that
shortcut is on in the Mac's keyboard settings.

## Move files, text and pictures

**Copy and paste** works in both directions. Copy on one device and paste on the other. Geppetto never sends
text that Android marks as a password.

To **send files to the Mac**, tap **Files**, then **Choose files to send**. They go to Downloads on the Mac, unless
you type another folder. In other Android apps, you can also share a file and choose **Send to Mac**.

To **get files from the Mac**:

1. In Finder on the Mac, select the files and press Command-C.
2. Tap **Files** in Geppetto's controls.
3. Tap **Get** next to the file. Geppetto saves it in Download/Geppetto on the phone.

## Add Geppetto Helper

Geppetto works without the helper. This small, free Mac app adds things that Screen Sharing cannot do:

- The phone's keyboard opens by itself when you click a text field on the Mac. This includes web pages in Chrome and
  Firefox. There, the first time after you connect can take a few seconds.
- You can [dictate](#type-on-the-mac) in text fields on the Mac.
- The Shortcuts sheet shows the shortcuts and desktops that your Mac really has.
- Geppetto learns the addresses to use when you are away from home.

### Install it from the phone

1. Connect to the Mac. Geppetto offers to add the helper. If it does not, tap **Helper** in the controls, then **Add
   the helper to this Mac**.

   <img src="https://static.sebastiano.dev/public/6a930fd2-b21b-4e02-bc6f-55aa62a6aa9b.png" alt="A card that asks: Add Geppetto Helper to Mac Studio?" width="360">

2. Tap **Add**. Geppetto copies the helper to the Mac's Applications folder.
3. In the session, open Applications on the Mac and open **Geppetto Helper**. macOS asks whether you want to open an
   app from the internet. Choose Open.
4. When Geppetto offers to pair, tap **Pair**. The Mac shows a code, and Geppetto reads it from the picture. You can
   also type the six digits.

   <img src="https://static.sebastiano.dev/public/98535881-4435-4bf7-975a-ad29f1d7133c.png" alt="A card with a Pair button for Geppetto Helper" width="360">

5. If the helper asks for Accessibility access, follow the steps in its window. It needs this only to see when you click a
   text field. It does not read your text.

A small pill at the top of the screen tells you when the helper connects. Later, Geppetto offers updates for the
helper in the same way.

<img src="https://static.sebastiano.dev/public/c9141a46-465f-4cab-8662-e8a41f50a7c3.png" alt="A pill at the top of the screen that says: Helper, Connected" width="360">

### If several people use the Mac

Each person needs Geppetto Helper open in their own account on the Mac. Geppetto uses only the helper of the person
that you signed in as. If it finds only the helper of another person, it tells you. Open Geppetto Helper in your
account, then tap **Try again**.

<img src="https://static.sebastiano.dev/public/0453fe33-7ba6-462d-9d71-e8a5704d896a.png" alt="Geppetto says: The helper on Mac Studio runs for another user of the Mac" width="360">

### Add a Mac with the camera

If the Mac already has the helper, you can add the Mac without typing its address.

1. On the Mac, open the Geppetto Helper menu in the menu bar and choose **Pair a Phone…**.
2. On the phone, tap **Add a Mac**, then **Scan a code**.
3. Point the camera at the code. Geppetto adds the Mac and pairs with the helper.

<img src="https://static.sebastiano.dev/public/2ba67bc9-9885-4757-9440-7724091cfa94.png" alt="The Add a Mac sheet, with the button Scan a code" width="300">

## Connect when you are away

You need a VPN, such as Tailscale, on both the phone and the Mac. Connect the VPN before you open the Mac in
Geppetto.

- **With Geppetto Helper:** connect once at home while the helper is paired. After that, the same Mac in the list also
  opens over the VPN.
- **Without the helper:** open the menu (⋮) of the Mac, choose **Edit**, and type the Mac's address in the VPN into
  **VPN address**. If you use Tailscale, Geppetto can [fill this in for you](#list-your-macs-from-tailscale).

The list shows how Geppetto reaches each Mac.

<img src="https://static.sebastiano.dev/public/3751caea-35c4-4163-be02-1df0668d1d9e.png" alt="The Mac list, with one Mac over Tailscale and one over another VPN" width="300">

If your VPN or firewall blocks ports, allow these for the Mac:

| For | Ports |
|---|---|
| Screen Sharing | TCP 5900, and UDP 5900 to 5902 |
| Geppetto Helper | TCP 43788 to 43791 |

Never open these ports to the internet. Use a VPN.

### List your Macs from Tailscale

Geppetto can list the Macs on your tailnet, so that you do not type their addresses. You do not need this for Macs that
are paired with Geppetto Helper.

Geppetto needs a key from Tailscale that can read the list of your devices. You make it once. You must be an owner, an
admin or an IT admin of the tailnet. If you are not, ask an admin for a key, or type the addresses.

1. On a computer, open [Tailscale's admin console](https://login.tailscale.com/admin) and go to **Trust credentials**.
2. Choose **Credential**, then **OAuth**.
3. Select only **Read** for **Devices › Core**. Then choose **Generate credential**.
4. Copy the client secret. It starts with `tskey-client-`. Tailscale shows it only once.
5. On the phone, open Geppetto's **Settings**, tap **Add a key** under **Tailscale**, and paste the secret.

   <img src="https://static.sebastiano.dev/public/dd6c0e35-cb7b-4eba-863d-1f434be22780.png" alt="The sheet Add a Tailscale key, with a field for the client secret" width="300">

The Mac list now has the section **On your tailnet**. It shows the Macs that you have not added yet, and which of them are
online. Tap a Mac to add it. If you saved the same Mac before with its address at home, Geppetto adds the Tailscale address
to it.

<img src="https://static.sebastiano.dev/public/f6dccdfe-c96a-43a4-8e34-f15f3f4edcb0.png" alt="The Mac list, with the section On your tailnet and three Macs in it" width="300">

To connect, Tailscale must be on, on the phone and on the Mac.

This key cannot change anything in your tailnet, and it cannot open a Mac. Geppetto keeps it encrypted on the phone, and
sends it only to Tailscale. It does not accept Tailscale's API access tokens, because those can do everything that
you can do.

To stop, tap **Forget** in Geppetto's settings. Also revoke the credential in Tailscale's admin console.

### When the connection is lost

Geppetto reconnects by itself for up to two minutes while it is on the screen. This can take half a minute, because macOS
can refuse new connections for some seconds after it loses one.

If you change to another app, the session stays open for three minutes.

## Change the settings

Tap the gear in the Mac list.

| Setting | What it does |
|---|---|
| Mac display | **Match this phone** gives the Mac a display in the phone's shape. **Fixed size** always uses the size that you choose. |
| Play the Mac's sound | Plays the Mac's sound on the phone |
| Autocorrect and suggestions | Lets the phone's keyboard correct words that you type on the Mac. Dictation needs this too. |
| Share the clipboard | Lets you copy on one device and paste on the other |
| Confirm before using a saved password | Asks for your fingerprint, face or screen lock each time. A change of this setting deletes saved passwords from the phone. |
| Geppetto Helper | Lists the paired Macs, and lets you forget one. Also remove the phone in the settings of Geppetto Helper on the Mac. |
| Tailscale | Keeps the key that [lists the Macs on your tailnet](#list-your-macs-from-tailscale) |

## Solve a problem

| What you see | What to try |
|---|---|
| The Mac is not in the list | Make sure that Screen Sharing is on, and that both devices are on the same network. Or add the Mac by its address. |
| "… does not answer" | Make sure that the Mac is awake. Away from home, make sure that the VPN is connected on both devices. |
| "The Mac did not accept that user name and password" | Use the name and password of an account on the Mac, not your Apple Account. Make sure that the account is allowed under Screen Sharing. |
| "Another device is using this Mac's High Performance session" | Disconnect the other device. A Mac allows only one High Performance session at a time. |
| "This Mac does not offer High Performance mode" | Geppetto cannot use this Mac. It needs Apple silicon (M1 or later) and macOS 14 or later. |
| "This phone could not decode the Mac's picture" | [Send a report](#send-a-report), so that we can fix it. Restart the phone and try again. |
| "No picture arrived from the Mac" | Close other remote desktop apps that show this Mac, such as Jump Desktop. Then try again. |
| "Tailscale no longer accepts your key" | Someone revoked the credential in Tailscale. [Make a new one](#list-your-macs-from-tailscale) and add it in Settings. |
| "Your Tailscale key can't read the list of devices" | Make a new credential, and select **Read** for **Devices › Core**. |
| Clicks do nothing | Close other remote desktop apps that are connected to the Mac. |
| The picture is less sharp, or has black bars, while Jump Desktop is connected | Jump Desktop changes the size of Geppetto's display on the Mac. Disconnect Jump Desktop, then connect Geppetto again. |
| The Mac's Dock is missing | Jump Desktop was connected to the Mac before Geppetto. Disconnect both, then connect Geppetto first. |
| The picture is slow or not sharp | Move closer to the Wi-Fi access point. Or choose **Fixed size** in Settings and turn **Retina** off. |
| Geppetto does not find the helper | Open Geppetto Helper on the Mac. Then tap **Helper** in the controls and **Pair with the helper**. |
| "The helper on … runs for another user of the Mac" | [Open Geppetto Helper in your own account](#if-several-people-use-the-mac) on the Mac. |
| The keyboard does not open in a web page | Wait a few seconds and click the field again. Update Geppetto Helper to 0.5.0 or later. We tested only Chrome and Firefox. |
| Connecting is slow, and the Mac has a network filter such as Little Snitch | The filter can hold back the first messages for some seconds. Try again with the filter off to see if it is the cause. |

### Send a report

If the problem stays, send a report. It helps to find the cause.

1. Open **Settings › Report a problem** soon after the problem.
2. Open **What is in it** to read what the report holds.
3. Tap **Send by email** or **Share**.

<img src="https://static.sebastiano.dev/public/c2027284-c349-42b1-b9b8-7774c8eb5fde.png" alt="The Report a problem screen, with buttons to send the report by email or share it" width="300">

If Geppetto Helper is paired, the report also has details of the Mac: its model and macOS version, its displays, which
known remote desktop apps run on it, and what macOS wrote about Screen Sharing in the last 20 minutes.

Nothing leaves the phone until you send it. Geppetto replaces the names and addresses that it knows with labels
such as "Mac 1". It never logs passwords, typed text or the clipboard. Android and macOS add lines of their own, so
look through the report before you share it in public. You can also
[open an issue on GitHub](https://github.com/rock3r/geppetto-android/issues).
