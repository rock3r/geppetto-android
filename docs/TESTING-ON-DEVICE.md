# Testing on a phone

These notes are for checking Geppetto on a real phone against a real Mac.

## Always end the session

A High Performance session blacks out the Mac's own screen. End every test by stopping the
app, then check on the Mac that the session is gone:

```bash
adb shell am force-stop dev.sebastiano.geppetto.debug
```

```bash
lsof -nP -i @<phone IP> | grep avconferenced
```

The session runs over UDP ports 5900 and 5901, in the `avconferenced` process. A check for TCP
connections on port 5900 does not see it.

## Gestures with several fingers

`adb shell input` makes only one finger. The `gesture-tool` module injects a swipe with several
fingers through Android's `UiAutomation`. Its test package instruments only itself, so the app
under test keeps running.

Install it once:

```bash
atc exec gradle tasks :gesture-tool:assembleDebug :gesture-tool:assembleDebugAndroidTest --brief
```

```bash
adb install -r gesture-tool/build/outputs/apk/debug/gesture-tool-debug.apk
```

```bash
adb install -r gesture-tool/build/outputs/apk/androidTest/debug/gesture-tool-debug-androidTest.apk
```

Then swipe. `x` and `y` are where the first finger starts, in screen pixels. The other fingers
start 160 pixels to its right. `dx` and `dy` are how far all fingers move.

```bash
adb shell am instrument -w -e fingers 3 -e dx -400 -e dy 0 -e x 500 -e y 1200 dev.sebastiano.geppetto.gesture.test/androidx.test.runner.AndroidJUnitRunner
```

Writing to `/dev/input` with `sendevent` does not work on a phone with SELinux enforcing.

## Clipboard

The phone fetches the Mac's clipboard only when the Mac announces a change during the session.
Copy on the Mac after the session starts, not before.

Android has no shell command that copies a picture. The gesture tool can: it copies a 320 × 200
PNG (orange, with a blue square in the top-left corner) while Geppetto is on screen. Without
`-e hold`, the tool stays alive for 5 seconds so Geppetto can read the picture. `-e hold 0`
ends it at once, which checks that Geppetto survives the copying app's end:

```bash
adb shell am instrument -w -e copy picture -e class dev.sebastiano.geppetto.gesture.CopyPicture dev.sebastiano.geppetto.gesture.test/androidx.test.runner.AndroidJUnitRunner
```

`-e copy html` copies rich text instead. To see what the phone's clipboard holds, the tool
borrows the shell's right to read it in the background:

```bash
adb shell am instrument -w -e read clipboard -e class dev.sebastiano.geppetto.gesture.ReadClipboard dev.sebastiano.geppetto.gesture.test/androidx.test.runner.AndroidJUnitRunner
```

On the Mac, `osascript -e "clipboard info"` lists what the clipboard holds. It needs no
Automation permission. Empty the Mac's clipboard after the test with `pbcopy < /dev/null`.

## Sharing to Geppetto

`am start` cannot share a file with Geppetto, because Geppetto has no right to read it. The
gesture tool shares its test picture with the read permission granted:

```bash
adb shell am instrument -w -e share picture -e class dev.sebastiano.geppetto.gesture.SharePicture dev.sebastiano.geppetto.gesture.test/androidx.test.runner.AndroidJUnitRunner
```

## Typing

Keys typed on the phone go to whatever app is in front on the Mac, and other programs on the Mac
may change that app at any time. Before each burst of typing, check which app is in front, and
stop if it is not the one you meant. Over SSH, `lsappinfo` cannot see the logged-in user's apps,
but the WindowServer log can:

```bash
log show --last 30m --style compact --predicate 'process == "WindowServer" AND eventMessage CONTAINS "frontmostProcess:"' | grep -o 'frontmostProcess: [^ ]* ([^)]*)' | tail -1
```

`adb shell input text` sends keys the way a hardware keyboard does, not the way the phone's
keyboard does. Outside a session, Android keeps Meta shortcuts for itself: Meta+S takes a
screenshot, and Meta+A opens Circle to Search. During a session on Android 17 or later, Geppetto
takes them first, so `input keycombination KEYCODE_META_LEFT KEYCODE_S` sends Command-S to the
Mac. On an older phone, don't send Meta combinations.

## External screen

Android's simulated secondary display (`overlay_display_devices`) draws its window over the top
of the phone screen, so it covers the session controls. Test the external screen with a real
display.
