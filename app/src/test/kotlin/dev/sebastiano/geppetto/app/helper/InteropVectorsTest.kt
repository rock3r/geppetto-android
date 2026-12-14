// SPDX-License-Identifier: Apache-2.0
// Checks the Android client against the vectors the Swift helper's tests also check
// (mac-helper/Tests/HelperCoreTests/InteropVectorTests.swift): same inputs, same bytes.
package dev.sebastiano.geppetto.app.helper

import java.io.ByteArrayInputStream
import java.security.KeyPair
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class InteropVectorsTest {
    private val v = SharedVectors

    @Test
    fun srpClientGivesTheHelpersNumbers() {
        val client = SrpClient(v["srp.code"], v.bytes("srp.a"))
        assertEquals(v["srp.A"], client.publicKey.toHex())
        val result = client.respond(v.bytes("srp.salt"), v.bytes("srp.B"))
        assertEquals(v["srp.K"], result.sessionKey.toHex())
        assertEquals(v["srp.M1"], result.clientProof.toHex())
        assertEquals(v["srp.M2"], result.expectedServerProof.toHex())
        assertEquals(v["srp.v"], Srp.pad(Srp.verifier(v.bytes("srp.salt"), v["srp.code"])).toHex())
    }

    @Test
    fun srpServerSideComputesTheSameBAndAcceptsTheProof() {
        val server = TestSrpServer(v["srp.code"], v.bytes("srp.salt"), v.bytes("srp.b"))
        assertEquals(v["srp.B"], server.publicKey.toHex())
        val (key, proof) = server.verify(v.bytes("srp.A"), v.bytes("srp.M1"))!!
        assertEquals(v["srp.K"], key.toHex())
        assertEquals(v["srp.M2"], proof.toHex())
    }

    @Test
    fun pairingKeysMatch() {
        val keys = KeySchedule.pairing(v.bytes("srp.K"), v.bytes("srp.A"), v.bytes("srp.B"), v.bytes("srp.salt"))
        assertEquals(v["pairing.phoneToHelper"], keys.phoneToHelper.toHex())
        assertEquals(v["pairing.helperToPhone"], keys.helperToPhone.toHex())
    }

    private fun keyPair(name: String): KeyPair {
        val public = P256.decode(v.bytes("session.$name.public"))
        assertEquals(v["session.$name.public"], P256.encode(public).toHex())
        return KeyPair(public, P256.privateKey(v.bytes("session.$name.private")))
    }

    @Test
    fun sessionKeysAndKeyIdsMatch() {
        val keys = KeySchedule.phoneSession(
            phoneStatic = keyPair("phoneStatic"),
            phoneEphemeral = keyPair("phoneEphemeral"),
            helperStatic = P256.decode(v.bytes("session.helperStatic.public")),
            helperEphemeral = P256.decode(v.bytes("session.helperEphemeral.public")),
        )
        assertEquals(v["session.phoneToHelper"], keys.phoneToHelper.toHex())
        assertEquals(v["session.helperToPhone"], keys.helperToPhone.toHex())
        assertEquals(v["session.phoneId"], KeySchedule.keyId(v.bytes("session.phoneStatic.public")))
        assertEquals(v["session.helperId"], KeySchedule.keyId(v.bytes("session.helperStatic.public")))
    }

    @Test
    fun sealedFramesMatchByteForByte() {
        val sender = FrameCipher(v.bytes("session.phoneToHelper"))
        val receiver = FrameCipher(v.bytes("session.phoneToHelper"))
        for (index in 0..1) {
            val plaintext = v["frame.$index.plaintext"].toByteArray(Charsets.UTF_8)
            val wire = HelperFraming.encode(sender.seal(plaintext))
            assertEquals(v["frame.$index.wire"], wire.toHex())
            val payload = HelperFraming.read(ByteArrayInputStream(v.bytes("frame.$index.wire")))!!
            assertArrayEquals(plaintext, receiver.open(payload))
        }
    }
}
