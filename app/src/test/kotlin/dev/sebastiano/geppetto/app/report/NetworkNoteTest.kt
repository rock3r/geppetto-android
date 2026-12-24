// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkNoteTest {
    @Test
    fun tellsHowGoodTheWifiIs() = assertEquals(
        "; signal: -69 dBm; channel: 5200 MHz; link speed: 234 Mbit/s down, 866 Mbit/s up",
        wifiQuality(signal = -69, frequency = 5200, down = 234, up = 866),
    )

    @Test
    fun saysWhatAndroidDoesNotKnow() = assertEquals(
        "; signal: not said; channel: not said; link speed: not said down, not said up",
        wifiQuality(signal = -127, frequency = -1, down = -1, up = -1),
    )
}
