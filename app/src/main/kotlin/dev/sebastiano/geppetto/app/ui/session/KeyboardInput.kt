// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import dev.sebastiano.geppetto.app.session.RemoteSession

/**
 * Keys from the on-screen keyboard and the extra-keys row, with the row's sticky modifiers.
 *
 * A modifier is latched by a tap on the row: once, it applies to the next key only; locked (a
 * second tap), it applies until it is tapped again. A latched modifier is pressed on the Mac just
 * before a key and let go just after it, so nothing stays held if the app goes away.
 */
@Stable
class KeyboardInput(private val session: () -> RemoteSession) {
    enum class Modifier(val keysym: Int, val label: String, val description: String) {
        Control(0xffe3, "⌃", "Control"),
        // A Mac's server reads Meta as Option and Super as Command (X11Keysym.ModifierStyle.mac).
        Option(0xffe7, "⌥", "Option"),
        Command(0xffeb, "⌘", "Command"),
        Shift(0xffe1, "⇧", "Shift"),
    }

    enum class Latch { Off, Once, Locked }

    private val latches = mutableStateMapOf<Modifier, Latch>()

    fun latch(modifier: Modifier): Latch = latches[modifier] ?: Latch.Off

    /** Off, then once, then locked, then off again. */
    fun toggle(modifier: Modifier) {
        latches[modifier] = when (latch(modifier)) {
            Latch.Off -> Latch.Once
            Latch.Once -> Latch.Locked
            Latch.Locked -> Latch.Off
        }
    }

    private val anyLatched: Boolean get() = latches.values.any { it != Latch.Off }

    /** Presses and releases one keysym, with the latched modifiers. */
    fun tap(keysym: Int) {
        val target = session()
        val held = Modifier.entries.filter { latch(it) != Latch.Off }
        for (modifier in held) target.key(modifier.keysym, true)
        target.key(keysym, true)
        target.key(keysym, false)
        for (modifier in held.asReversed()) target.key(modifier.keysym, false)
        for (modifier in held) if (latch(modifier) == Latch.Once) latches[modifier] = Latch.Off
    }

    /** Types text from the on-screen keyboard. With a modifier latched, each character is a key press. */
    fun type(text: String) {
        if (text.isEmpty()) return
        if (!anyLatched) {
            session().type(text)
            return
        }
        // The Mac ignores Shift on a lowercase letter: with Shift latched, the capital goes instead.
        val shifted = latch(Modifier.Shift) != Latch.Off
        text.codePoints().forEach { codePoint ->
            keysymFor(if (shifted) Character.toUpperCase(codePoint) else codePoint)?.let(::tap)
        }
    }

    fun backspace(count: Int = 1) = repeat(count) { tap(BACKSPACE) }

    fun forwardDelete(count: Int = 1) = repeat(count) { tap(DELETE) }

    companion object {
        const val BACKSPACE = 0xff08
        const val DELETE = 0xffff
        const val RETURN = 0xff0d
        const val TAB = 0xff09
        const val ESCAPE = 0xff1b
        const val LEFT = 0xff51
        const val UP = 0xff52
        const val RIGHT = 0xff53
        const val DOWN = 0xff54
        const val HOME = 0xff50
        const val END = 0xff57
        const val PAGE_UP = 0xff55
        const val PAGE_DOWN = 0xff56
        const val F1 = 0xffbe

        /** The keysym of one character, as [HardwareKeys] sends printable keys. */
        fun keysymFor(codePoint: Int): Int? = when (codePoint) {
            0x0a, 0x0d -> RETURN
            0x09 -> TAB
            in 0x20..0x7e, in 0xa0..0xff -> codePoint
            in 0x100..0x10ffff -> 0x0100_0000 or codePoint
            else -> null
        }
    }
}
