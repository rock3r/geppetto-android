// Copyright © 2026 Turing Software, LLC
// SPDX-License-Identifier: Apache-2.0
// Ported from Marionette Packages/RemoteDesktopMedia/Tests/RemoteDesktopRenderTests/AudioPlayerTests.swift (upstream 854290c).
// Changed: translated from Swift to Kotlin, the PlayoutCushion tests only.
package dev.sebastiano.geppetto.app.audio

import dev.sebastiano.geppetto.app.audio.PlayoutCushion.Decision.Drop
import dev.sebastiano.geppetto.app.audio.PlayoutCushion.Decision.Play
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayoutCushionTest {
    private val zero = Duration.ZERO
    private val cushion = PlayoutCushion()

    @Test
    fun `starts with its floor of silence`() {
        assertEquals(Play(60.milliseconds), cushion.admit(zero, zero))
        assertEquals(Play(zero), cushion.admit(60.milliseconds, zero))
    }

    @Test
    fun `grows each time the queue runs dry, up to its maximum`() {
        cushion.admit(zero, zero)
        assertEquals(Play(100.milliseconds), cushion.admit(zero, zero))
        repeat(10) { cushion.admit(zero, zero) }
        assertEquals(240.milliseconds, cushion.target)
        assertEquals(11, cushion.underruns)
        // A flush is no underrun.
        cushion.restart()
        assertEquals(Play(240.milliseconds), cushion.admit(zero, zero))
        assertEquals(11, cushion.underruns)
    }

    @Test
    fun `shrinks after a quiet half minute`() {
        cushion.admit(zero, zero)
        cushion.admit(zero, zero)
        cushion.admit(100.milliseconds, 29.seconds)
        assertEquals(100.milliseconds, cushion.target)
        cushion.admit(100.milliseconds, 30.seconds)
        assertEquals(80.milliseconds, cushion.target)
        cushion.admit(80.milliseconds, 60.seconds)
        cushion.admit(80.milliseconds, 90.seconds)
        assertEquals(60.milliseconds, cushion.target)
    }

    @Test
    fun `a backlog is skipped back to the cushion`() {
        cushion.admit(zero, zero)
        assertEquals(Drop, cushion.admit(270.milliseconds, zero))
        // Dropping goes on until the queue is back to the cushion, not just under the limit.
        assertEquals(Drop, cushion.admit(150.milliseconds, zero))
        assertEquals(Play(zero), cushion.admit(60.milliseconds, zero))
        assertEquals(Play(zero), cushion.admit(90.milliseconds, zero))
    }

    @Test
    fun `a queue that stays a little too long is drained too`() {
        cushion.admit(zero, zero)
        for (step in 0 until 20) assertEquals(Play(zero), cushion.admit(120.milliseconds, (100 * step).milliseconds))
        assertEquals(Drop, cushion.admit(120.milliseconds, 2.seconds))
        assertEquals(Play(zero), cushion.admit(50.milliseconds, 2.seconds))
    }
}
