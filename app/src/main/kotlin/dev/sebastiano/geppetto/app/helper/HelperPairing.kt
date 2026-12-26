// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONObject

/**
 * Pairs this phone with a helper, from the six-digit code the helper shows in its menu.
 *
 * SRP-6a proves to both sides that they used the same code without sending it. Then each side
 * sends its long-term P-256 public key, encrypted under keys derived from the SRP result. See
 * docs/HELPER.md, "Pairing".
 */
object HelperPairing {
    const val TIMEOUT_MS = 10_000

    /**
     * Returns the paired helper, already saved in [store]. Nothing is saved unless it is the helper with
     * [expectedId]. Throws [HelperException.WrongCode],
     * [HelperException.PairingClosed], [HelperException.Busy], [HelperException.NotAuthenticated],
     * or an I/O exception.
     */
    suspend fun pair(
        host: String,
        port: Int,
        code: String,
        phoneName: String,
        store: HelperPairingStore,
        expectedId: String,
        random: SecureRandom = SecureRandom(),
    ): PairedHelper = runInterruptible(Dispatchers.IO) {
        require(code.length == 6 && code.all { it in '0'..'9' }) { "the code has six digits" }
        val identity = store.identity()
        val greeting = greetHelper(host, port, TIMEOUT_MS, JSONObject().put("type", "pair.start").put("version", HelperClient.PROTOCOL_VERSION))
        greeting.socket.use {
            val wire = greeting.wire
            val challenge = greeting.reply.also(::throwIfError)
            if (challenge.optString("type") != "pair.challenge") throw HelperException.Protocol("expected pair.challenge")
            val salt = challenge.bytes("salt")
            val serverPublicKey = challenge.bytes("B")

            val client = SrpClient(code, ByteArray(Srp.EXPONENT_LENGTH).also(random::nextBytes))
            val result = client.respond(salt, serverPublicKey)
            wire.send(JSONObject().put("type", "pair.proof").put("A", client.publicKey.base64()).put("M1", result.clientProof.base64()))
            val confirm = wire.receive().also(::throwIfError)
            if (confirm.optString("type") != "pair.confirm") throw HelperException.Protocol("expected pair.confirm")
            if (!result.serverProofMatches(confirm.bytes("M2"))) {
                throw HelperException.NotAuthenticated("the helper did not prove that it knows the code")
            }

            val keys = KeySchedule.pairing(result.sessionKey, client.publicKey, serverPublicKey, salt)
            val send = FrameCipher(keys.phoneToHelper)
            val receive = FrameCipher(keys.helperToPhone)
            wire.sendSealed(send, JSONObject().put("type", "pair.identity").put("publicKey", identity.publicKey.base64()).put("name", phoneName))
            val reply = wire.receiveSealed(receive)
            if (reply.optString("type") != "pair.identity") throw HelperException.Protocol("expected pair.identity")
            val helperKey = reply.bytes("publicKey")
            P256.decode(helperKey)
            val id = KeySchedule.keyId(helperKey)
            if (reply.optString("helperId") != id) throw HelperException.Protocol("helper ID does not match its key")
            if (id != expectedId) throw HelperException.NotAuthenticated("another helper answered")
            val helper = PairedHelper(id, helperKey, reply.optString("computer"), reply.optString("user"))
            store.save(helper)
            helper
        }
    }

    private fun throwIfError(message: JSONObject) {
        if (message.optString("type") != "error") return
        val code = message.optString("code")
        throw when (code) {
            "wrong-code" -> HelperException.WrongCode(message.optInt("triesLeft", 0))
            "pairing-closed" -> HelperException.PairingClosed()
            "busy" -> HelperException.Busy()
            "unknown-phone" -> HelperException.NotPaired()
            else -> HelperException.Remote(code, message.optString("message"))
        }
    }

    internal fun throwIfErrorMessage(message: JSONObject) = throwIfError(message)
}

/** JSON frames over a stream: plain before the handshake ends, sealed after. Not thread-safe. */
internal class PlainWire(private val input: InputStream, private val output: OutputStream) {
    fun send(message: JSONObject) {
        output.write(HelperFraming.encode(message.toString().toByteArray(Charsets.UTF_8)))
        output.flush()
    }

    fun receive(): JSONObject {
        val payload = HelperFraming.read(input) ?: throw HelperException.Closed()
        return parse(payload)
    }

    fun sendSealed(cipher: FrameCipher, message: JSONObject) {
        output.write(HelperFraming.encode(cipher.seal(message.toString().toByteArray(Charsets.UTF_8))))
        output.flush()
    }

    fun receiveSealed(cipher: FrameCipher): JSONObject {
        val payload = HelperFraming.read(input) ?: throw HelperException.Closed()
        return parse(cipher.open(payload))
    }

    companion object {
        fun parse(payload: ByteArray): JSONObject = try {
            JSONObject(String(payload, Charsets.UTF_8))
        } catch (error: org.json.JSONException) {
            throw HelperException.Protocol("a message is not a JSON object")
        }
    }
}

internal fun ByteArray.base64(): String = Base64.getEncoder().encodeToString(this)

internal fun JSONObject.bytes(key: String): ByteArray {
    val text = optString(key)
    if (text.isEmpty()) throw HelperException.Protocol("missing $key")
    return try {
        Base64.getDecoder().decode(text)
    } catch (error: IllegalArgumentException) {
        throw HelperException.Protocol("invalid $key")
    }
}
