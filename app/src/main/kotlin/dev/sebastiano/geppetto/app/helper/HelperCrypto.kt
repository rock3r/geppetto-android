// SPDX-License-Identifier: Apache-2.0
// Framing, key derivation (HKDF-SHA256, RFC 5869), frame encryption (AES-256-GCM) and P-256 keys
// for the Geppetto Helper connection. Must give the same bytes as mac-helper/Sources/HelperCore;
// InteropVectorsTest checks that. See docs/HELPER.md.
package dev.sebastiano.geppetto.app.helper

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Frames: a 32-bit big-endian length, then the payload. */
internal object HelperFraming {
    /** The largest payload, including the 16-byte tag of an encrypted frame. */
    const val MAX_PAYLOAD = 1 shl 20

    fun encode(payload: ByteArray): ByteArray {
        require(payload.size <= MAX_PAYLOAD) { "frame too large" }
        val out = ByteArray(4 + payload.size)
        val length = payload.size
        out[0] = (length ushr 24).toByte()
        out[1] = (length ushr 16).toByte()
        out[2] = (length ushr 8).toByte()
        out[3] = length.toByte()
        payload.copyInto(out, 4)
        return out
    }

    /** The next frame's payload, or `null` if the stream ended cleanly between frames. */
    fun read(input: InputStream): ByteArray? {
        val header = ByteArray(4)
        var read = 0
        while (read < 4) {
            val count = input.read(header, read, 4 - read)
            if (count < 0) {
                if (read == 0) return null
                throw EOFException("connection closed inside a frame header")
            }
            read += count
        }
        val length = (header[0].toInt() and 0xff shl 24) or (header[1].toInt() and 0xff shl 16) or
            (header[2].toInt() and 0xff shl 8) or (header[3].toInt() and 0xff)
        if (length < 0 || length > MAX_PAYLOAD) throw HelperException.Protocol("frame of $length bytes is too large")
        val payload = ByteArray(length)
        var filled = 0
        while (filled < length) {
            val count = input.read(payload, filled, length - filled)
            if (count < 0) throw EOFException("connection closed inside a frame")
            filled += count
        }
        return payload
    }
}

/**
 * Seals or opens one direction's frames with AES-256-GCM. The nonce is 4 zero bytes and a 64-bit
 * big-endian counter that starts at 0 and goes up by one per frame, so a nonce is never reused
 * under a key. Each direction has its own key.
 */
internal class FrameCipher(key: ByteArray) {
    private val key = SecretKeySpec(key.also { require(it.size == 32) }, "AES")

    /** The next frame's counter, as an unsigned 64-bit value. */
    var counter: ULong = 0uL
        private set

    fun seal(plaintext: ByteArray): ByteArray {
        if (counter == ULong.MAX_VALUE) throw HelperException.Protocol("frame counter exhausted")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce(counter)))
        val sealed = cipher.doFinal(plaintext)
        counter++
        return sealed
    }

    fun open(payload: ByteArray): ByteArray {
        if (counter == ULong.MAX_VALUE) throw HelperException.Protocol("frame counter exhausted")
        if (payload.size < 16) throw HelperException.Protocol("encrypted frame too short")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce(counter)))
        val plaintext = try {
            cipher.doFinal(payload)
        } catch (error: AEADBadTagException) {
            throw HelperException.Protocol("a frame failed authentication")
        }
        counter++
        return plaintext
    }

    companion object {
        fun nonce(counter: ULong): ByteArray = ByteArray(12).also { nonce ->
            for (i in 0 until 8) nonce[4 + i] = (counter shr (56 - 8 * i)).toByte()
        }
    }
}

/** One key per direction. */
internal class ChannelKeys(val phoneToHelper: ByteArray, val helperToPhone: ByteArray)

internal object KeySchedule {
    private const val PAIRING_LABEL = "geppetto-helper/1 pairing"
    private const val PAIRING_KEYS_LABEL = "geppetto-helper/1 pairing keys"
    private const val SESSION_LABEL = "geppetto-helper/1 session"
    private const val SESSION_KEYS_LABEL = "geppetto-helper/1 session keys"

