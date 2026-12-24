// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import java.io.File
import java.security.KeyFactory
import java.security.KeyPair
import java.security.interfaces.ECPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** A helper this phone is paired with. */
class PairedHelper(
    /** The helper's ID: the first 16 bytes of SHA-256 of its public key, in hex. Bonjour's `id` record. */
    val id: String,
    /** The helper's static P-256 public key, X9.63 form. */
    val publicKey: ByteArray,
    val computerName: String,
    val userName: String,
) {
    override fun equals(other: Any?): Boolean =
        other is PairedHelper && id == other.id && publicKey.contentEquals(other.publicKey) &&
            computerName == other.computerName && userName == other.userName

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = "PairedHelper($id, $computerName, $userName)"
}

/** This phone's own long-term key, the same for every helper. */
class PhoneIdentity internal constructor(internal val keyPair: KeyPair) {
    val publicKey: ByteArray = P256.encode(keyPair.public as ECPublicKey)

    /** What the helper calls this phone. */
    val id: String = KeySchedule.keyId(publicKey)
}

/**
 * Keeps the phone's identity key and its paired helpers in one JSON file. On Android pass a file
 * in `Context.noBackupFilesDir`, so the private key never leaves the device in a backup. The key is
 * stored in the app's private storage, not the Android Keystore (a possible later step).
 */
class HelperPairingStore(private val file: File) {
    private var identity: PhoneIdentity? = null
    private val helpers = linkedMapOf<String, PairedHelper>()
    private var loaded = false

    @Synchronized
    fun identity(): PhoneIdentity {
        load()
        identity?.let { return it }
        val created = PhoneIdentity(P256.generate())
        identity = created
        save()
        return created
    }

    @Synchronized
    fun helpers(): List<PairedHelper> {
        load()
        return helpers.values.toList()
    }

    @Synchronized
    fun helper(id: String): PairedHelper? {
        load()
        return helpers[id]
    }

    @Synchronized
    fun save(helper: PairedHelper) {
        load()
        helpers[helper.id] = helper
        save()
    }

    /** Forgets a helper on this side. The Mac keeps the phone until it is removed in the helper's settings. */
    @Synchronized
    fun remove(id: String) {
        load()
        if (helpers.remove(id) != null) save()
    }

    private fun load() {
        if (loaded) return
        loaded = true
        if (!file.exists()) return
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        val privateText = json.optString("privateKey")
        val publicText = json.optString("publicKey")
        if (privateText.isNotEmpty() && publicText.isNotEmpty()) {
            runCatching {
                val privateKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(decode(privateText)))
                val publicKey = P256.decode(decode(publicText))
                identity = PhoneIdentity(KeyPair(publicKey, privateKey))
            }
        }
        val array = json.optJSONArray("helpers") ?: JSONArray()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val key = runCatching { decode(item.getString("publicKey")) }.getOrNull() ?: continue
            val id = KeySchedule.keyId(key)
            helpers[id] = PairedHelper(id, key, item.optString("computer"), item.optString("user"))
        }
    }

    private fun save() {
        val json = JSONObject()
        json.put("version", 1)
        identity?.let {
            json.put("privateKey", encode(it.keyPair.private.encoded))
            json.put("publicKey", encode(it.publicKey))
        }
        val array = JSONArray()
        for (helper in helpers.values) {
            array.put(JSONObject().put("publicKey", encode(helper.publicKey)).put("computer", helper.computerName).put("user", helper.userName))
        }
        json.put("helpers", array)
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, file.name + ".tmp")
        temporary.writeText(json.toString())
        if (!temporary.renameTo(file)) {
            file.writeText(json.toString())
            temporary.delete()
        }
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    private fun decode(text: String): ByteArray = Base64.getDecoder().decode(text)
}
