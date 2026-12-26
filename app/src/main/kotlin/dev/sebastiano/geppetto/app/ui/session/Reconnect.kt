// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.session.SessionState
import dev.sebastiano.geppetto.app.ui.UiText
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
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
 * [macAnswers] says whether the last attempt reached the Mac. macOS refuses every connection for some seconds
 * after it drops a lost session, so then the pauses stay short.
 * [otherNetwork] returns when the phone gets another network, which is worth a new try at once.
 */
internal suspend fun reconnect(
    visible: StateFlow<Boolean>,
    attempt: suspend () -> SessionState,
    otherNetwork: suspend () -> Unit,
    macAnswers: () -> Boolean = { false },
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
        val networkCame = withTimeoutOrNull(pause) { otherNetwork(); true } == true
        spent += started.elapsedNow()
        // On a new network the Mac can refuse at first, because it still counts the lost session as a viewer.
        pause = if (networkCame) 1.seconds else minOf(pause * 2, if (macAnswers()) 2.seconds else 8.seconds)
    }
}

/**
 * [attempt], but given up when the phone gets another network while the attempt [isStuck]: it still waits
 * for an answer that the old network would have brought. A login that is under way goes on.
 */
internal suspend fun attemptOnThisNetwork(isStuck: () -> Boolean, otherNetwork: suspend () -> Unit, attempt: suspend () -> SessionState): SessionState =
    coroutineScope {
        val trying = async { attempt() }
        val watching = async { otherNetwork() }
        val changed = select {
            trying.onAwait { false }
            watching.onAwait { isStuck() }
        }
        watching.cancel()
        if (!changed) return@coroutineScope trying.await()
        trying.cancelAndJoin()
        SessionState.Ended(UiText(R.string.ended_network_changed), canRetry = true)
    }
