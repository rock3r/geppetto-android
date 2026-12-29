// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import java.io.BufferedInputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPair
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/** A minimal helper, one connection at a time, for the client tests. */
internal class FakeHelper(
    private val code: String,
    address: InetAddress = InetAddress.getLoopbackAddress(),
    /** 0 for any free port. The app looks only at [HelperProbe.PORTS]. */
    port: Int = 0,
    private val version: String = "0.1.0",
    /** What it says of the name that the phone signs in with; `null` is a helper from before it could tell. For "error" it does not say. */
    private val account: String? = "same",
) : AutoCloseable {
    val identity: KeyPair = P256.generate()
    private val server = ServerSocket(port, 10, address)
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
        wire.sendSealed(send, JSONObject().put("type", "hello").put("version", 1).put("helperVersion", version)
                .put("features", JSONArray(HelperClient.FEATURES + "update" + listOfNotNull(account?.let { "account" }))))
        while (true) {
            val request = runCatching { wire.receiveSealed(receive) }.getOrNull() ?: return
            val id = request.getInt("id")
            val reply = JSONObject().put("type", "response").put("id", id)
            when (request.getString("method")) {
                "shortcuts.get" -> reply.put("result", JSONObject().put("AppleSymbolicHotKeys", JSONObject()))
                "displays.list" -> reply.put("result", JSONObject("""{"displays":[{"id":1,"name":"Built-in","frame":{"x":0,"y":0,"width":1512,"height":982}}]}"""))
                "spaces.list" -> reply.put("result", JSONObject("""{"displays":[{"display":"Main","current":1,"spaces":[{"id":1,"type":"desktop","index":1},{"id":2,"type":"desktop","index":2}]}]}"""))
                "addresses.list" -> reply.put("result", JSONObject().put("addresses", JSONArray(addresses.map { JSONObject().put("address", it).put("vpn", true) })))
                "account.check" ->
                    if (account == "error") reply.put("error", JSONObject().put("code", "internal").put("message", "no"))
                    else reply.put("result", JSONObject().put("account", account))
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

/** The helper's side of SRP, written from docs/HELPER.md, for tests only. */
internal class TestSrpServer(code: String, val salt: ByteArray, secret: ByteArray) {
    private val b = Srp.integer(secret)
    private val v = Srp.verifier(salt, code)
    private val publicValue = Srp.multiplier.multiply(v).add(Srp.generator.modPow(b, Srp.modulus)).mod(Srp.modulus)
    val publicKey: ByteArray = Srp.pad(publicValue)

    /** K and M2, or `null` for a wrong proof. */
    fun verify(clientPublicKey: ByteArray, clientProof: ByteArray): Pair<ByteArray, ByteArray>? {
        val a = Srp.integer(clientPublicKey)
        require(a.signum() != 0 && a < Srp.modulus)
        val u = Srp.scrambler(a, publicValue)
        val s = a.multiply(v.modPow(u, Srp.modulus)).mod(Srp.modulus).modPow(b, Srp.modulus)
        val key = Srp.h(Srp.pad(s))
        val expected = Srp.clientProof(salt, a, publicValue, key)
        if (!MessageDigest.isEqual(expected, clientProof)) return null
        return key to Srp.serverProof(a, expected, key)
    }

    @Suppress("unused")
    fun verifier(): BigInteger = v
}
