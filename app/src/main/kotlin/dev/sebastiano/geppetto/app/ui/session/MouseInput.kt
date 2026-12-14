// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import dev.sebastiano.geppetto.app.session.PointerButton
import dev.sebastiano.geppetto.app.session.RemoteSession

/**
 * A hardware mouse (or a touchpad that Android reports as one): hovering moves the Mac's pointer,
 * the buttons are the Mac's buttons, and the wheel scrolls. Touch is left to [touchInput].
 */
suspend fun PointerInputScope.mouseInput(
    session: RemoteSession,
    isOnPicture: (Offset) -> Boolean,
    toMac: (Float, Float) -> Pair<Int, Int>,
) {
    awaitPointerEventScope {
        var previous = PointerButtons(0)
        var x = 0
        var y = 0
        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                val inside = isOnPicture(change.position)
                if (inside) {
                    val mapped = toMac(change.position.x, change.position.y)
                    x = mapped.first
                    y = mapped.second
                }
                val buttons = event.buttons
                when (event.type) {
                    PointerEventType.Move, PointerEventType.Enter -> if (inside) session.movePointer(x, y)
                    PointerEventType.Press, PointerEventType.Release -> {
                        send(session, PointerButton.Primary, previous.isPrimaryPressed, buttons.isPrimaryPressed, x, y)
                        send(session, PointerButton.Secondary, previous.isSecondaryPressed, buttons.isSecondaryPressed, x, y)
                        send(session, PointerButton.Middle, previous.isTertiaryPressed, buttons.isTertiaryPressed, x, y)
                    }
                    PointerEventType.Scroll -> {
                        val delta = change.scrollDelta
                        // A wheel notch down shows what is below, as a finger moving up does.
                        session.scroll(-delta.x * WHEEL_STEP_POINTS, -delta.y * WHEEL_STEP_POINTS)
                    }
                }
                previous = buttons
                change.consume()
            }
        } finally {
            // Buttons held when this handler stops (the picture changed size) must not stay down.
            if (previous.isPrimaryPressed) session.releasePointer(PointerButton.Primary, x, y)
            if (previous.isSecondaryPressed) session.releasePointer(PointerButton.Secondary, x, y)
            if (previous.isTertiaryPressed) session.releasePointer(PointerButton.Middle, x, y)
        }
    }
}

private fun send(session: RemoteSession, button: PointerButton, was: Boolean, now: Boolean, x: Int, y: Int) {
    when {
        now && !was -> session.pressPointer(button, x, y)
        was && !now -> session.releasePointer(button, x, y)
    }
}

/** How far one wheel notch scrolls, in points. */
private const val WHEEL_STEP_POINTS = 24f
