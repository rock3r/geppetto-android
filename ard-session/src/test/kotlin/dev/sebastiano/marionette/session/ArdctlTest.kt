// SPDX-License-Identifier: Apache-2.0
// Tests for ardctl's argument parsing (new code; marionettectl has no tests of its own).
package dev.sebastiano.marionette.session

import dev.sebastiano.marionette.session.transport.Endpoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

class ArdctlTest {
    @Test
    fun pixelFormatsAreReadByNameOrNumber() {
        assertEquals(0x1uL, parsePixelFormats("420f"))
        assertEquals(0x1uL, parsePixelFormats("0x1"))
        assertEquals(0x9uL, parsePixelFormats("420f,444f"))
        assertEquals(63uL, parsePixelFormats("63"))
        assertFails { parsePixelFormats("nv12") }
    }

    @Test
    fun hostsAreReadWithOrWithoutAPort() {
        assertEquals(Endpoint("mac.local", 5900u), parseEndpoint("mac.local"))
        assertEquals(Endpoint("192.168.1.2", 5901u), parseEndpoint("192.168.1.2:5901"))
        assertEquals(Endpoint("fe80::1", 5900u), parseEndpoint("[fe80::1]"))
        assertEquals(Endpoint("fe80::1", 5902u), parseEndpoint("[fe80::1]:5902"))
    }
}