    fun sha256(vararg parts: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        for (part in parts) digest.update(part)
        return digest.digest()
    }

    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val extract = Mac.getInstance("HmacSHA256")
        extract.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = extract.doFinal(ikm)
        val expand = Mac.getInstance("HmacSHA256")
        expand.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArrayOutputStream()
        var previous = ByteArray(0)
        var index = 1
        while (out.size() < length) {
            expand.update(previous)
            expand.update(info)
            expand.update(index.toByte())
            previous = expand.doFinal()
            out.write(previous)
            index++
        }
        return out.toByteArray().copyOf(length)
    }

    /** Keys for the end of pairing, from SRP's K and the exchange that produced it. */
    fun pairing(sessionKey: ByteArray, clientPublicKey: ByteArray, serverPublicKey: ByteArray, salt: ByteArray): ChannelKeys {
        val transcript = sha256(PAIRING_LABEL.toByteArray(), clientPublicKey, serverPublicKey, salt)
        return split(hkdf(sessionKey, transcript, PAIRING_KEYS_LABEL.toByteArray(), 64))
    }

    /** The phone's side of a paired connection's key exchange (four P-256 Diffie-Hellman results). */
    fun phoneSession(
        phoneStatic: KeyPair,
        phoneEphemeral: KeyPair,
        helperStatic: ECPublicKey,
        helperEphemeral: ECPublicKey,
    ): ChannelKeys {
        val ee = P256.dh(phoneEphemeral.private, helperEphemeral)
        val es = P256.dh(phoneEphemeral.private, helperStatic)
        val se = P256.dh(phoneStatic.private, helperEphemeral)
        val ss = P256.dh(phoneStatic.private, helperStatic)
        val transcript = sha256(
            SESSION_LABEL.toByteArray(),
            P256.encode(phoneStatic.public as ECPublicKey),
            P256.encode(helperStatic),
            P256.encode(phoneEphemeral.public as ECPublicKey),
            P256.encode(helperEphemeral),
        )
        return split(hkdf(ee + es + se + ss, transcript, SESSION_KEYS_LABEL.toByteArray(), 64))
    }

    /** A public key's ID: the first 16 bytes of its SHA-256, in hex. */
    fun keyId(publicKeyX963: ByteArray): String = sha256(publicKeyX963).copyOf(16).toHex()

    private fun split(okm: ByteArray) = ChannelKeys(okm.copyOfRange(0, 32), okm.copyOfRange(32, 64))
}

/** P-256 (secp256r1) keys, with public keys in X9.63 uncompressed form (65 bytes). */
internal object P256 {
    val parameters: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").run {
            init(ECGenParameterSpec("secp256r1"))
            getParameterSpec(ECParameterSpec::class.java)
        }
    }

    fun generate(): KeyPair = KeyPairGenerator.getInstance("EC").run {
        initialize(ECGenParameterSpec("secp256r1"))
        generateKeyPair()
    }

    fun encode(key: ECPublicKey): ByteArray =
        byteArrayOf(4) + fixed(key.w.affineX) + fixed(key.w.affineY)

    /** Reads an X9.63 public key, and refuses a point that is not on the curve. */
    fun decode(bytes: ByteArray): ECPublicKey {
        if (bytes.size != 65 || bytes[0] != 4.toByte()) throw HelperException.Protocol("not an uncompressed P-256 public key")
        val x = BigInteger(1, bytes.copyOfRange(1, 33))
        val y = BigInteger(1, bytes.copyOfRange(33, 65))
        val curve = parameters.curve
        val p = (curve.field as java.security.spec.ECFieldFp).p
        if (x >= p || y >= p) throw HelperException.Protocol("P-256 coordinate out of range")
        val left = y.modPow(BigInteger.valueOf(2), p)
        val right = x.modPow(BigInteger.valueOf(3), p).add(curve.a.multiply(x)).add(curve.b).mod(p)
        if (left != right) throw HelperException.Protocol("P-256 point not on the curve")
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), parameters)) as ECPublicKey
    }

    /** A private key from its 32-byte scalar, as CryptoKit's `rawRepresentation` holds it. */
    fun privateKey(raw: ByteArray): PrivateKey =
        KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(BigInteger(1, raw), parameters))

    /** The x coordinate of the shared point, 32 bytes. */
    fun dh(privateKey: PrivateKey, publicKey: PublicKey): ByteArray = KeyAgreement.getInstance("ECDH").run {
        init(privateKey)
        doPhase(publicKey, true)
        generateSecret()
    }

    private fun fixed(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return when {
            bytes.size == 32 -> bytes
            bytes.size > 32 -> bytes.copyOfRange(bytes.size - 32, bytes.size)
            else -> ByteArray(32 - bytes.size) + bytes
        }
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

internal fun String.hexToBytes(): ByteArray {
    require(length % 2 == 0) { "odd hex length" }
    return ByteArray(length / 2) { substring(2 * it, 2 * it + 2).toInt(16).toByte() }
}
