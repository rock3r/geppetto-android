// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.data.MacAddress
import dev.sebastiano.geppetto.app.data.MacCode
import dev.sebastiano.geppetto.app.data.SavedMac
import java.io.BufferedInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.KeyPair
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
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

/** A minimal helper, one connection at a time, for the client tests. */
internal class FakeHelper(private val code: String) : AutoCloseable {
    val identity: KeyPair = P256.generate()
    private val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
    val port: Int = server.localPort
    val id: String = KeySchedule.keyId(P256.encode(identity.public as ECPublicKey))
    private var tries = 3
    private val phones = mutableMapOf<String, ByteArray>()
    /** What it says its Mac's addresses are. */
    @Volatile var addresses = listOf("127.0.0.1")
    @Volatile var phoneName: String? = null
    @Volatile var update = ByteArray(0)
    @Volatile var updateDigest = ""
    private val random = SecureRandom()

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                runCatching { socket.use(::serve) }
            }
        }
    }

    override fun close() = server.close()

    private fun serve(socket: Socket) {
        val wire = PlainWire(BufferedInputStream(socket.getInputStream()), socket.getOutputStream())
        val start = wire.receive()
        when (start.getString("type")) {
            "who" -> {
                wire.send(JSONObject().put("type", "helper").put("version", 1).put("id", id).put("pairing", true).put("sameUser", true))
            }
            "pair.start" -> pair(wire)
            "session.start" -> session(wire, start)
        }
    }

    private fun pair(wire: PlainWire) {
        val srp = TestSrpServer(code, ByteArray(16).also(random::nextBytes), ByteArray(32).also(random::nextBytes))
        wire.send(JSONObject().put("type", "pair.challenge").put("salt", srp.salt.base64()).put("B", srp.publicKey.base64()))
        val proof = wire.receive()
        val a = proof.bytes("A")
        val result = srp.verify(a, proof.bytes("M1"))
        if (result == null) {
            tries--
            wire.send(JSONObject().put("type", "error").put("code", "wrong-code").put("message", "no").put("triesLeft", tries))
            return
        }
        wire.send(JSONObject().put("type", "pair.confirm").put("M2", result.second.base64()))
        val keys = KeySchedule.pairing(result.first, Srp.pad(Srp.integer(a)), srp.publicKey, srp.salt)
        val identityMessage = wire.receiveSealed(FrameCipher(keys.phoneToHelper))
        val phoneKey = identityMessage.bytes("publicKey")
        phones[KeySchedule.keyId(phoneKey)] = phoneKey
        phoneName = identityMessage.getString("name")
        val helperKey = P256.encode(identity.public as ECPublicKey)
        wire.sendSealed(
            FrameCipher(keys.helperToPhone),
            JSONObject().put("type", "pair.identity").put("publicKey", helperKey.base64()).put("helperId", KeySchedule.keyId(helperKey))
                .put("computer", "Coso").put("user", "seb"),
        )
    }

    private fun session(wire: PlainWire, start: JSONObject) {
        val phoneKey = phones[start.getString("phoneId")]
        if (phoneKey == null) {
            wire.send(JSONObject().put("type", "error").put("code", "unknown-phone").put("message", "no"))
            return
        }
        val phoneStatic = P256.decode(phoneKey)
        val phoneEphemeral = P256.decode(start.bytes("ephemeral"))
        val ephemeral = P256.generate()
        wire.send(JSONObject().put("type", "session.accept").put("ephemeral", P256.encode(ephemeral.public as ECPublicKey).base64()))
        val transcript = KeySchedule.sha256(
            "geppetto-helper/1 session".toByteArray(), phoneKey, P256.encode(identity.public as ECPublicKey),
            P256.encode(phoneEphemeral), P256.encode(ephemeral.public as ECPublicKey),
        )
        val ikm = P256.dh(ephemeral.private, phoneEphemeral) + P256.dh(identity.private, phoneEphemeral) +
            P256.dh(ephemeral.private, phoneStatic) + P256.dh(identity.private, phoneStatic)
        val okm = KeySchedule.hkdf(ikm, transcript, "geppetto-helper/1 session keys".toByteArray(), 64)
        val receive = FrameCipher(okm.copyOfRange(0, 32))
        val send = FrameCipher(okm.copyOfRange(32, 64))
        val hello = try {
            wire.receiveSealed(receive)
        } catch (error: HelperException.Protocol) {
            return // a phone without the paired key: close without an answer
        }
        check(hello.getString("type") == "hello")
        wire.sendSealed(send, JSONObject().put("type", "hello").put("version", 1).put("helperVersion", "0.1.0")
                .put("features", JSONArray(HelperClient.FEATURES + "update")))
        while (true) {
            val request = runCatching { wire.receiveSealed(receive) }.getOrNull() ?: return
            val id = request.getInt("id")
            val reply = JSONObject().put("type", "response").put("id", id)
            when (request.getString("method")) {
                "shortcuts.get" -> reply.put("result", JSONObject().put("AppleSymbolicHotKeys", JSONObject()))
                "displays.list" -> reply.put("result", JSONObject("""{"displays":[{"id":1,"name":"Built-in","frame":{"x":0,"y":0,"width":1512,"height":982}}]}"""))
                "spaces.list" -> reply.put("result", JSONObject("""{"displays":[{"display":"Main","current":1,"spaces":[{"id":1,"type":"desktop","index":1},{"id":2,"type":"desktop","index":2}]}]}"""))
                "addresses.list" -> reply.put("result", JSONObject().put("addresses", JSONArray(addresses.map { JSONObject().put("address", it).put("vpn", true) })))
                "focus.watch" -> reply.put("result", JSONObject().put("active", true))
                "update.begin" -> {
                    update = ByteArray(0)
                    updateDigest = request.getJSONObject("params").getString("sha256")
                    reply.put("result", JSONObject())
                }
                "update.data" -> {
                    val params = request.getJSONObject("params")
                    check(params.getInt("offset") == update.size)
                    update += params.bytes("data")
                    reply.put("result", JSONObject())
                }
                "update.install" -> reply.put("error", JSONObject().put("code", "update-refused").put("message", "not newer"))
                else -> reply.put("error", JSONObject().put("code", "unsupported").put("message", "not in version 1"))
            }
            wire.sendSealed(send, reply)
            if (request.getString("method") == "focus.watch") {
                wire.sendSealed(
                    send,
                    JSONObject().put("type", "event").put("event", "focus")
                        .put("data", JSONObject("""{"focused":true,"secure":false,"role":"AXTextArea","frame":{"x":10,"y":20,"width":300,"height":40}}""")),
                )
            }
        }
    }
}
