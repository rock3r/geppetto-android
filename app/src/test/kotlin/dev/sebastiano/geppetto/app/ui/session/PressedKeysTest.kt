// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import org.junit.Assert.assertEquals
import org.junit.Test

class PressedKeysTest {
    @Test
    fun `a key is let go with the keysym it was pressed with`() {
        val keys = PressedKeys()
        assertEquals('@'.code as Int?, keys.keysym(KEY_2, down = true) { '@'.code })
        // Shift was let go first: the key alone would now type "2".
        assertEquals('@'.code as Int?, keys.keysym(KEY_2, down = false) { '2'.code })
    }

    @Test
    fun `a repeated press keeps the first keysym`() {
        val keys = PressedKeys()
        keys.keysym(KEY_2, down = true) { '@'.code }
        assertEquals('@'.code as Int?, keys.keysym(KEY_2, down = true) { '2'.code })
    }

    @Test
    fun `a key pressed again after its release gets a new keysym`() {
        val keys = PressedKeys()
        keys.keysym(KEY_2, down = true) { '@'.code }
        keys.keysym(KEY_2, down = false) { '2'.code }
        assertEquals('2'.code as Int?, keys.keysym(KEY_2, down = true) { '2'.code })
    }

    @Test
    fun `a release with no press falls back to the key's keysym`() {
        assertEquals('2'.code as Int?, PressedKeys().keysym(KEY_2, down = false) { '2'.code })
    }

    private companion object {
        const val KEY_2 = 9
    }
}
