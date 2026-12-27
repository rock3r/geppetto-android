// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.ard.core.CursorImage
import dev.sebastiano.geppetto.ard.core.CursorState
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

/** The SurfaceView the Mac's picture is drawn in, for the loupe to copy from. */
@Stable
class PictureSurface {
    var view: SurfaceView? = null
}

/**
 * Draws the Mac's pointer over the picture. A Mac streaming in High Performance mode leaves the
 * pointer out of the video, so without this the user cannot see where it is.
 */
@Composable
fun PointerOverlay(cursor: CursorState, viewport: Viewport, modifier: Modifier = Modifier, isPrecise: Boolean = false) {
    val shape = rememberCursorBitmap(cursor.image)
    val position = cursor.position ?: return
    // The loupe always draws the pointer, so in precise mode the picture does too.
    if (!cursor.isVisible && !isPrecise || cursor.isCompositedInFrames) return
    Canvas(modifier.fillMaxSize()) {
        val at = viewport.fromContent(Offset(position.x.toFloat(), position.y.toFloat()))
        drawCursor(shape, cursor.image, at, 1f / viewport.contentPerScreenPixel)
    }
}

/**
 * Precise mode's loupe: the area around the pointer, magnified, with the pointer drawn on it. It
 * sits above the finger, or below it near the top of the screen, so the finger never covers it.
 */
@Composable
fun Loupe(pointer: PointerState, cursor: CursorState, viewport: Viewport, surface: PictureSurface, modifier: Modifier = Modifier) {
    if (!pointer.precise) return
    val currentCursor by rememberUpdatedState(cursor)
    var copy by remember { mutableStateOf<LoupeCopy?>(null) }
    val shape = rememberCursorBitmap(cursor.image)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val sizePx = with(density) { LOUPE_SIZE.toPx() }
    val gapPx = with(density) { LOUPE_GAP.toPx() }
    LaunchedEffect(Unit) {
        while (true) {
            val view = surface.view
            val position = currentCursor.position
            val content = viewport.content
            if (view != null && position != null && content.width > 0f) {
                // The area that, magnified, fills the loupe, in the Mac's pixels.
                val span = (sizePx / MAGNIFICATION * viewport.contentPerScreenPixel).toInt().coerceAtLeast(8)
                val left = (position.x.toInt() - span / 2).coerceIn(0, maxOf(0, content.width.toInt() - span))
                val top = (position.y.toInt() - span / 2).coerceIn(0, maxOf(0, content.height.toInt() - span))
                val source = Rect(left, top, left + span, top + span)
                copySurface(view, source)?.let { copy = LoupeCopy(it.asImageBitmap(), IntOffset(left, top), span) }
            }
            delay(LOUPE_REFRESH_MILLIS)
        }
    }
    Canvas(modifier.fillMaxSize()) {
        val loupe = copy ?: return@Canvas
        val finger = pointer.finger
        val above = finger.y - gapPx - sizePx / 2f
        val centreY = if (above - sizePx / 2f >= 0f) above else finger.y + gapPx + sizePx / 2f
        val centreX = finger.x.coerceIn(sizePx / 2f, size.width - sizePx / 2f)
        val topLeft = Offset(centreX - sizePx / 2f, centreY - sizePx / 2f)
        val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(topLeft, Size(sizePx, sizePx))) }
        clipPath(circle) {
            drawRect(Color.Black, topLeft, Size(sizePx, sizePx))
            drawImage(
                loupe.image,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(loupe.image.width, loupe.image.height),
                dstOffset = IntOffset(topLeft.x.toInt(), topLeft.y.toInt()),
                dstSize = IntSize(sizePx.toInt(), sizePx.toInt()),
            )
            val position = currentCursor.position
            if (position != null) {
                val scale = sizePx / loupe.span
                val at = topLeft + Offset((position.x.toFloat() - loupe.origin.x) * scale, (position.y.toFloat() - loupe.origin.y) * scale)
                drawCursor(shape, currentCursor.image, at, scale)
            }
        }
        drawPath(circle, Color.White, style = Stroke(width = 3.dp.toPx()))
        drawPath(circle, Color.Black.copy(alpha = 0.4f), style = Stroke(width = 1.dp.toPx()))
    }
}

