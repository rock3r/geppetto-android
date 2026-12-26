// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.data.MacAddress
import dev.sebastiano.geppetto.app.data.MacCode
import dev.sebastiano.geppetto.app.data.SavedMac
import java.io.File
import java.nio.file.Files
import java.security.interfaces.ECPublicKey
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Drives [HelperPairing] and [HelperClient] against a fake helper written in Kotlin from
 * docs/HELPER.md. LiveHelperTest runs the same client against the real Swift helper.
 */
class HelperClientTest {
    private val dir: File = Files.createTempDirectory("helper-client").toFile()
    private val store = HelperPairingStore(File(dir, "pairing.json"))
    private val helper = FakeHelper(code = "246810")

    @After
    fun tearDown() {
        helper.close()
        dir.deleteRecursively()
    }

    @Test
    fun pairsThenTalks() = runBlocking {
        try {
            HelperPairing.pair("127.0.0.1", helper.port, "000000", "Pixel", store, helper.id)
            fail("expected a wrong code")
        } catch (expected: HelperException.WrongCode) {
            assertEquals(2, expected.triesLeft)
        }
        val paired = HelperPairing.pair("127.0.0.1", helper.port, "246810", "Pixel", store, helper.id)
        assertEquals("Coso", paired.computerName)
        assertEquals(listOf(paired), store.helpers())
        assertEquals("Pixel", helper.phoneName)

        val client = HelperClient.connect("127.0.0.1", helper.port, paired, store)
        assertTrue("shortcuts" in client.features)
        val shortcuts = client.shortcutsJson()
        assertTrue(shortcuts.has("AppleSymbolicHotKeys"))
        assertEquals("Built-in", client.displays().single().name)
        assertEquals(2, client.spaces().single().spaces.size)
        try {
            client.switchSpace(3)
            fail("expected unsupported")
        } catch (expected: HelperException.Unsupported) {
        }
        val event = async(start = CoroutineStart.UNDISPATCHED) { client.events.first() }
        assertTrue(client.watchFocus())
        assertEquals(HelperEvent.Focus(HelperFocus(true, false, "AXTextArea", null, HelperRect(10.0, 20.0, 300.0, 40.0), null)), withTimeout(2_000) { event.await() })
        client.close()
        assertFalse(client.isOpen)
        try {
            client.displays()
            fail("expected closed")
        } catch (expected: HelperException.Closed) {
        }
    }

    @Test
    fun anotherHelperThanTheExpectedOneIsNotSaved() = runBlocking {
        try {
            HelperPairing.pair("127.0.0.1", helper.port, "246810", "Pixel", store, "0".repeat(32))
            fail("expected not authenticated")
        } catch (expected: HelperException.NotAuthenticated) {
        }
        assertTrue(store.helpers().isEmpty())
    }

    /** Anyone can print a code with the ID of a known helper, and addresses of their own. */
    @Test
    fun aCodeThatCannotPairLeavesAKnownMacAlone() = runBlocking {
        HelperPairing.pair("127.0.0.1", helper.port, "246810", "Pixel", store, helper.id)
        val mac = SavedMac(name = "Coso", host = "192.168.1.73", username = "seb", helperId = helper.id)
        val code = MacCode("Coso", "seb", helper.id, "246810", listOf(MacAddress("127.0.0.1", false), MacAddress("100.64.0.9", true)), null)
        FakeHelper(code = "246810").use { other ->
            assertEquals("nobody there has the key", ScannedMac(mac, null), addScanned(code, listOf(mac), "Pixel", store, listOf(other.port)))
        }
        assertEquals(listOf(helper.id), store.helpers().map { it.id })
        // The helper itself proves who it is with its key, also when the code is too old.
        val right = addScanned(code.copy(pairingCode = "000000"), listOf(mac), "Pixel", store, listOf(helper.port))
        assertEquals(null, right.problem)
        assertEquals(code.addresses, right.mac.otherAddresses)
    }

    @Test
    fun anUnknownPhoneIsToldToPairAgain() = runBlocking {
        val key = P256.encode(helper.identity.public as ECPublicKey)
        try {
            HelperClient.connect("127.0.0.1", helper.port, PairedHelper(KeySchedule.keyId(key), key, "Coso", "seb"), store)
            fail("expected not paired")
        } catch (expected: HelperException.NotPaired) {
        }
    }

    @Test
    fun aHelperWithAnotherKeyIsNotTrusted() = runBlocking {
        val paired = HelperPairing.pair("127.0.0.1", helper.port, "246810", "Pixel", store, helper.id)
        val impostorKey = P256.encode(P256.generate().public as ECPublicKey)
        try {
            HelperClient.connect("127.0.0.1", helper.port, PairedHelper(paired.id, impostorKey, "Coso", "seb"), store)
            fail("expected not authenticated")
        } catch (expected: HelperException.NotAuthenticated) {
        }
    }

    @Test
    fun anUpdateArrivesWholeAndARefusalIsPassedOn() = runBlocking {
        val client = HelperClient.connect("127.0.0.1", helper.port, HelperPairing.pair("127.0.0.1", helper.port, "246810", "Pixel", store, helper.id), store)
        assertEquals("0.1.0", client.version)
        val zip = ByteArray(700_001) { (it * 31).toByte() }
        val progress = mutableListOf<Float>()
        try {
            client.update(zip) { progress += it }
            fail("expected a refusal")
        } catch (expected: HelperException.Remote) {
            assertTrue(expected.message.orEmpty().contains("not newer"))
        }
        assertTrue(zip.contentEquals(helper.update))
        assertEquals(java.security.MessageDigest.getInstance("SHA-256").digest(zip).joinToString("") { "%02x".format(it) }, helper.updateDigest)
        assertEquals(3, progress.size)
        assertEquals(1f, progress.last())
        client.close()
    }
}
