// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.data.MacAddress
import dev.sebastiano.geppetto.app.data.SavedMac
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.security.interfaces.ECPublicKey
import java.util.Collections
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacRouteTest {
    private val dir: File = Files.createTempDirectory("mac-route").toFile()
    private val store = HelperPairingStore(File(dir, "pairing.json"))
    private val helper = FakeHelper(code = "246810")
    private val route = MacRoute(store, listOf(helper.port))

    @After
    fun tearDown() {
        helper.close()
        dir.deleteRecursively()
    }

    private fun pair() = runBlocking { HelperPairing.pair("127.0.0.1", helper.port, "246810", "Pixel", store, helper.id) }

    private suspend fun choose(asked: MutableList<String>, usual: suspend () -> Boolean, works: Set<String>, slow: Set<String> = emptySet()) =
        chooseRoute(
            "home", listOf("vpn", "lan"), usual,
            { address ->
                asked += address
                if (address in slow) awaitCancellation()
                address in works
            },
            headStart = 100.milliseconds, limit = 600.milliseconds,
        )

    @Test
    fun atHomeNoOtherAddressIsAsked() = runBlocking {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        assertEquals("home", choose(asked, { true }, setOf("vpn")))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun awayTheAddressThatProvesItselfIsUsed() = runBlocking {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        assertEquals("vpn", choose(asked, { false }, setOf("vpn"), slow = setOf("lan")))
        assertEquals("the usual address can also hang", "vpn", choose(asked, { awaitCancellation() }, setOf("vpn")))
    }

    @Test
    fun aSlowUsualAddressStillCounts() = runBlocking {
        assertEquals("home", choose(mutableListOf(), { delay(250); true }, emptySet()))
    }

    @Test
    fun nothingAnswersInTime() = runBlocking {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        assertNull(choose(asked, { false }, emptySet()))
        val time = measureTime { assertNull(choose(asked, { awaitCancellation() }, emptySet(), slow = setOf("vpn", "lan"))) }
        assertTrue("took $time", time < 3_000.milliseconds)
    }

    @Test
    fun onlyThePairedHelperAtItsOwnAddressIsTrusted() = runBlocking {
        val paired = pair()
        assertTrue(route.isThisMac("127.0.0.1", paired))
        // Another computer that forwards to the Mac's helper passes the key check, but is not in the Mac's list.
        helper.addresses = listOf("100.64.0.7")
        assertFalse(route.isThisMac("127.0.0.1", paired))
        // A helper that only repeats the ID, without the key.
        helper.addresses = listOf("127.0.0.1")
        val otherKey = P256.encode(P256.generate().public as ECPublicKey)
        assertFalse(route.isThisMac("127.0.0.1", PairedHelper(paired.id, otherKey, "Coso", "seb")))
        // Some other helper.
        assertFalse(route.isThisMac("127.0.0.1", PairedHelper("another", paired.publicKey, "Coso", "seb")))
    }

    @Test
    fun aMacIsFoundAtItsOtherAddress() = runBlocking {
        val paired = pair()
        // Nothing listens on this port, as when the Mac's usual address is on another network.
        val closed = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val mac = SavedMac(name = "Coso", host = "localhost", port = closed, helperId = paired.id, otherAddresses = listOf(MacAddress("127.0.0.1", vpn = true)))
        assertEquals("127.0.0.1", route.find(mac))
        assertEquals("without a paired helper nothing else is tried", "localhost", route.find(mac.copy(helperId = "forgotten")))
        assertEquals("localhost", route.find(mac.copy(otherAddresses = emptyList())))
    }

    @Test
    fun anAddressFromTheUserNeedsNoHelper() = runBlocking {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { mac ->
            // Nothing listens at the usual address on this port.
            val saved = SavedMac(name = "Coso", host = "::1", port = mac.localPort, vpnHost = "127.0.0.1")
            assertEquals("127.0.0.1", route.find(saved))
            assertEquals("the usual address wins when both answer", "localhost", route.find(saved.copy(host = "localhost", vpnHost = "127.0.0.1")))
            // Next to addresses that a helper told, which do not answer here.
            val paired = pair()
            val learned = listOf(MacAddress("127.0.0.9", vpn = true))
            assertEquals("127.0.0.1", route.find(saved.copy(helperId = paired.id, otherAddresses = learned)))
        }
        val gone = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        assertNull(route.find(SavedMac(name = "Coso", host = "::1", port = gone, vpnHost = "127.0.0.1")))
    }
}
