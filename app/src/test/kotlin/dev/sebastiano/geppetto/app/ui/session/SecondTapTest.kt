// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecondTapTest {
    private val first = Tap(Offset(500f, 500f), 1_000)

    private fun second(x: Float, y: Float, at: Long) = isSecondTap(first, Tap(Offset(x, y), at), timeoutMillis = 300, distance = 100f)

    @Test
    fun aSecondTapIsSoonAndNear() {
        assertTrue(second(530f, 480f, 1_150))
        assertFalse("too late", second(500f, 500f, 1_301))
        assertFalse("too far", second(500f, 601f, 1_150))
        assertFalse("the first tap", isSecondTap(null, first, 300, 100f))
    }
}