private class LoupeCopy(val image: ImageBitmap, val origin: IntOffset, val span: Int)

private suspend fun copySurface(view: SurfaceView, source: Rect): Bitmap? {
    if (!view.holder.surface.isValid) return null
    val bitmap = Bitmap.createBitmap(source.width(), source.height(), Bitmap.Config.ARGB_8888)
    return suspendCancellableCoroutine { continuation ->
        try {
            PixelCopy.request(view, source, bitmap, { result ->
                if (continuation.isActive) continuation.resume(if (result == PixelCopy.SUCCESS) bitmap else null)
            }, Handler(Looper.getMainLooper()))
        } catch (error: IllegalArgumentException) {
            // The surface went away between the check and the copy.
            continuation.resume(null)
        }
    }
}

@Composable
private fun rememberCursorBitmap(image: CursorImage?): ImageBitmap? = remember(image?.id) { image?.toImageBitmap() }

/** The Mac sends BGRA with premultiplied alpha; Android's colour ints are ARGB, not premultiplied. */
private fun CursorImage.toImageBitmap(): ImageBitmap? {
    val width = pixelSize.width
    val height = pixelSize.height
    if (width <= 0 || height <= 0 || bgraPixels.size < width * height * 4) return null
    val colours = IntArray(width * height) { index ->
        val b = bgraPixels[index * 4].toInt() and 0xff
        val g = bgraPixels[index * 4 + 1].toInt() and 0xff
        val r = bgraPixels[index * 4 + 2].toInt() and 0xff
        val a = bgraPixels[index * 4 + 3].toInt() and 0xff
        if (a == 0) 0 else (a shl 24) or (minOf(255, r * 255 / a) shl 16) or (minOf(255, g * 255 / a) shl 8) or minOf(255, b * 255 / a)
    }
    return Bitmap.createBitmap(colours, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/**
 * Draws the pointer with its hotspot at [at]. [scale] is screen pixels per Mac pixel. The Mac's
 * pixels are at the display's scale (2), as the cursor image usually is; an image at another scale
 * is resized to match.
 */
private fun DrawScope.drawCursor(bitmap: ImageBitmap?, image: CursorImage?, at: Offset, scale: Float) {
    if (bitmap == null || image == null) {
        drawDefaultArrow(at, scale)
        return
    }
    val perImagePixel = scale * (DISPLAY_SCALE / image.scale.toFloat().coerceAtLeast(0.5f))
    val width = (bitmap.width * perImagePixel).coerceAtLeast(MIN_CURSOR_PX)
    val factor = width / bitmap.width
    val topLeft = at - Offset(image.hotspot.x.toFloat() * factor, image.hotspot.y.toFloat() * factor)
    drawImage(
        bitmap,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(bitmap.width, bitmap.height),
        dstOffset = IntOffset(topLeft.x.toInt(), topLeft.y.toInt()),
        dstSize = IntSize(width.toInt(), (bitmap.height * factor).toInt()),
    )
}

/** An arrow like the Mac's, for before the Mac has sent its pointer's shape. */
private fun DrawScope.drawDefaultArrow(at: Offset, scale: Float) {
    val unit = maxOf(scale * DISPLAY_SCALE, MIN_CURSOR_PX / 18f)
    val arrow = Path().apply {
        moveTo(at.x, at.y)
        lineTo(at.x, at.y + 16 * unit)
        lineTo(at.x + 4 * unit, at.y + 12 * unit)
        lineTo(at.x + 7 * unit, at.y + 18 * unit)
        lineTo(at.x + 9 * unit, at.y + 17 * unit)
        lineTo(at.x + 6 * unit, at.y + 11 * unit)
        lineTo(at.x + 11 * unit, at.y + 11 * unit)
        close()
    }
    drawPath(arrow, Color.Black)
    drawPath(arrow, Color.White, style = Stroke(width = maxOf(1f, unit)))
}

private const val DISPLAY_SCALE = 2f

/** The pointer is never drawn smaller than this, in screen pixels, so it stays visible zoomed out. */
private const val MIN_CURSOR_PX = 36f

private val LOUPE_SIZE = 128.dp
private val LOUPE_GAP = 72.dp
private const val MAGNIFICATION = 2.5f
private const val LOUPE_REFRESH_MILLIS = 33L

