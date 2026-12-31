// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.annotation.SuppressLint
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.text.SpannableStringBuilder
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Opens and closes the phone's keyboard for the session. The keyboard has no text field to type
 * into: what it types goes straight to the Mac.
 */
@Stable
class ImeController {
    internal var view: RemoteImeView? = null

    fun show() {
        val view = view ?: return
        view.requestFocus()
        view.inputMethodManager().showSoftInput(view, 0)
    }

    fun hide() {
        val view = view ?: return
        view.inputMethodManager().hideSoftInputFromWindow(view.windowToken, 0)
    }
}

@Composable
fun rememberImeController(): ImeController = remember { ImeController() }

/**
 * The view the phone's keyboard types into. It also holds the window's focus during a session, so
 * a hardware keyboard's keys reach [onHardwareKey] whether the phone's keyboard is open or not.
 */
@Composable
fun ImeBridge(
    controller: ImeController,
    keyboard: KeyboardInput,
    onHardwareKey: (KeyEvent) -> Boolean,
    modifier: Modifier = Modifier,
    /** False while the session screen has a text field of its own, which needs the focus instead. */
    holdFocus: Boolean = true,
    typingStyle: TypingStyle = TypingStyle.PRIVATE,
) {
    AndroidView(
        factory = { context -> RemoteImeView(context).also { controller.view = it } },
        update = { view ->
            view.keyboard = keyboard
            keyboard.onCursorMoved = view::forgetText
            view.typingStyle = typingStyle
            view.onHardwareKey = onHardwareKey
            controller.view = view
            // Not focusable meanwhile, or Tab would come back here from the controls.
            view.isFocusable = holdFocus
            view.isFocusableInTouchMode = holdFocus
            if (holdFocus && !view.hasFocus()) view.requestFocus()
        },
        onRelease = { if (controller.view === it) controller.view = null },
        modifier = modifier,
    )
}

@SuppressLint("ViewConstructor")
internal class RemoteImeView(context: Context) : View(context) {
    var keyboard: KeyboardInput? = null
    var onHardwareKey: ((KeyEvent) -> Boolean)? = null

    var typingStyle = TypingStyle.PRIVATE
        set(value) {
            if (field == value) return
            field = value
            // In the middle of a change from the keyboard, the rest of that change must still reach the Mac.
            if (connections.any { it.isBatching }) restartAfterBatch = true else restartInput()
        }

    /** Android can ask for a connection more than once, and then use any of them. */
    private val connections = mutableListOf<Connection>()

    /** [typingStyle] changed in the middle of a change from the keyboard. */
    private var restartAfterBatch = false

