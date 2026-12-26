// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacModelTest {
    @Test
    fun knowsTheKinds() {
        val kinds = mapOf(
            "MacBookPro18,2" to MacKind.Laptop, "MacBookAir10,1" to MacKind.Laptop, "Mac14,2" to MacKind.Laptop, "Mac18,1" to MacKind.Laptop,
            "iMac21,1" to MacKind.IMac, "iMacPro1,1" to MacKind.IMac, "Mac15,4" to MacKind.IMac,
            "Macmini9,1" to MacKind.Mini, "Mac16,10" to MacKind.Mini,
            "Mac13,1" to MacKind.Studio, "Mac16,9" to MacKind.Studio,
            "MacPro7,1" to MacKind.Pro, "Mac14,8" to MacKind.Pro,
            "Mac99,1" to null, "VirtualMac2,1" to null, "" to null, null to null,
        )
        for ((model, kind) in kinds) assertEquals(model, kind, MacKind.of(model))
    }

    @Test
    fun knowsIntelMacs() {
        for (model in listOf("MacBookPro16,1", "MacBookAir9,1", "iMac20,2", "iMacPro1,1", "Macmini8,1", "MacPro7,1")) assertTrue(model, isIntelMac(model))
        for (model in listOf("MacBookAir10,1", "MacBookPro17,1", "MacBookPro18,4", "Macmini9,1", "iMac21,2", "Mac13,1", "Mac18,1", "VirtualMac2,1", "", null)) {
            assertFalse("$model", isIntelMac(model))
        }
    }

    @Test
    fun readsTheModelFromAnAnswer() {
        assertEquals("Mac13,1", MacModelQuery.model(answer("Seb’s Mac", "osxvers=27", "model=Mac13,1"), "Seb’s Mac"))
        assertNull("another Mac", MacModelQuery.model(answer("Other", "model=Mac13,1"), "Seb’s Mac"))
        assertNull("not a model", MacModelQuery.model(answer("Coso", "model=<b>hello</b>"), "Coso"))
        assertNull("no model", MacModelQuery.model(answer("Coso", "osxvers=27"), "Coso"))
    }

    @Test
    fun brokenAnswersAreIgnored() {
        val whole = answer("Coso", "model=Mac13,1")
        for (size in 0 until whole.size) assertNull(MacModelQuery.model(whole.copyOf(size), "Coso"))
        // A name that points at itself.
        assertNull(MacModelQuery.model(byteArrayOf(0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0xC0.toByte(), 12, 0, 16), "Coso"))
    }

    @Test
    fun asksAgainWhenTheFirstQuestionIsLost() {
        val here = InetAddress.getLoopbackAddress()
        DatagramSocket(0, here).use { mac ->
            thread(isDaemon = true) {
                runCatching {
                    val question = DatagramPacket(ByteArray(500), 500)
                    repeat(2) { mac.receive(question) }
                    val answer = answer("Coso", "model=MacBookPro18,2")
                    mac.send(DatagramPacket(answer, answer.size, question.socketAddress))
                }
            }
            DatagramSocket().use { assertEquals("MacBookPro18,2", MacModelQuery.ask(it, "Coso", here, mac.localPort, 300)) }
        }
    }

    @Test
    fun tailscaleIsKnownByItsOwnAddresses() {
        fun vpn(vararg addresses: String) = PhoneVpn(addresses.map(InetAddress::getByName).toSet())
        assertTrue(vpn("100.101.102.103", "fd7a:115c:a1e0::1234:5678").isTailscale)
        assertFalse("other VPNs use this range too", vpn("100.101.102.103").isTailscale)
        assertFalse(vpn("10.8.0.2", "fd00::2").isTailscale)
    }

    /** As macOS answers: the question again, then the record, whose name points back to the question. */
    private fun answer(name: String, vararg entries: String): ByteArray {
        val text = entries.fold(byteArrayOf()) { all, entry -> entry.toByteArray().let { all + it.size.toByte() + it } }
        val question = MacModelQuery.question(name).also { it[2] = 0x84.toByte(); it[7] = 1 }
        return question + byteArrayOf(0xC0.toByte(), 12, 0, 16, 0x80.toByte(), 1, 0, 0, 0, 10, 0, text.size.toByte()) + text
    }
}
