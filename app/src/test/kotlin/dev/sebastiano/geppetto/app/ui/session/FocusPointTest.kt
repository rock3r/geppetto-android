// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.ui.geometry.Offset
import dev.sebastiano.geppetto.app.helper.HelperDisplay
import dev.sebastiano.geppetto.app.helper.HelperRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FocusPointTest {
    private fun display(id: Long, frame: HelperRect, pixelWidth: Int, pixelHeight: Int) =
        HelperDisplay(id, "Display $id", null, frame, pixelWidth, pixelHeight, 2.0, false, id == 1L, true, 0, 0)

    private val main = display(1, HelperRect(0.0, 0.0, 1000.0, 500.0), 2000, 1000)
    private val second = display(2, HelperRect(1000.0, 0.0, 800.0, 600.0), 1600, 1200)

    @Test
    fun aFieldMapsIntoTheStreamedDisplaysPixels() {
        val field = HelperRect(1100.0, 100.0, 200.0, 40.0)
        assertEquals(Offset(400f, 240f), focusPointInStream(field, listOf(main, second), 1600, 1200))
    }

    @Test
    fun aFieldOnNoDisplayGivesNoPoint() {
        assertNull(focusPointInStream(HelperRect(-500.0, -500.0, 10.0, 10.0), listOf(main, second), 2000, 1000))
    }
}
