// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import org.junit.Test
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class StreamRecorderTest {
    private fun nal(type: Int, vararg body: Int) = byteArrayOf((type shl 1).toByte(), 1) + body.map { it.toByte() }.toByteArray()

    @Test
    fun findsNalUnitsBehindThreeAndFourByteStartCodes() {
        val unit = byteArrayOf(0, 0, 0, 1) + nal(32, 7) + byteArrayOf(0, 0, 1) + nal(19, 8, 9)
        val ranges = StreamRecorder.nalUnits(unit)
        assertEquals(listOf(4 to 7, 10 to 14), ranges)
    }

    @Test
    fun collectsVpsSpsAndPpsInOrder() {
        val start = byteArrayOf(0, 0, 0, 1)
        // A keyframe as the Mac sends it: parameter sets in any order, then the slice.
        val unit = start + nal(34, 3) + start + nal(32, 1) + start + nal(33, 2) + start + nal(19, 4)
        val expected = start + nal(32, 1) + start + nal(33, 2) + start + nal(34, 3)
        assertArrayEquals(expected, StreamRecorder.parameterSets(unit))
    }

    @Test
    fun aPictureWithoutParameterSetsHasNone() {
        assertNull(StreamRecorder.parameterSets(byteArrayOf(0, 0, 0, 1) + nal(1, 5)))
    }
}
