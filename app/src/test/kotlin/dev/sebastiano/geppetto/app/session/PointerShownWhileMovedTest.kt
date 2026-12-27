// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import dev.sebastiano.geppetto.ard.core.CursorImage
import dev.sebastiano.geppetto.ard.core.CursorState
import dev.sebastiano.geppetto.ard.core.PixelPoint
import dev.sebastiano.geppetto.ard.core.PixelSize
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** With Jump Desktop on the same Mac, the Mac says for long stretches that its pointer is hidden. */
@OptIn(ExperimentalCoroutinesApi::class)
class PointerShownWhileMovedTest {
    private val hidden = CursorState(position = PixelPoint(10.0, 10.0), isVisible = false)
    private val mac = MutableStateFlow(hidden)

    /** Puts the pointer where it is told, as the engine does. */
    private val inner = object : RemoteSession by UnavailableSession() {
        override val cursor = mac
        override fun movePointer(x: Int, y: Int) = place(x, y)
        override fun pressPointer(button: PointerButton, x: Int, y: Int) = place(x, y)
        override fun releasePointer(button: PointerButton, x: Int, y: Int) = place(x, y)
        private fun place(x: Int, y: Int) = mac.update { it.copy(position = PixelPoint(x.toDouble(), y.toDouble())) }
    }

    private fun TestScope.isShown(session: RemoteSession): Boolean {
        runCurrent()
        return session.cursor.value.isVisible
    }

    @Test
    fun aHiddenPointerShowsWhileThePhoneMovesItAndForTwoSecondsAfter() = runTest {
        val session = PointerShownWhileMoved(inner, backgroundScope)
        assertFalse(isShown(session))
        session.movePointer(20, 30)
        assertTrue(isShown(session))
        assertEquals(PixelPoint(20.0, 30.0), session.cursor.value.position)
        advanceTimeBy(1_500)
        session.movePointer(21, 30)
        advanceTimeBy(1_500)
        assertTrue("the second move starts the time again", isShown(session))
        advanceTimeBy(1_000)
        assertFalse(isShown(session))
    }

    @Test
    fun aMoveAtTheMacDoesNotShowAHiddenPointer() = runTest {
        val session = PointerShownWhileMoved(inner, backgroundScope)
        session.movePointer(20, 30)
        advanceTimeBy(3_000)
        mac.update { it.copy(position = PixelPoint(50.0, 50.0), remoteMoves = 1uL) }
        assertFalse(isShown(session))
        assertEquals(PixelPoint(50.0, 50.0), session.cursor.value.position)
    }

    @Test
    fun aHiddenPointerStaysWhileAButtonIsHeld() = runTest {
        val session = PointerShownWhileMoved(inner, backgroundScope)
        session.pressPointer(PointerButton.Primary, 20, 30)
        advanceTimeBy(10_000)
        assertTrue(isShown(session))
        session.releasePointer(PointerButton.Primary, 20, 30)
        advanceTimeBy(1_500)
        assertTrue(isShown(session))
        advanceTimeBy(1_000)
        assertFalse(isShown(session))
    }

    /** The app goes to the background during a drag: every button is let go at once. */
    @Test
    fun aButtonLetGoWithAllOthersNoLongerKeepsThePointer() = runTest {
        val session = PointerShownWhileMoved(inner, backgroundScope)
        session.pressPointer(PointerButton.Primary, 20, 30)
        session.releaseAll()
        advanceTimeBy(1_500)
        assertTrue(isShown(session))
        advanceTimeBy(1_000)
        assertFalse(isShown(session))
        session.releaseAll()
        assertFalse("letting go is not a move", isShown(session))
    }

    /** Each reconnect makes a new session. The old one must not stay in memory for its pointer. */
    @Test
    fun aClosedSessionNoLongerFollowsThePointer() = runTest {
        val session = PointerShownWhileMoved(inner, backgroundScope)
        runCurrent()
        session.close()
        runCurrent()
        assertEquals(0, mac.subscriptionCount.value)
    }

    @Test
    fun aPointerTheMacShowsStaysAfterTheTwoSeconds() = runTest {
        val session = PointerShownWhileMoved(inner, backgroundScope)
        session.movePointer(20, 30)
        mac.update { it.copy(isVisible = true) }
        advanceTimeBy(3_000)
        assertTrue(isShown(session))
    }

    /** An app can hide the pointer by giving it an empty shape. Without a shape, the default arrow is drawn. */
    @Test
    fun anEmptyShapeIsNotUsedForAHiddenPointer() = runTest {
        val session = PointerShownWhileMoved(inner, backgroundScope)
        val arrow = image(1uL, alpha = 255)
        mac.update { it.copy(image = arrow) }
        session.movePointer(20, 30)
        runCurrent()
        assertEquals(arrow, session.cursor.value.image)
        mac.update { it.copy(image = image(2uL, alpha = 0)) }
        runCurrent()
        assertEquals(null, session.cursor.value.image)
    }

    private fun image(id: ULong, alpha: Int) = CursorImage(id, PixelSize(1, 1), byteArrayOf(0, 0, 0, alpha.toByte()), PixelPoint(0.0, 0.0))
}
