// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import dev.sebastiano.geppetto.ard.core.CursorImage
import dev.sebastiano.geppetto.ard.core.CursorState
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Shows a pointer that the Mac says is hidden while the user moves it from this phone, and for a
 * moment after, so that they see where a tap will land. While Jump Desktop is connected to the same
 * Mac, the Mac says so most of the time. Moves made at the Mac do not show it.
 *
 * Call it on one thread, the one [parent] runs on.
 */
internal class PointerShownWhileMoved(private val session: RemoteSession, parent: CoroutineScope) : RemoteSession by session {
    /** Ends with this session: each reconnect makes a new one, and [parent] outlives them all. */
    private val scope = CoroutineScope(parent.coroutineContext + Job(parent.coroutineContext[Job]))
    private val isMoved = MutableStateFlow(false)
    private val held = mutableSetOf<PointerButton>()
    private var rest: Job? = null

    override val cursor: StateFlow<CursorState> = combine(session.cursor, isMoved) { cursor, isMoved ->
        if (cursor.isVisible || !isMoved) cursor else cursor.copy(isVisible = true, image = cursor.image?.takeUnless(::isEmpty))
    }.stateIn(scope, SharingStarted.Eagerly, session.cursor.value)

    override fun movePointer(x: Int, y: Int) {
        session.movePointer(x, y)
        moved()
    }

    override fun pressPointer(button: PointerButton, x: Int, y: Int) {
        session.pressPointer(button, x, y)
        held += button
        moved()
    }

    override fun releasePointer(button: PointerButton, x: Int, y: Int) {
        session.releasePointer(button, x, y)
        held -= button
        moved()
    }

    override fun releaseAll() {
        session.releaseAll()
        held.clear()
        // Letting go is not a move: it only starts the time of a pointer that already shows.
        if (isMoved.value) moved()
    }

    override fun close() {
        session.close()
        scope.cancel()
    }

    private fun moved() {
        isMoved.value = true
        rest?.cancel()
        rest = if (held.isEmpty()) scope.launch {
            delay(SHOWN_AFTER_MOVE)
            isMoved.value = false
        } else null
    }

    /** Whether nothing of [image] can be seen: every pixel's alpha, the fourth byte, is 0. */
    private fun isEmpty(image: CursorImage): Boolean = (3 until image.bgraPixels.size step 4).all { image.bgraPixels[it] == 0.toByte() }

    private companion object {
        val SHOWN_AFTER_MOVE = 2.seconds
    }
}
