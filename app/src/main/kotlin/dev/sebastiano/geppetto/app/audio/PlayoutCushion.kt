// Copyright © 2026 Turing Software, LLC
// SPDX-License-Identifier: Apache-2.0
// Ported from Marionette Packages/RemoteDesktopMedia/Sources/RemoteDesktopRender/AudioPlayer.swift (upstream 854290c).
// Changed: translated from Swift to Kotlin, PlayoutCushion only. Times are durations since any fixed moment.
//
// The constants follow rootshell-vnc's AppleRemoteAudioPlayer (MIT, © 2026 Rootshell LLC, Kit Knox).
package dev.sebastiano.geppetto.app.audio

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * How much sound waits in the player ahead of what is heard.
 *
 * Sound arrives in 10 ms pieces with network jitter between them. Played the moment each comes, any
 * late piece is a gap; held too long, the sound lags the picture. The cushion starts at [INITIAL]
 * (that much silence goes ahead of the first piece), grows by [GROWTH] each time the queue runs dry,
 * up to [MAXIMUM], and shrinks by [SHRINK] after each [CALM] without running dry. Sound more than
 * [EXCESS] beyond the cushion, or more than [MARGIN] beyond it for [SETTLE], is a backlog: pieces are
 * skipped until the queue is back to the cushion, so the sound never stays behind.
 */
class PlayoutCushion(private val floor: Duration = INITIAL) {
    sealed interface Decision {
        /** Queue it, behind this much silence. */
        data class Play(val leadIn: Duration) : Decision

        data object Drop : Decision
    }

    var target: Duration = floor
        private set
    var underruns = 0
        private set
    private var isPlaying = false
    private var calmSince: Duration? = null
    private var overSince: Duration? = null
    private var isDraining = false

    /** Decides about a piece arriving at [now], with [queued] still waiting to be heard. */
    fun admit(queued: Duration, now: Duration): Decision {
        if (!isPlaying || queued <= Duration.ZERO) {
            if (isPlaying) {
                // The queue ran dry: the network is jumpier than the cushion allowed for.
                underruns++
                target = minOf(target + GROWTH, MAXIMUM)
            }
            isPlaying = true
            calmSince = now
            overSince = null
            isDraining = false
            return Decision.Play(target)
        }
        calmSince?.let {
            if (now - it >= CALM) {
                target = maxOf(target - SHRINK, floor)
                calmSince = now
            }
        }
        if (queued > target + EXCESS) isDraining = true
        if (queued > target + MARGIN) {
            val since = overSince
            if (since == null) overSince = now else if (now - since >= SETTLE) isDraining = true
        } else {
            overSince = null
        }
        if (isDraining) {
            if (queued > target) return Decision.Drop
            isDraining = false
            overSince = null
        }
        return Decision.Play(Duration.ZERO)
    }

    /** Starts over with an empty queue. The cushion's size, which reflects the network, is kept. */
    fun restart() {
        isPlaying = false
    }

    companion object {
        val INITIAL = 60.milliseconds
        val GROWTH = 40.milliseconds
        val MAXIMUM = 240.milliseconds
        val SHRINK = 20.milliseconds
        val CALM = 30.seconds
        val EXCESS = 200.milliseconds
        val MARGIN = 40.milliseconds
        val SETTLE = 2.seconds
    }
}
