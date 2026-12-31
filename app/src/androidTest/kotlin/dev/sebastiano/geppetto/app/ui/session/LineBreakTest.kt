// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.UnavailableSession
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Return sends the message in most chat boxes, so only the keyboard's Enter key may press it. */
@RunWith(AndroidJUnit4::class)
class LineBreakTest {
    private val sent = mutableListOf<String>()
    private val mac = object : RemoteSession by UnavailableSession() {
        override fun type(text: String) {
            sent += text.replace("\n", "Return")
        }

        override fun key(keysym: Int, down: Boolean, isRepeat: Boolean) {
            val name = when (keysym) {
                KeyboardInput.RETURN -> "Return"
                KeyboardInput.Modifier.Shift.keysym -> "Shift"
                else -> keysym.toString(16)
            }
            sent += if (down) "+$name" else "-$name"
        }
    }

    private fun connection(): InputConnection {
        val view = RemoteImeView(InstrumentationRegistry.getInstrumentation().targetContext)
        view.keyboard = KeyboardInput { mac }
        return view.onCreateInputConnection(EditorInfo())
    }

    @Test
    @UiThreadTest
    fun dictatedParagraphsStayOneMessage() {
        connection().commitText("One.\n\nTwo.", 1)
        assertEquals(listOf("One.") + SHIFT_RETURN + SHIFT_RETURN + "Two.", sent)
    }

    @Test
    @UiThreadTest
    fun paragraphsThatArriveWhileDictatingStayOneMessage() {
        val connection = connection()
        connection.setComposingText("One.", 1)
        connection.setComposingText("One.\n", 1)
        connection.commitText("One.\n\nTwo.", 1)
        assertEquals(listOf("One.") + SHIFT_RETURN + SHIFT_RETURN + "Two.", sent)
    }

    @Test
    @UiThreadTest
    fun anEmptyLineByItselfIsNotTheEnterKey() {
        connection().commitText("\n\n", 1)
        assertEquals(SHIFT_RETURN + SHIFT_RETURN, sent)
    }

    @Test
    @UiThreadTest
    fun theEnterKeyIsReturn() {
        val connection = connection()
        connection.commitText("Hi", 1)
        connection.commitText("\n", 1)
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        assertEquals(listOf("Hi", "Return", "+Return", "-Return"), sent)
    }

    private companion object {
        val SHIFT_RETURN = listOf("+Shift", "+Return", "-Return", "-Shift")
    }
}
