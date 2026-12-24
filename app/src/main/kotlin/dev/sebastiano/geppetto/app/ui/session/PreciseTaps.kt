// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.ui.geometry.Offset
import dev.sebastiano.geppetto.app.session.PointerButton
import kotlin.math.max

/**
 * The clicks of precise mode. One finger holds the loupe; the others tap:
 *
 * - one more finger taps: a click, and quick taps make a double or triple click;
 * - two more fingers tap together: a secondary click;
 * - one more finger stays down, while the first moves or for [holdMillis]: the button is held, to drag.
 *
 * The first finger is never quite still. So the pointer stays where it is from a tap's start until
 * no other tap can follow it, unless the first finger moves more than [slop].
 */
internal class PreciseTaps(
    private val slop: Float,
    private val holdMillis: Long,
    private val doubleTapMillis: Long,
    private val press: (PointerButton) -> Unit,
    private val release: (PointerButton) -> Unit,
) {
    enum class Pointer {
        /** Follows the first finger. */
        Follows,

        /** Stays where it is. */
        Stays,

        /** Follows the first finger from here on, without making up for how far it went meanwhile. */
        StartsAgain,
    }

    private var tapStart: Long? = null
    private var most = 0
    private var anchor = Offset.Zero
    private var staysUntil: Long? = null
    private var buttonDown = false

    /** When to call [update] again even if no finger moves; `null` if there is no need. */
    val holdsAt: Long? get() = tapStart?.takeIf { most == 1 && !buttonDown }?.plus(holdMillis)

    /** The first finger is at [finger], and [others] more are down. Says what the pointer does. */
    fun update(others: Int, finger: Offset, time: Long): Pointer {
        if (others > 0) {
            val start = tapStart ?: time.also {
                tapStart = it
                most = 0
                anchor = finger
            }
            most = max(most, others)
            if (buttonDown) return Pointer.Follows
            if (most > 1 || !(movedFrom(finger) || time - start >= holdMillis)) return Pointer.Stays
            press(PointerButton.Primary)
            buttonDown = true
            return Pointer.StartsAgain
        }
        tapStart?.let { start ->
            tapStart = null
            if (buttonDown) {
                end()
                return Pointer.Follows
            }
            if (time - start < holdMillis) {
                val button = if (most == 1) PointerButton.Primary else PointerButton.Secondary
                press(button)
                release(button)
            }
            anchor = finger
            staysUntil = time + doubleTapMillis
            return Pointer.Stays
        }
        val until = staysUntil ?: return Pointer.Follows
        if (time <= until && !movedFrom(finger)) return Pointer.Stays
        staysUntil = null
        return Pointer.StartsAgain
    }

    /** The first finger lifted, or the gesture was called off. */
    fun end() {
        if (buttonDown) release(PointerButton.Primary)
        buttonDown = false
    }

    private fun movedFrom(finger: Offset) = (finger - anchor).getDistance() > slop
}