    init {
        // It has nothing to show or say. A screen reader would stop at it without a name.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // The visible password type is the one way to make every keyboard send plain keys.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or if (typingStyle == TypingStyle.PLAIN_KEYS) {
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        } else {
            InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        }
        // The keyboard may learn only from a field that is known not to be a password. Gboard takes no dictation without it.
        val privacy = if (typingStyle == TypingStyle.NORMAL) 0 else EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            privacy or
            EditorInfo.IME_ACTION_NONE
        outAttrs.initialSelStart = 0
        outAttrs.initialSelEnd = 0
        return Connection().also { connections += it }
    }

    /** The keys that [dispatchKeyEventPreIme] took, until they are let go. */
    private val takenKeys = mutableSetOf<Int>()

    /** The keys that the phone's keyboard passed on when they went down, until they are let go. */
    private val passedKeys = mutableSetOf<Int>()

    /**
     * The phone's keyboard gets a hardware keyboard's keys first, and some keep shortcuts for themselves: Gboard on
     * Android 17 does. So those keys go to the Mac before it sees them. Plain typing still goes through it.
     */
    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        val take = when (event.action) {
            KeyEvent.ACTION_DOWN -> HardwareKeys.skipsPhoneKeyboard(event)
            // A key goes up the way it went down, also when Control was let go first. Or the Mac keeps it held.
            else -> event.keyCode in takenKeys
        }
        if (take && onHardwareKey?.invoke(event) == true) {
            if (event.action == KeyEvent.ACTION_DOWN) takenKeys += event.keyCode else takenKeys -= event.keyCode
            return true
        }
        // Gboard can keep the release of a key that it passed on: Backspace on Android 16. The Mac would hold it for ever.
        // If the release comes through as well, the session ignores it.
        if (event.action == KeyEvent.ACTION_UP && passedKeys.remove(event.keyCode)) onHardwareKey?.invoke(event)
        return super.dispatchKeyEventPreIme(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (onHardwareKey?.invoke(event) != true) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) passedKeys += event.keyCode
        return true
    }

    /** Starts with no text again: what is before the Mac's cursor is not known any more. */
    fun forgetText() {
        if (connections.any { !it.isEmpty }) restartInput()
    }

    private fun restartInput() {
        restartAfterBatch = false
        connections.forEach { it.stop() }
        connections.clear()
        inputMethodManager().restartInput(this)
    }

    /**
     * A text field that exists only for the phone's keyboard, so that it has words to correct. Each
     * change to it goes to the Mac as keys. The cursor is always at its end.
     */
    private inner class Connection : BaseInputConnection(this, true) {
        private val content = SpannableStringBuilder().also { Selection.setSelection(it, 0) }
        private val typed = TypedText(type = ::type, backspace = { keyboard?.backspace(it) })
        private var batches = 0

        /** The keyboard's last change was a line break and nothing else: some keyboards send their Enter key so. */
        private var enterKey = false
        private var stopped = false

        val isEmpty: Boolean get() = content.isEmpty()
        val isBatching: Boolean get() = batches > 0 && !stopped

        fun stop() {
            stopped = true
        }

        override fun closeConnection() {
            super.closeConnection()
            stop()
            connections -= this
        }

        override fun getEditable(): Editable = content

        override fun beginBatchEdit(): Boolean {
            batches++
            return true
        }

        override fun endBatchEdit(): Boolean {
            if (batches > 0) batches--
            sync()
            if (batches == 0 && restartAfterBatch) restartInput()
            return batches > 0
        }

        override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
            enterKey = text.toString() == "\n"
            return super.commitText(text, newCursorPosition).also { sync() }
        }

        override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
            enterKey = false
            return super.setComposingText(text, newCursorPosition).also { sync() }
        }

        private fun type(text: String) {
            keyboard?.type(text, enterKey = enterKey && text == "\n")
        }

        override fun setSelection(start: Int, end: Int): Boolean = super.setSelection(start, end).also { sync() }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            // The Mac may have more text around the cursor than was typed here.
            val moreBefore = beforeLength - Selection.getSelectionStart(content)
            val moreAfter = afterLength - (content.length - Selection.getSelectionEnd(content))
            super.deleteSurroundingText(beforeLength, afterLength)
            sync()
            if (stopped) return true
            if (moreBefore > 0) keyboard?.backspace(moreBefore)
            if (moreAfter > 0) keyboard?.forwardDelete(moreAfter)
            return true
        }

        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
            val start = Selection.getSelectionStart(content)
            val end = Selection.getSelectionEnd(content)
            val knownBefore = Character.codePointCount(content, 0, start)
            val knownAfter = Character.codePointCount(content, end, content.length)
            val before = start - Character.offsetByCodePoints(content, start, -minOf(beforeLength, knownBefore))
            val after = Character.offsetByCodePoints(content, end, minOf(afterLength, knownAfter)) - end
            return deleteSurroundingText(
                before + (beforeLength - knownBefore).coerceAtLeast(0),
                after + (afterLength - knownAfter).coerceAtLeast(0),
            )
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            // Keys the phone's keyboard sends as key events: Delete, Enter, arrows on some keyboards.
            if (event.action != KeyEvent.ACTION_DOWN || stopped) return true
            if (event.keyCode == KeyEvent.KEYCODE_DEL) {
                deleteBeforeCursor()
                return true
            }
            val keysym = HardwareKeys.keysym(event) ?: return true
            keyboard?.tap(keysym)
            return true
        }

        override fun performEditorAction(actionCode: Int): Boolean {
            if (!stopped) keyboard?.tap(KeyboardInput.RETURN)
            return true
        }

        private fun deleteBeforeCursor() {
            val start = Selection.getSelectionStart(content)
            val end = Selection.getSelectionEnd(content)
            when {
                start != end -> content.delete(minOf(start, end), maxOf(start, end))
                start > 0 -> content.delete(TypedText.previousCharacter(content.toString(), start), start)
                else -> {
                    keyboard?.backspace()
                    return
                }
            }
            sync()
        }

        /** Brings the Mac up to date, then tells the keyboard where the cursor is. */
        private fun sync() {
            if (stopped || batches > 0) return
            val text = content.toString()
            if (!typed.change(text)) {
                restartInput()
                return
            }
            // Typing with a modifier latched ends this text.
            if (stopped) return
            // The keyboard moved its cursor: do the same on the Mac, and correct nothing from there on.
            val cursor = Selection.getSelectionEnd(content)
            if (cursor in 0 until content.length) {
                keyboard?.moveCursor(-TypedText.characters(text.substring(cursor)))
                restartInput()
                return
            }
            val composingStart = getComposingSpanStart(content)
            if (content.length > MAX_TEXT && composingStart < 0) {
                restartInput()
                return
            }
            inputMethodManager().updateSelection(
                this@RemoteImeView,
                Selection.getSelectionStart(content),
                Selection.getSelectionEnd(content),
                composingStart,
                getComposingSpanEnd(content),
            )
        }
    }

    private companion object {
        /** Autocorrect looks at the last few words only. */
        const val MAX_TEXT = 2000
    }
}

private fun View.inputMethodManager(): InputMethodManager =
    context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
