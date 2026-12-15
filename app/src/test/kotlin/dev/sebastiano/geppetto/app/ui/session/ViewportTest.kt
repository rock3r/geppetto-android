// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportTest {
    /** A portrait phone showing a portrait Mac display that fills it exactly. */
    private fun phone() = Viewport().apply {
        container = Size(1000f, 2000f)
        content = Size(1000f, 2000f)
    }

    @Test
    fun `the keyboard does not shrink the picture`() {
        val viewport = phone()
        viewport.obscuredBottom = 800f
        assertEquals(Size(1000f, 2000f), viewport.bounds.size)
        assertEquals(1f, viewport.zoom)
    }

    @Test
    fun `a field under the keyboard is panned into the visible area`() {
        val viewport = phone()
        viewport.obscuredBottom = 800f
        val field = Rect(100f, 1700f, 900f, 1760f)
        viewport.reveal(field, margin = 50f)
        val shown = Rect(viewport.fromContent(field.topLeft), viewport.fromContent(field.bottomRight))
        assertEquals(1200f - 50f, shown.bottom, 0.5f)
        assertEquals(0f, viewport.bounds.left, 0.5f)
    }

    @Test
    fun `the picture never pans past its own bottom edge`() {
        val viewport = phone()
        viewport.obscuredBottom = 800f
        viewport.reveal(Rect(0f, 1990f, 10f, 2000f), margin = 500f)
        assertEquals(1200f - 2000f, viewport.bounds.top, 0.5f)
    }

    @Test
    fun `closing the keyboard brings the whole picture back`() {
        val viewport = phone()
        viewport.obscuredBottom = 800f
        viewport.reveal(Offset(500f, 1900f), margin = 50f)
        viewport.obscuredBottom = 0f
        assertEquals(0f, viewport.bounds.top, 0.5f)
    }

    @Test
    fun `a small picture is centred in the area above the keyboard`() {
        val viewport = Viewport().apply {
            container = Size(1000f, 2000f)
            content = Size(1600f, 1000f)
            obscuredBottom = 800f
        }
        // Fitted to the width: 1000 x 625, centred in the 1200 pixels left above the keyboard.
        assertEquals((1200f - 625f) / 2f, viewport.bounds.top, 0.5f)
    }

    @Test
    fun `a field too tall to fit shows its top`() {
        val viewport = phone()
        viewport.obscuredBottom = 800f
        viewport.reveal(Rect(0f, 800f, 1000f, 1900f), margin = 50f)
        assertEquals(50f, viewport.fromContent(Offset(0f, 800f)).y, 0.5f)
    }

    @Test
    fun `a field stays in sight above a keyboard that leaves little room`() {
        val viewport = phone()
        viewport.obscuredBottom = 1800f
        val field = Rect(100f, 1000f, 900f, 1040f)
        viewport.reveal(field, margin = 160f)
        val top = viewport.fromContent(field.topLeft).y
        val bottom = viewport.fromContent(field.bottomRight).y
        assertTrue("field at $top..$bottom", top >= 0f && bottom <= 200f)
    }
}
