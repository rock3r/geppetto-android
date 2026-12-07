// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.marionette.app.ui.session

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import dev.sebastiano.marionette.app.session.PointerButton
import dev.sebastiano.marionette.app.session.RemoteSession

/**
 * Direct touch, the first and simplest input mode:
 * - tap: click where the finger was;
 * - press and hold, then lift: secondary click;
 * - press and hold, then move: drag with the primary button down;
 * - move a finger: move the pointer (no button);
 * - two fingers: scroll.
 *
 * The Mac's own pointer follows the finger, so there is no local cursor to draw. A trackpad mode,
 * like upstream's, comes later. Nothing here waits for an animation; every event goes out at once.
 */
suspend fun PointerInputScope.touchInput(session: RemoteSession, toMac: (Float, Float) -> Pair<Int, Int>) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val start = down.position
        val startTime = down.uptimeMillis
        var (x, y) = toMac(start.x, start.y)
        session.movePointer(x, y)
        var moved = false
        var dragging = false
        var scrolling = false
        var lastCentroid = Offset.Zero
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (pressed.size >= 2) {
                val centroid = pressed.fold(Offset.Zero) { sum, change -> sum + change.position } / pressed.size.toFloat()
                if (!scrolling) {
                    scrolling = true
                    if (dragging) session.releasePointer(PointerButton.Primary, x, y)
                    dragging = false
                } else {
                    val delta = centroid - lastCentroid
                    session.scroll(delta.x / density, delta.y / density)
                }
                lastCentroid = centroid
                event.changes.forEach { it.consume() }
                continue
            }
            if (scrolling) continue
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
        when {
            scrolling -> Unit
            dragging -> session.releasePointer(PointerButton.Primary, x, y)
            !moved -> {
                val held = currentEvent.changes.firstOrNull()?.uptimeMillis?.minus(startTime) ?: 0
                val button = if (held >= viewConfiguration.longPressTimeoutMillis) PointerButton.Secondary else PointerButton.Primary
                session.pressPointer(button, x, y)
                session.releasePointer(button, x, y)
            }
        }
    }
}
