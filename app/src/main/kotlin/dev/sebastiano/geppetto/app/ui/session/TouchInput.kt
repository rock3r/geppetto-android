// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import dev.sebastiano.geppetto.app.session.PointerButton
import dev.sebastiano.geppetto.app.session.RemoteSession

/**
 * Direct touch, the first and simplest input mode:
 * - tap: click where the finger was;
 * - press and hold, then lift: secondary click;
 * - press and hold, then move: drag with the primary button down;
 * - move a finger: move the pointer (no button);
 * - two fingers moving together: scroll;
 * - two fingers pinching: zoom the picture and move it with the fingers ([onView]).
 *
 * A two-finger gesture is a scroll or a pinch for its whole length, decided by which comes first:
 * the fingers moving apart or together, or the fingers moving as one.
 *
 * The Mac's own pointer follows the finger, so there is no local cursor to draw. A trackpad mode,
 * like upstream's, comes later. Nothing here waits for an animation; every event goes out at once.
 */
suspend fun PointerInputScope.touchInput(
    session: RemoteSession,
    onView: (centroid: Offset, pan: Offset, zoom: Float) -> Unit,
    isOnPicture: (Offset) -> Boolean,
    toMac: (Float, Float) -> Pair<Int, Int>,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // A mouse is handled by mouseInput, button by button.
        if (down.type == PointerType.Mouse) return@awaitEachGesture
        val start = down.position
        val startTime = down.uptimeMillis
        // A finger that lands on the black bars beside the picture points at nothing on the Mac.
        val onPicture = isOnPicture(start)
        var (x, y) = toMac(start.x, start.y)
        if (onPicture) session.movePointer(x, y)
        var moved = false
        var dragging = false
        var scrolling = false
        var viewing = false
        var twoFingers = false
        var fingers = 0
        var lastCentroid = Offset.Zero
        var lastSpan = 0f
        var startCentroid = Offset.Zero
        var startSpan = 0f
        var cancelled = false
        var lastUptime = startTime
        try {
            while (true) {
                val event = awaitPointerEvent()
                event.changes.firstOrNull()?.let { lastUptime = it.uptimeMillis }
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    // Something else took the lift (the system, or a view above): the gesture was called off.
                    cancelled = event.changes.any { it.isConsumed }
                    break
                }
                if (pressed.size >= 2) {
                    val centroid = pressed.fold(Offset.Zero) { sum, change -> sum + change.position } / pressed.size.toFloat()
                    val span = pressed.map { (it.position - centroid).getDistance() }.average().toFloat()
                    if (!twoFingers) {
                        twoFingers = true
                        startCentroid = centroid
                        startSpan = span
                        if (dragging) session.releasePointer(PointerButton.Primary, x, y)
                        dragging = false
                    } else if (pressed.size != fingers) {
                        // A finger joined or left: the centre and spread jump, which is not a movement.
                        if (!scrolling && !viewing) {
                            startCentroid = centroid
                            startSpan = span
                        }
                    } else if (!scrolling && !viewing) {
                        val slop = viewConfiguration.touchSlop
                        when {
                            kotlin.math.abs(span - startSpan) > slop -> viewing = true
                            (centroid - startCentroid).getDistance() > slop -> scrolling = true
                        }
                    } else if (scrolling) {
                        val delta = centroid - lastCentroid
                        session.scroll(delta.x / density, delta.y / density)
                    } else {
                        val factor = if (lastSpan > 0f && span > 0f) span / lastSpan else 1f
                        onView(centroid, centroid - lastCentroid, factor)
                    }
                    fingers = pressed.size
                    lastCentroid = centroid
                    lastSpan = span
                    event.changes.forEach { it.consume() }
                    continue
                }
                fingers = pressed.size
                if (twoFingers || !onPicture) continue
                val change = pressed.first()
                if (!moved && (change.position - start).getDistance() > viewConfiguration.touchSlop) {
                    moved = true
                    if (change.uptimeMillis - startTime >= viewConfiguration.longPressTimeoutMillis) {
                        dragging = true
                        session.pressPointer(PointerButton.Primary, x, y)
                    }
                }
                if (moved && change.positionChange() != Offset.Zero) {
                    val mapped = toMac(change.position.x, change.position.y)
                    x = mapped.first
                    y = mapped.second
                    session.movePointer(x, y)
                }
                change.consume()
            }
        } finally {
            // However the gesture ends (lifted, called off, or this input handler stopped), the
            // Mac's button must not stay down.
            if (dragging) session.releasePointer(PointerButton.Primary, x, y)
        }
        when {
            cancelled || twoFingers || dragging || moved || !onPicture -> Unit
            else -> {
                val held = lastUptime - startTime
                val button = if (held >= viewConfiguration.longPressTimeoutMillis) PointerButton.Secondary else PointerButton.Primary
                session.pressPointer(button, x, y)
                session.releasePointer(button, x, y)
            }
        }
    }
}
