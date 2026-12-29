// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.helper.HelperFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypedTextTest {
    private var mac = ""
    private val keys = mutableListOf<String>()
    private val typed = TypedText(
        type = {
            keys += "type $it"
            mac += it
        },
        backspace = { count ->
            keys += "backspace $count"
            repeat(count) { mac = mac.substring(0, TypedText.previousCharacter(mac, mac.length)) }
        },
    )

    @Test
    fun `plain typing sends only the new letters`() {
        for (text in listOf("h", "he", "hel")) typed.change(text)
        assertEquals(listOf("type h", "type e", "type l"), keys)
    }

    @Test
    fun `a correction replaces only what changed`() {
        mac = "Dear Ada, "
        typed.change("teh")
        keys.clear()
        typed.change("the ")
        assertEquals("Dear Ada, the ", mac)
        assertEquals(listOf("backspace 2", "type he "), keys)
    }

    @Test
    fun `a correction can be taken back after the space`() {
        typed.change("see teh")
        typed.change("see the ")
        assertTrue(typed.change("see teh"))
        assertEquals("see teh", mac)
    }

    @Test
    fun `several words can be corrected in one step`() {
        typed.change("i see")
        assertTrue(typed.change("I see "))
        assertEquals("I see ", mac)
    }

    @Test
    fun `words further back stay, and what was just typed still arrives`() {
        typed.change("i saw it over teh")
        keys.clear()
        assertFalse(typed.change("I saw it over the "))
        assertEquals("i saw it over the ", mac)
        assertEquals(listOf("backspace 2", "type he "), keys)
    }

    @Test
    fun `a rewrite with fewer words does not touch the words further back`() {
        typed.change("one two three four five")
        assertFalse(typed.change("only"))
        assertEquals("one two ", mac)
    }

    @Test
    fun `the user can delete as far as they like`() {
        typed.change("one two three")
        assertTrue(typed.change("on"))
        assertEquals("on", mac)
    }

    @Test
    fun `an emoji is one press of Backspace`() {
        typed.change("ok \uD83D\uDC4D")
        keys.clear()
        typed.change("ok ")
        assertEquals(listOf("backspace 1"), keys)
    }

    @Test
    fun `emoji that share their first half are replaced whole`() {
        typed.change("\uD83D\uDC4D")
        typed.change("\uD83D\uDC4E")
        assertEquals("\uD83D\uDC4E", mac)
        assertEquals("type \uD83D\uDC4E", keys.last())
    }

    @Test
    fun `nothing is sent when nothing changed`() {
        typed.change("hi")
        keys.clear()
        typed.change("hi")
        assertTrue(keys.isEmpty())
    }

    private fun focus(app: String, textInput: Boolean = true, secure: Boolean = false) =
        HelperFocus(textInput = textInput, secure = secure, role = null, subrole = null, frame = null, app = app)

    @Test
    fun `passwords and terminals get plain keys`() {
        assertEquals(TypingStyle.PLAIN_KEYS, typingStyle(true, focus("com.apple.Safari", secure = true), isSessionUsers = true))
        assertEquals(TypingStyle.PLAIN_KEYS, typingStyle(true, focus("com.apple.Terminal"), isSessionUsers = true))
        assertEquals(TypingStyle.PLAIN_KEYS, typingStyle(false, focus("com.apple.TextEdit"), isSessionUsers = true))
        assertEquals(TypingStyle.PLAIN_KEYS, typingStyle(false, null, isSessionUsers = true))
    }

    @Test
    fun `the keyboard learns only from a field that is known not to be a password`() {
        assertEquals(TypingStyle.NORMAL, typingStyle(true, focus("com.apple.TextEdit"), isSessionUsers = true))
        assertEquals(TypingStyle.PRIVATE, typingStyle(true, focus("com.apple.finder", textInput = false), isSessionUsers = true))
        assertEquals(TypingStyle.PRIVATE, typingStyle(true, null, isSessionUsers = true))
        assertEquals(TypingStyle.PRIVATE, typingStyle(true, focus("com.apple.TextEdit"), isSessionUsers = false))
    }
}
