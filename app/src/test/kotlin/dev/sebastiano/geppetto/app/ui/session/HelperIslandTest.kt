// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.ui.geometry.Rect
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.helper.HelperStatus
import dev.sebastiano.geppetto.app.ui.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelperIslandTest {
    private val connected = HelperStatus.Connected("Coso", focusWatched = true)
    private val failed = HelperStatus.Failed(UiText(R.string.helper_disconnected))

    @Test
    fun onlyALinkThatStartsOrIsLostIsNews() {
        assertEquals(HelperNotice.Connected, helperNotice(HelperStatus.NotFound, connected))
        assertEquals(HelperNotice.Connected, helperNotice(failed, connected))
        assertEquals(HelperNotice.Disconnected, helperNotice(connected, failed))
        assertNull(helperNotice(connected, connected.copy(focusWatched = false)))
        assertNull(helperNotice(HelperStatus.NotFound, failed))
    }

    private fun shape(camera: Rect?, width: Float = 1000f) =
        islandShape(camera, width, side = 300f, minHeight = 90f, pad = 15f, dot = 40f, below = 200f)

    @Test
    fun theIslandGrowsAroundTheCamera() {
        val camera = Rect(450f, 40f, 550f, 140f)
        val shape = shape(camera)
        assertEquals(camera, shape.at(0f))
        assertEquals(Rect(150f, 25f, 850f, 155f), shape.at(1f))
        assertTrue(shape.at(1.05f).width > shape.full.width)
    }

    @Test
    fun withoutRoomBesideACameraItHangsBelowTheHandle() {
        val middle = Rect(200f - 20f, 200f, 800f + 20f, 290f)
        assertEquals(middle, shape(null).full)
        assertEquals(middle, shape(Rect(20f, 40f, 120f, 140f)).full)
    }
}
