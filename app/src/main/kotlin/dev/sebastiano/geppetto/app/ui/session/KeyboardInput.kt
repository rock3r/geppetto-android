// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import dev.sebastiano.geppetto.app.R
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
    enum class Modifier(val keysym: Int, @field:StringRes val description: Int) {
        Control(0xffe3, R.string.key_control),
        // A Mac's server reads Meta as Option and Super as Command (X11Keysym.ModifierStyle.mac).
        Option(0xffe7, R.string.key_option),
        Command(0xffeb, R.string.key_command),
        Shift(0xffe1, R.string.key_shift),
    }

    enum class Latch { Off, Once, Locked }

    private val latches = mutableStateMapOf<Modifier, Latch>()

    fun latch(modifier: Modifier): Latch = latches[modifier] ?: Latch.Off

    /** Off, then once, then locked, then off again. */
    fun toggle(modifier: Modifier) {
        // The next letter is a shortcut, not part of the word before it.
        cursorMoved()
        latches[modifier] = when (latch(modifier)) {
            Latch.Off -> Latch.Once
            Latch.Once -> Latch.Locked
            Latch.Locked -> Latch.Off
        }
    }

    /** Called when the text before the Mac's cursor may no longer be what the phone's keyboard typed. */
    var onCursorMoved: (() -> Unit)? = null

    /** A click, a shortcut or another key went to the Mac: autocorrect must not reach back past it. */
    fun cursorMoved() {
        onCursorMoved?.invoke()
    }

    private val anyLatched: Boolean get() = latches.values.any { it != Latch.Off }

    /** Presses and releases one keysym, with the latched modifiers. */
    fun tap(keysym: Int) {
        press(keysym)
        cursorMoved()
    }

    private fun press(keysym: Int) {
        val target = session()
        val held = Modifier.entries.filter { latch(it) != Latch.Off }
        for (modifier in held) target.key(modifier.keysym, true)
        target.key(keysym, true)
        target.key(keysym, false)
        for (modifier in held.asReversed()) target.key(modifier.keysym, false)
        for (modifier in held) if (latch(modifier) == Latch.Once) latches[modifier] = Latch.Off
    }

    /**
     * Types text from the on-screen keyboard. With a modifier latched, each character is a key press.
     *
     * A line break inside dictated or pasted text goes as Shift-Return: in a chat box, Return alone would send
     * the message half-way. With [enterKey], the text is the keyboard's Enter key, and goes as Return.
     */
    fun type(text: String, enterKey: Boolean = false) {
        if (text.isEmpty()) return
        if (!anyLatched) {
            if (enterKey) session().type(text) else typeLines(text)
            return
        }
        // The Mac ignores Shift on a lowercase letter: with Shift latched, the capital goes instead.
        val shifted = latch(Modifier.Shift) != Latch.Off
        text.codePoints().forEach { codePoint ->
            keysymFor(if (shifted) Character.toUpperCase(codePoint) else codePoint)?.let(::tap)
        }
    }

    private fun typeLines(text: String) {
        val target = session()
        text.split(LINE_BREAK).forEachIndexed { index, line ->
            if (index > 0) {
                target.key(Modifier.Shift.keysym, true)
                target.key(RETURN, true)
                target.key(RETURN, false)
                target.key(Modifier.Shift.keysym, false)
            }
            if (line.isNotEmpty()) target.type(line)
        }
    }

    /** Deletes before the cursor. With a modifier latched it can delete a word or a line instead of a character. */
    fun backspace(count: Int = 1) = edit(BACKSPACE, count)

    fun forwardDelete(count: Int = 1) = edit(DELETE, count)

    /** Moves the cursor by [characters], to the left if negative. */
    fun moveCursor(characters: Int) = edit(if (characters < 0) LEFT else RIGHT, kotlin.math.abs(characters))

    /** Keys that change the text in a way the caller keeps track of. */
    private fun edit(keysym: Int, count: Int) = repeat(count) { if (anyLatched) tap(keysym) else press(keysym) }

    companion object {
        private val LINE_BREAK = Regex("\\r\\n|\\r|\\n")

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
