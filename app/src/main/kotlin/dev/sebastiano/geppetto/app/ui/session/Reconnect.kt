// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.session.SessionState
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** How long Geppetto tries to get a lost session back. */
internal val RECONNECT_FOR: Duration = 2.minutes

/** How long it waits for the user to come back to the app before it stops trying. */
internal val RECONNECT_WAIT_FOR_USER: Duration = 3.minutes

/** A new session that is lost sooner than this is not opened again: something is wrong, and it would go on for ever. */
internal val RECONNECT_AGAIN_AFTER: Duration = 30.seconds

/**
 * Tries to get a lost session back, and returns once it is there or there is no more hope. Tries only
 * while the user looks ([visible]), because a session makes the Mac's screen dark.
 *
 * [attempt] opens a session and returns how it went: anything but [SessionState.Ended] is a success.
 * [otherNetwork] returns when the phone gets another network, which is worth a new try at once.
 */
internal suspend fun reconnect(
    visible: StateFlow<Boolean>,
    attempt: suspend () -> SessionState,
    otherNetwork: suspend () -> Unit,
    clock: TimeSource = TimeSource.Monotonic,
) {
    var spent = Duration.ZERO
    var pause = 1.seconds
    while (true) {
        withTimeoutOrNull(RECONNECT_WAIT_FOR_USER) { visible.first { it } } ?: return
        val started = clock.markNow()
        val result = attempt()
        if (result !is SessionState.Ended || !result.canRetry) return
        if (spent + started.elapsedNow() >= RECONNECT_FOR) return
        withTimeoutOrNull(pause) { otherNetwork() }
        spent += started.elapsedNow()
        pause = minOf(pause * 2, 8.seconds)
    }
}
