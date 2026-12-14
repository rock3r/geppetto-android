// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import java.io.File
import java.math.BigInteger
import java.security.MessageDigest
import org.json.JSONObject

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

/** mac-helper/TestVectors/interop.json, found from the module directory or the repository root. */
internal object SharedVectors {
    val file: File? by lazy {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "mac-helper/TestVectors/interop.json")
            if (candidate.isFile) return@lazy candidate
            dir = dir.parentFile
        }
        null
    }

    val values: Map<String, String> by lazy {
        val json = JSONObject(checkNotNull(file) { "mac-helper/TestVectors/interop.json not found" }.readText())
        json.keys().asSequence().associateWith { json.getString(it) }
    }

    operator fun get(key: String): String = checkNotNull(values[key]) { "no vector $key" }

    fun bytes(key: String): ByteArray = get(key).hexToBytes()
}
