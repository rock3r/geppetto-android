// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import dev.sebastiano.geppetto.app.session.RemoteSession

/**
 * Sends a hardware keyboard's keys to the Mac as X11 keysyms. Command is the Meta key on Android
 * keyboards; Option is Alt. A printable key is sent as the character it types with Shift and Caps
 * Lock, as the RFB protocol asks, so Shift+2 sends "@". The Mac finds that character on its own
 * layout. Control, Option and Command are left for the Mac to apply.
 */
object HardwareKeys {
    private val pressed = PressedKeys()

    /**
     * Whether this key opens Geppetto's own controls, for people who cannot touch the screen: Control+Shift+Escape.
     * Every other key goes to the Mac, so there has to be one that does not.
     */
    fun opensControls(event: AndroidKeyEvent): Boolean =
        event.action == AndroidKeyEvent.ACTION_DOWN && event.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE &&
            event.isCtrlPressed && event.isShiftPressed && !event.isAltPressed && !event.isMetaPressed

    /**
     * Whether the Mac's cursor or text may have changed, so that the phone's keyboard has to start again. That drops the
     * letters that are still on their way through it. So Shift alone, or letting a key go, must not count: people press
     * Shift, and the next letter, before the last one is through.
     *
     * Command, Control and Option do count: a letter that arrives late would become a shortcut.
     */
    fun movesCursor(event: AndroidKeyEvent): Boolean =
        event.action == AndroidKeyEvent.ACTION_DOWN && event.keyCode !in CAPITALS

    /** Whether the phone's keyboard must not see this key first: it types nothing, or it is part of a shortcut. */
    fun skipsPhoneKeyboard(event: AndroidKeyEvent): Boolean =
        event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || (event.keyCode in SPECIAL && event.keyCode !in TYPING)

    fun send(session: RemoteSession, event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        val down = when (event.type) {
            KeyEventType.KeyDown -> true
            KeyEventType.KeyUp -> false
            else -> return false
        }
        // Android repeats a key only while it is really held, at the speed the user chose. A timer here could not tell a
        // held key from one whose release comes late because the phone is busy.
        val isRepeat = native.repeatCount > 0
        val keysym = pressed.keysym(native.keyCode, down, isRepeat) { keysym(native) } ?: return false
        session.key(keysym, down, isRepeat = down && isRepeat)
        return true
    }

    fun keysym(event: AndroidKeyEvent): Int? {
        SPECIAL[event.keyCode]?.let { return it }
        val character = event.getUnicodeChar(event.metaState and (AndroidKeyEvent.META_SHIFT_MASK or AndroidKeyEvent.META_CAPS_LOCK_ON))
        if (character <= 0) return null
        return if (character in 0x20..0x7e || character in 0xa0..0xff) character else 0x0100_0000 or character
    }

    private val CAPITALS = setOf(AndroidKeyEvent.KEYCODE_SHIFT_LEFT, AndroidKeyEvent.KEYCODE_SHIFT_RIGHT, AndroidKeyEvent.KEYCODE_CAPS_LOCK)

    /** Keys that the phone's keyboard needs to see, to know which word is being typed. */
    private val TYPING = setOf(AndroidKeyEvent.KEYCODE_SPACE, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER, AndroidKeyEvent.KEYCODE_DEL)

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

/**
 * The keysym each held key was pressed with. A key is let go with the keysym it was pressed with,
 * even if Shift was let go in between: otherwise the Mac would keep the first one held. Android's
 * repeats of a held key keep that keysym too. A new press works it out again, so a key whose
 * release never came (the session ended first) can't send a stale one.
 */
internal class PressedKeys {
    private val keysyms = mutableMapOf<Int, Int>()

    fun keysym(keyCode: Int, down: Boolean, repeat: Boolean = false, compute: () -> Int?): Int? =
        when {
            !down -> keysyms.remove(keyCode) ?: compute()
            repeat -> keysyms[keyCode] ?: compute()?.also { keysyms[keyCode] = it }
            else -> compute()?.also { keysyms[keyCode] = it } ?: run {
                keysyms.remove(keyCode)
                null
            }
        }
}
