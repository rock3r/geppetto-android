// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PictureCodeTest {
    private companion object {
        val MINE = "a1".repeat(16)
        val OTHER = "b2".repeat(16)
    }

    private fun code(id: String = MINE, digits: String = "271828") =
        """{"geppetto":1,"name":"Coso","user":"ada","id":"$id","code":"$digits","addresses":[{"address":"192.0.2.5","vpn":false}]}"""

    @Test
    fun waitsUntilTheCodeOfThisHelperShows() = runTest {
        // Nothing yet, a web page, another Mac's code, one without digits, and then the right one.
        val pictures = listOf(null, "https://example.com", code(id = OTHER, digits = "111111"), code(digits = "12ab"), code())
        var looks = 0
        assertEquals("271828", findPairingCode(MINE) { pictures[looks++] })
        assertEquals(pictures.size, looks)
    }

    @Test
    fun givesUpAfterAWhileAndStopsLooking() = runTest {
        var looks = 0
        assertNull(findPairingCode(MINE) { looks++; code(id = OTHER) })
        assertEquals(6_000L, currentTime)
        val before = looks
        testScheduler.advanceTimeBy(60_000)
        assertEquals(before, looks)
    }
}
