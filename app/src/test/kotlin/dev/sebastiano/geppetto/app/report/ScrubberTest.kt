// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ScrubberTest {
    private val scrubber = Scrubber {
        listOf(
            PrivateName("Anna's Mac Studio", "Mac 1"), PrivateName("studio.example.com", "address of Mac 1"),
            PrivateName("anna", "user of Mac 1"), PrivateName("", "user of Mac 2"),
        )
    }

    @Test
    fun namesBecomeLabels() {
        assertEquals("[Mac 1] at [address of Mac 1] as [user of Mac 1]", scrubber.scrub("ANNA'S Mac Studio at studio.example.com as Anna"))
        assertEquals("a name inside a word stays: Annabel, savanna", scrubber.scrub("a name inside a word stays: Annabel, savanna"))
    }

    @Test
    fun aLearnedNameIsHiddenToo() {
        assertEquals("Zoë signed in", scrubber.scrub("Zoë signed in"))
        scrubber.learn("Zoë", "person at the Mac")
        assertEquals("[person at the Mac] signed in", scrubber.scrub("Zoë signed in"))
    }

    @Test
    fun aVersionIsNotAnAddress() {
        for (text in listOf("Geppetto Helper: 0.3.0.18", "helper: connected, version 0.3.0.18, sees focus: true", "version 1.0.0.25", "0.0.0.0:5900")) {
            assertEquals(text, scrubber.scrub(text))
        }
        assertEquals("[address 1, local network]", scrubber.scrub("10.0.0.25"))
    }

    @Test
    fun addressesKeepTheirKindAndTheSameLabel() {
        val text = scrubber.scrub("from 192.168.1.22 to /100.95.1.2:43788, again 192.168.1.22.")
        assertEquals("from [address 1, local network] to /[address 2, Tailscale or carrier network]:43788, again [address 1, local network].", text)
        assertEquals("[address 3, IPv6, this link] and [address 4, IPv6, private]", scrubber.scrub("fe80::1c2a:7ff:fe00:1%wlan0 and fd7a:115c:a1e0::4"))
        assertEquals("[address 5, IPv6]", scrubber.scrub("2001:db8:1:2:3:4:5:6"))
    }

    @Test
    fun otherPrivateShapesAreHidden() {
        assertEquals("[email]", scrubber.scrub("someone.else@example.org"))
        assertEquals("key [Tailscale key].", scrubber.scrub("key tskey-" + "client-kTest1CNTRL-secretPart."))
        val named = Scrubber { listOf(PrivateName("client", "Mac 1"), PrivateName("tskey", "Mac 2")) }
        assertEquals("[Tailscale key]", named.scrub("tskey-" + "client-kTest1CNTRL-secretPart"))
        assertEquals("/Users/[user]/Downloads", scrubber.scrub("/Users/bruno/Downloads"))
        assertEquals("[host name] and [host name]", scrubber.scrub("Brunos-iMac.local and imac.tail1234.ts.net"))
    }

    @Test
    fun ordinaryTextStays() {
        for (text in listOf(
            "12:30:05.123  asked for a virtual display: 1440 × 900 pt", "version 0.3.0, ports 5900 and 43788", "127.0.0.1",
            "at dev.sebastiano.geppetto.app.MainActivity.onCreate(MainActivity.kt:75)", "flags 0x1f, status 7",
            "at com.android.internal.os.ZygoteInit.main(ZygoteInit.java:932)", "kotlinx.coroutines.internal.ScopeCoroutine",
        )) assertEquals(text, scrubber.scrub(text))
    }

    @Test
    fun scrubbingTwiceChangesNothingMore() {
        val once = scrubber.scrub("anna 192.168.1.22 /Users/bruno/x imac.local")
        assertEquals(once, scrubber.scrub(once))
        assertFalse("bruno" in once)
    }
}
