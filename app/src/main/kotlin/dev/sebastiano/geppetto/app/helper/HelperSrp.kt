// SPDX-License-Identifier: Apache-2.0
// SRP-6a (RFC 2945, with the padding and the 2048-bit group of RFC 5054) over SHA-256: the phone's
// side of pairing with a six-digit code. Matches mac-helper/Sources/HelperCore/SRP.swift.
// BigInteger.modPow is not constant-time; every exponent is fresh for each pairing attempt.
package dev.sebastiano.geppetto.app.helper

import java.math.BigInteger
import java.security.MessageDigest

internal object Srp {
    /** RFC 5054 appendix A, the 2048-bit group, whose generator is 2. */
    val modulus = BigInteger(
        "AC6BDB41324A9A9BF166DE5E1389582FAF72B6651987EE07FC3192943DB56050" +
            "A37329CBB4A099ED8193E0757767A13DD52312AB4B03310DCD7F48A9DA04FD50" +
            "E8083969EDB767B0CF6095179A163AB3661A05FBD5FAAAE82918A9962F0B93B8" +
            "55F97993EC975EEAA80D740ADBF4FF747359D041D5C33EA71D281E446B14773B" +
            "CA97B43A23FB801676BD207A436C6481F1D2B9078717461A5B9D32E688F87748" +
            "544523B524B0D57D5EA77A2775D2ECFA032CFBDBF52FB3786160279004E57AE6" +
            "AF874E7303CE53299CCC041C7BC308D82A5698F3A8D0C38271AE35F8E9DBFBB6" +
            "94B5C803D89F7AE435DE236D525F54759B65E372FCD68EF20FA7111F9E4AFF73",
        16,
    )
    val generator: BigInteger = BigInteger.valueOf(2)
    const val LENGTH = 256
    const val IDENTITY = "geppetto"
    const val EXPONENT_LENGTH = 32

    fun pad(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return when {
            bytes.size == LENGTH -> bytes
            bytes.size > LENGTH -> bytes.copyOfRange(bytes.size - LENGTH, bytes.size)
            else -> ByteArray(LENGTH - bytes.size) + bytes
        }
    }

    fun h(vararg parts: ByteArray): ByteArray = KeySchedule.sha256(*parts)

    fun integer(bytes: ByteArray) = BigInteger(1, bytes)

    /** k = H(N | PAD(g)). */
    val multiplier: BigInteger = integer(h(pad(modulus), pad(generator)))

    /** x = H(salt | H(I | ":" | code)). */
    fun privateKey(salt: ByteArray, code: String): BigInteger =
        integer(h(salt, h("$IDENTITY:$code".toByteArray(Charsets.UTF_8))))

    fun verifier(salt: ByteArray, code: String): BigInteger = generator.modPow(privateKey(salt, code), modulus)

    /** u = H(PAD(A) | PAD(B)). */
    fun scrambler(a: BigInteger, b: BigInteger): BigInteger = integer(h(pad(a), pad(b)))

    /** M1 = H(H(N) xor H(PAD(g)) | H(I) | salt | PAD(A) | PAD(B) | K). */
    fun clientProof(salt: ByteArray, a: BigInteger, b: BigInteger, key: ByteArray): ByteArray {
        val hn = h(pad(modulus))
        val hg = h(pad(generator))
        val mixed = ByteArray(hn.size) { (hn[it].toInt() xor hg[it].toInt()).toByte() }
        return h(mixed, h(IDENTITY.toByteArray()), salt, pad(a), pad(b), key)
    }

    /** M2 = H(PAD(A) | M1 | K). */
    fun serverProof(a: BigInteger, clientProof: ByteArray, key: ByteArray): ByteArray = h(pad(a), clientProof, key)
}

/** The phone's side: it learns the code from the user. */
internal class SrpClient(private val code: String, secret: ByteArray) {
    private val a = Srp.integer(secret)
    private val publicValue: BigInteger = Srp.generator.modPow(a, Srp.modulus)

    /** A = g^a, padded to 256 bytes. */
    val publicKey: ByteArray = Srp.pad(publicValue)

    class Result(val clientProof: ByteArray, val sessionKey: ByteArray, val expectedServerProof: ByteArray) {
        fun serverProofMatches(proof: ByteArray): Boolean = MessageDigest.isEqual(proof, expectedServerProof)
    }

    fun respond(salt: ByteArray, serverPublicKey: ByteArray): Result {
        if (serverPublicKey.size > Srp.LENGTH) throw HelperException.Protocol("SRP value too long")
        val b = Srp.integer(serverPublicKey)
        if (b.signum() == 0 || b >= Srp.modulus) throw HelperException.Protocol("invalid SRP value from the helper")
        val u = Srp.scrambler(publicValue, b)
        if (u.signum() == 0) throw HelperException.Protocol("invalid SRP scrambler")
        val x = Srp.privateKey(salt, code)
        // S = (B - k·g^x)^(a + u·x)
        val base = b.subtract(Srp.multiplier.multiply(Srp.generator.modPow(x, Srp.modulus))).mod(Srp.modulus)
        val s = base.modPow(a.add(u.multiply(x)), Srp.modulus)
        val key = Srp.h(Srp.pad(s))
        val proof = Srp.clientProof(salt, publicValue, b, key)
        return Result(proof, key, Srp.serverProof(publicValue, proof, key))
    }
}
