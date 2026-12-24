// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.ui.geometry.Offset
import dev.sebastiano.geppetto.app.session.PointerButton
import dev.sebastiano.geppetto.app.ui.session.PreciseTaps.Pointer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreciseTapsTest {
    private val sent = mutableListOf<String>()
    private val taps = PreciseTaps(
        slop = 20f, holdMillis = 400, doubleTapMillis = 300,
        press = { sent += "press $it" }, release = { sent += "release $it" },
    )
    private val click = listOf("press ${PointerButton.Primary}", "release ${PointerButton.Primary}")
    private val secondaryClick = listOf("press ${PointerButton.Secondary}", "release ${PointerButton.Secondary}")

    private fun at(time: Long, others: Int, x: Float = 0f) = taps.update(others, Offset(x, 0f), time)

    @Test
    fun quickTapsClickWithoutMovingThePointer() {
        assertEquals(Pointer.Follows, at(0, others = 0))
        for (start in listOf(100L, 300L, 500L)) {
            assertEquals(Pointer.Stays, at(start, others = 1, x = 3f))
            assertEquals(Pointer.Stays, at(start + 60, others = 0, x = 6f))
            assertEquals("a finger is never quite still", Pointer.Stays, at(start + 100, others = 0, x = 9f))
        }
        assertEquals(click + click + click, sent)
        assertEquals("no more taps: no jump", Pointer.StartsAgain, at(900, others = 0, x = 10f))
        assertEquals(Pointer.Follows, at(910, others = 0, x = 12f))
    }

    @Test
    fun movingOnAfterATapDoesNotWait() {
        at(100, others = 1)
        at(150, others = 0)
        assertEquals(Pointer.StartsAgain, at(200, others = 0, x = 21f))
        assertEquals(Pointer.Follows, at(210, others = 0, x = 25f))
    }

    @Test
    fun twoMoreFingersAreASecondaryClick() {
        // They never land or lift at quite the same time.
        at(100, others = 1)
        at(120, others = 2)
        assertNull(taps.holdsAt)
        at(180, others = 1)
        at(200, others = 0)
        assertEquals(secondaryClick, sent)
    }

    @Test
    fun aFingerThatStaysDownDrags() {
        at(100, others = 1)
        assertEquals(Pointer.StartsAgain, at(150, others = 1, x = 21f))
        assertEquals(Pointer.Follows, at(200, others = 1, x = 60f))
        assertEquals(click.take(1), sent)
        at(300, others = 0, x = 60f)
        assertEquals(click, sent)
    }

    @Test
    fun aStillFingerHoldsTheButtonAndLiftingTheFirstReleasesIt() {
        at(100, others = 1)
        assertEquals(500L, taps.holdsAt)
        at(500, others = 1)
        assertNull(taps.holdsAt)
        assertEquals(click.take(1), sent)
        taps.end()
        taps.end()
        assertEquals(click, sent)
    }
}
