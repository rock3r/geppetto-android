// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputType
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
) {
    AndroidView(
        factory = { context -> RemoteImeView(context).also { controller.view = it } },
        update = { view ->
            view.keyboard = keyboard
            view.onHardwareKey = onHardwareKey
            controller.view = view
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

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // No suggestions and no autocorrection: each key the user presses goes to the Mac as it is.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
            EditorInfo.IME_ACTION_NONE
        return Connection()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        onHardwareKey?.invoke(event) == true || super.dispatchKeyEvent(event)

    private inner class Connection : BaseInputConnection(this, false) {
        /** Text the keyboard is still composing, already typed on the Mac. */
        private var composing = ""

        override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
            replaceComposing(text.toString())
            composing = ""
            return true
        }

        override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
            replaceComposing(text.toString())
            composing = text.toString()
            return true
        }

        override fun finishComposingText(): Boolean {
            composing = ""
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            val keyboard = keyboard ?: return true
            keyboard.backspace(beforeLength)
            keyboard.forwardDelete(afterLength)
            return true
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            // Keys the phone's keyboard sends as key events: Delete, Enter, arrows on some keyboards.
            if (event.action != KeyEvent.ACTION_DOWN) return true
            val keysym = HardwareKeys.keysym(event) ?: return true
            keyboard?.tap(keysym)
            return true
        }

        override fun performEditorAction(actionCode: Int): Boolean {
            keyboard?.tap(KeyboardInput.RETURN)
            return true
        }

        /** Changes what was composed so far into [text], with as few keys as possible. */
        private fun replaceComposing(text: String) {
            val keyboard = keyboard ?: return
            val shared = composing.commonPrefixWith(text).length
            keyboard.backspace(composing.codePointCount(shared, composing.length))
            keyboard.type(text.substring(shared))
        }
    }
}

private fun View.inputMethodManager(): InputMethodManager =
    context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
