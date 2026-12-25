// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FallenPuppetTest {
    @Test
    fun thePiecesComeToRestOnTheGround() {
        for (piece in PIECES) assertEquals(GROUND, piece.at(1f).maxOf { it.y }, 0.01f)
    }

    @Test
    fun noPieceGoesThroughTheGround() {
        for (piece in PIECES) for (step in 0..50) assertTrue(piece.at(step / 50f).maxOf { it.y } <= GROUND + 0.01f)
    }

    @Test
    fun thePiecesLieBelowTheStrings() {
        for (piece in PIECES) assertTrue(piece.at(1f).minOf { it.y } > 15f)
    }
}
