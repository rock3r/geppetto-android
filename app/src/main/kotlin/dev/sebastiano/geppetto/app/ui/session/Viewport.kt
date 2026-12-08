// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

/**
 * Where the Mac's picture sits on the phone's screen: zoomed out, it fits the screen; zoomed in,
 * the user pans around it. [zoom] is relative to the fitted size (1 = fits).
 */
@Stable
class Viewport(private val maxZoom: Float = 4f) {
    /** The area the picture is shown in, in pixels. */
    var container by mutableStateOf(Size.Zero)

    /** The Mac's picture, in pixels. */
    var content by mutableStateOf(Size(16f, 10f))

    var zoom by mutableFloatStateOf(1f)
        private set

    /** The picture's top-left corner when it is larger than the container; see [bounds]. */
    private var origin by mutableStateOf(Offset.Zero)

    val isZoomed: Boolean get() = zoom > 1.01f

    /** Where the picture is drawn now, in container pixels. */
    val bounds: Rect
        get() {
            val fitted = fitted()
            val width = fitted.width * zoom
            val height = fitted.height * zoom
            return Rect(Offset(axis(origin.x, width, container.width), axis(origin.y, height, container.height)), Size(width, height))
        }

    /** Zooms by [factor] around [centroid] and moves the picture by [pan], as a pinch does. */
    fun transform(centroid: Offset, pan: Offset, factor: Float) {
        val before = bounds
        val newZoom = (zoom * factor).coerceIn(1f, maxZoom)
        val scale = newZoom / zoom
        zoom = newZoom
        // Keep the point under the fingers under the fingers, then follow them.
        origin = centroid + pan - (centroid - before.topLeft) * scale
        origin = bounds.topLeft
    }

    fun fit() {
        zoom = 1f
        origin = Offset.Zero
    }

    /** The point on the Mac's picture, in its own pixels, under [position] on the screen. */
    fun toContent(position: Offset): Offset {
        val shown = bounds
        if (shown.width <= 0f || shown.height <= 0f) return Offset.Zero
        return Offset(
            (position.x - shown.left) / shown.width * content.width,
            (position.y - shown.top) / shown.height * content.height,
        )
    }

    private fun fitted(): Size {
        if (container.width <= 0f || container.height <= 0f || content.width <= 0f || content.height <= 0f) return Size.Zero
        val scale = minOf(container.width / content.width, container.height / content.height)
        return Size(content.width * scale, content.height * scale)
    }

    /** Centres a picture smaller than the container; keeps a larger one covering it. */
    private fun axis(start: Float, length: Float, available: Float): Float =
        if (length <= available) (available - length) / 2f else start.coerceIn(available - length, 0f)
}
