// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import dev.sebastiano.geppetto.app.session.RemoteSession

/**
 * Sends a hardware keyboard's keys to the Mac as X11 keysyms. Command is the Meta key on Android
 * keyboards; Option is Alt. Printable keys are sent as the character they produce without modifiers,
 * so the Mac applies its own keyboard layout and modifiers.
 */
object HardwareKeys {
    fun send(session: RemoteSession, event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        val down = when (event.type) {
            KeyEventType.KeyDown -> true
            KeyEventType.KeyUp -> false
            else -> return false
        }
        // Repeats come from the viewer, as the Mac expects (upstream: 225 ms, then every 30 ms). The
        // session ignores a press of a key already down, so Android's own repeats change nothing.
        val keysym = keysym(native) ?: return false
        session.key(keysym, down)
        return true
    }

    fun keysym(event: AndroidKeyEvent): Int? {
        SPECIAL[event.keyCode]?.let { return it }
        val character = event.getUnicodeChar(0)
        if (character <= 0) return null
        return if (character in 0x20..0x7e || character in 0xa0..0xff) character else 0x0100_0000 or character
    }

    private val SPECIAL = mapOf(
        AndroidKeyEvent.KEYCODE_ENTER to 0xff0d,
        AndroidKeyEvent.KEYCODE_NUMPAD_ENTER to 0xff8d,
        AndroidKeyEvent.KEYCODE_DEL to 0xff08,
        AndroidKeyEvent.KEYCODE_FORWARD_DEL to 0xffff,
        AndroidKeyEvent.KEYCODE_TAB to 0xff09,
        AndroidKeyEvent.KEYCODE_ESCAPE to 0xff1b,
        AndroidKeyEvent.KEYCODE_DPAD_LEFT to 0xff51,
        AndroidKeyEvent.KEYCODE_DPAD_UP to 0xff52,
        AndroidKeyEvent.KEYCODE_DPAD_RIGHT to 0xff53,
        AndroidKeyEvent.KEYCODE_DPAD_DOWN to 0xff54,
        AndroidKeyEvent.KEYCODE_MOVE_HOME to 0xff50,
        AndroidKeyEvent.KEYCODE_MOVE_END to 0xff57,
        AndroidKeyEvent.KEYCODE_PAGE_UP to 0xff55,
        AndroidKeyEvent.KEYCODE_PAGE_DOWN to 0xff56,
        AndroidKeyEvent.KEYCODE_SHIFT_LEFT to 0xffe1,
        AndroidKeyEvent.KEYCODE_SHIFT_RIGHT to 0xffe2,
        AndroidKeyEvent.KEYCODE_CTRL_LEFT to 0xffe3,
        AndroidKeyEvent.KEYCODE_CTRL_RIGHT to 0xffe4,
        AndroidKeyEvent.KEYCODE_CAPS_LOCK to 0xffe5,
        // A Mac's server reads Meta as Option and Super as Command (X11Keysym.ModifierStyle.mac).
        AndroidKeyEvent.KEYCODE_META_LEFT to 0xffeb,
        AndroidKeyEvent.KEYCODE_META_RIGHT to 0xffec,
        AndroidKeyEvent.KEYCODE_ALT_LEFT to 0xffe7,
        AndroidKeyEvent.KEYCODE_ALT_RIGHT to 0xffe8,
        AndroidKeyEvent.KEYCODE_SPACE to 0x20,
        AndroidKeyEvent.KEYCODE_F1 to 0xffbe,
        AndroidKeyEvent.KEYCODE_F2 to 0xffbf,
        AndroidKeyEvent.KEYCODE_F3 to 0xffc0,
        AndroidKeyEvent.KEYCODE_F4 to 0xffc1,
        AndroidKeyEvent.KEYCODE_F5 to 0xffc2,
        AndroidKeyEvent.KEYCODE_F6 to 0xffc3,
        AndroidKeyEvent.KEYCODE_F7 to 0xffc4,
        AndroidKeyEvent.KEYCODE_F8 to 0xffc5,
        AndroidKeyEvent.KEYCODE_F9 to 0xffc6,
        AndroidKeyEvent.KEYCODE_F10 to 0xffc7,
        AndroidKeyEvent.KEYCODE_F11 to 0xffc8,
        AndroidKeyEvent.KEYCODE_F12 to 0xffc9,
    )
}
