// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class HelperWireTest {
    @Test
    fun framesCarryABigEndianLength() {
        assertEquals("00000003aabbcc", HelperFraming.encode("aabbcc".hexToBytes()).toHex())
        val input = ByteArrayInputStream(HelperFraming.encode("01".hexToBytes()) + HelperFraming.encode(ByteArray(0)))
        assertEquals("01", HelperFraming.read(input)!!.toHex())
        assertEquals("", HelperFraming.read(input)!!.toHex())
        assertNull(HelperFraming.read(input))
    }

    @Test
    fun truncatedAndOversizedFramesFail() {
        try {
            HelperFraming.read(ByteArrayInputStream("0000000501".hexToBytes()))
            fail()
        } catch (expected: EOFException) {
        }
        try {
            HelperFraming.read(ByteArrayInputStream("00100001".hexToBytes()))
            fail()
        } catch (expected: HelperException.Protocol) {
        }
    }

    @Test
    fun hkdfMatchesRfc5869Case1() {
        val okm = KeySchedule.hkdf(ByteArray(22) { 0x0b }, "000102030405060708090a0b0c".hexToBytes(), "f0f1f2f3f4f5f6f7f8f9".hexToBytes(), 42)
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865", okm.toHex())
    }

    @Test
    fun framesOpenOnlyInOrderAndUntouched() {
        val key = ByteArray(32) { it.toByte() }
        val sender = FrameCipher(key)
        val first = sender.seal("one".toByteArray())
        val second = sender.seal("one".toByteArray())
        assertNotEquals(first.toHex(), second.toHex())
        val receiver = FrameCipher(key)
        expectProtocolError { receiver.open(second) }
        assertArrayEquals("one".toByteArray(), receiver.open(first))
        val tampered = second.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        expectProtocolError { receiver.open(tampered) }
        assertArrayEquals("one".toByteArray(), receiver.open(second))
        assertEquals(2uL, receiver.counter)
    }

    @Test
    fun nonceIsZerosThenTheBigEndianCounter() {
        assertEquals("000000000000000000000000", FrameCipher.nonce(0uL).toHex())
        assertEquals("000000000102030405060708", FrameCipher.nonce(0x0102030405060708uL).toHex())
        assertEquals("00000000ffffffffffffffff", FrameCipher.nonce(ULong.MAX_VALUE).toHex())
    }

    @Test
    fun pointsOffTheCurveAreRefused() {
        val good = P256.encode(P256.generate().public as java.security.interfaces.ECPublicKey)
        assertArrayEquals(good, P256.encode(P256.decode(good)))
        val bad = good.copyOf().also { it[64] = (it[64].toInt() xor 1).toByte() }
        expectProtocolError { P256.decode(bad) }
        expectProtocolError { P256.decode(good.copyOf(33)) }
    }

    @Test
    fun srpRefusesDegenerateServerValues() {
        val client = SrpClient("123456", ByteArray(32) { 7 })
        expectProtocolError { client.respond(ByteArray(16), ByteArray(256)) }
        expectProtocolError { client.respond(ByteArray(16), Srp.pad(Srp.modulus)) }
    }

    @Test
    fun wrongCodeGivesAProofTheServerRefuses() {
        val server = TestSrpServer("111111", ByteArray(16) { 1 }, ByteArray(32) { 2 })
        val client = SrpClient("111112", ByteArray(32) { 3 })
        val result = client.respond(server.salt, server.publicKey)
        assertNull(server.verify(client.publicKey, result.clientProof))
    }

    @Test
    fun storeKeepsTheIdentityAndHelpers() {
        val dir = Files.createTempDirectory("helper-store").toFile()
        try {
            val file = File(dir, "helper-pairing.json")
            val store = HelperPairingStore(file)
            val identity = store.identity()
            val helperKey = P256.encode(P256.generate().public as java.security.interfaces.ECPublicKey)
            val helper = PairedHelper(KeySchedule.keyId(helperKey), helperKey, "Coso", "seb")
            store.save(helper)

            val reloaded = HelperPairingStore(file)
            assertEquals(identity.id, reloaded.identity().id)
            assertArrayEquals(identity.publicKey, reloaded.identity().publicKey)
            assertEquals(listOf(helper), reloaded.helpers())
            reloaded.remove(helper.id)
            assertTrue(HelperPairingStore(file).helpers().isEmpty())
            assertFalse(File(dir, "helper-pairing.json.tmp").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun modelsParseTheDocumentedShapes() {
        val displays = HelperDisplay.parseList(
            JSONObject(
                """{"displays":[{"id":1,"name":"Built-in Retina Display","uuid":"ABC","frame":{"x":0,"y":0,"width":1512,"height":982},
                "pixelWidth":3024,"pixelHeight":1964,"scale":2,"builtIn":true,"main":true,"virtual":false,"vendor":1552,"model":41007}]}""",
            ),
        )
        assertEquals(HelperDisplay(1, "Built-in Retina Display", "ABC", HelperRect(0.0, 0.0, 1512.0, 982.0), 3024, 1964, 2.0, true, true, false, 1552, 41007), displays.single())

        val spaces = HelperDisplaySpaces.parseList(
            JSONObject("""{"displays":[{"display":"Main","current":3,"spaces":[{"id":1,"uuid":"","type":"desktop","index":1},{"id":3,"uuid":"X","type":"fullscreen","index":2}]}]}"""),
        )
        assertEquals(3L, spaces.single().current)
        assertEquals(listOf(HelperSpace.Type.Desktop, HelperSpace.Type.Fullscreen), spaces.single().spaces.map { it.type })

        val focus = HelperEvent.parse("focus", JSONObject("""{"focused":true,"secure":true,"role":"AXTextField","subrole":"AXSecureTextField","frame":{"x":1,"y":2,"width":3,"height":4},"app":"com.apple.Safari"}"""))
        assertEquals(HelperEvent.Focus(HelperFocus(true, true, "AXTextField", "AXSecureTextField", HelperRect(1.0, 2.0, 3.0, 4.0), "com.apple.Safari")), focus)
        assertEquals(HelperEvent.SpacesChanged, HelperEvent.parse("spaces.changed", JSONObject()))
        assertTrue(HelperEvent.parse("later.thing", JSONObject()) is HelperEvent.Other)
    }

    private fun expectProtocolError(block: () -> Unit) {
        try {
            block()
            fail("expected a protocol error")
        } catch (expected: HelperException.Protocol) {
        }
    }
}
