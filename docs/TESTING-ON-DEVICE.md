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

## External screen

Android's simulated secondary display (`overlay_display_devices`) draws its window over the top
of the phone screen, so it covers the session controls. Test the external screen with a real
display.
