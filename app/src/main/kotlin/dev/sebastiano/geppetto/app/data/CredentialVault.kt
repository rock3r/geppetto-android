// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores Mac passwords only when the user asks to remember them.
 *
 * The Android Keystore holds keys, not data, so each password is encrypted with AES-GCM under a
 * Keystore key, and only the encrypted bytes are written to this app's private storage. The keys
 * never leave the Keystore. They are made in StrongBox (a separate security chip) where the phone
 * has one, and work only while the phone is unlocked. The encrypted file is left out of backups and
 * device transfers (`res/xml/data_extraction_rules.xml`); it is useless without this phone's keys.
 *
 * There are two keys. [Lock.NONE] passwords open without asking. [Lock.USER] passwords are sealed
 * with a key that works only after the user confirms with a fingerprint, face or screen lock, once
 * per use: the app asks with a [Cipher] from [cipherToSeal] or [cipherToOpen].
 */
class CredentialVault(context: Context) {
    enum class Lock(val tag: String, val alias: String) {
        NONE("p", "mac-passwords-v2"),
        USER("u", "mac-passwords-user"),
    }

    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val keyStore: KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    init {
        // The first version's key was neither in StrongBox nor tied to an unlocked phone. Its
        // passwords cannot move to the new key without being opened, so they are dropped once.
        if (keyStore.containsAlias(OLD_ALIAS)) {
            keyStore.deleteEntry(OLD_ALIAS)
            preferences.edit().clear().apply()
        }
    }

    fun hasPassword(macId: String): Boolean = preferences.contains(macId)

    /** Which key sealed the saved password, or null when there is none. */
    fun lockOf(macId: String): Lock? {
        val value = preferences.getString(macId, null) ?: return null
        return Lock.entries.firstOrNull { value.startsWith(it.tag + ":") }
    }

    /** Saves a password that opens without asking. */
    fun storePassword(macId: String, password: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(Lock.NONE))
        seal(macId, Lock.NONE, cipher, password)
    }

    /** A password that opens without asking, or null when there is none or it needs the user. */
    fun password(macId: String): String? {
        if (lockOf(macId) != Lock.NONE) return null
        return open(macId, Lock.NONE) { cipher, spec -> cipher.init(Cipher.DECRYPT_MODE, key(Lock.NONE), spec); cipher }
    }

    /** A cipher to confirm with the user, then pass to [storePassword] with that cipher. */
    fun cipherToSeal(): Cipher? = try {
        Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key(Lock.USER)) }
    } catch (error: Exception) {
        Log.w(TAG, "the user-confirmed key is not available", error)
        null
    }

    /** Saves a password with a cipher the user confirmed (see [cipherToSeal]). */
    fun storePassword(macId: String, password: String, confirmed: Cipher) = seal(macId, Lock.USER, confirmed, password)

    /** A cipher to confirm with the user before [password] with that cipher can open [macId]'s password. */
    fun cipherToOpen(macId: String): Cipher? {
        if (lockOf(macId) != Lock.USER) return null
        val sealed = sealedBytes(macId) ?: return null
        return try {
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key(Lock.USER), GCMParameterSpec(TAG_BITS, sealed, 0, IV_LENGTH))
            }
        } catch (error: Exception) {
            // The key is gone (for example, the screen lock was removed): the password cannot open.
            Log.w(TAG, "a saved password can no longer be opened", error)
            forget(macId)
            null
        }
    }

    /** Opens a [Lock.USER] password with the cipher the user confirmed. */
    fun password(macId: String, confirmed: Cipher): String? = open(macId, Lock.USER) { _, _ -> confirmed }

    fun forget(macId: String) {
        preferences.edit().remove(macId).apply()
    }

    fun forgetAll() {
        preferences.edit().clear().apply()
    }

    private fun seal(macId: String, lock: Lock, cipher: Cipher, password: String) {
        val sealed = cipher.iv + cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        preferences.edit().putString(macId, lock.tag + ":" + Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    private fun sealedBytes(macId: String): ByteArray? {
        val value = preferences.getString(macId, null) ?: return null
        return runCatching { Base64.decode(value.substringAfter(':'), Base64.NO_WRAP) }.getOrNull()
    }

    private fun open(macId: String, lock: Lock, cipherFor: (Cipher, GCMParameterSpec) -> Cipher): String? {
        val sealed = sealedBytes(macId) ?: return null
        return try {
            val cipher = cipherFor(Cipher.getInstance(TRANSFORMATION), GCMParameterSpec(TAG_BITS, sealed, 0, IV_LENGTH))
            String(cipher.doFinal(sealed, IV_LENGTH, sealed.size - IV_LENGTH), Charsets.UTF_8)
        } catch (error: Exception) {
            Log.w(TAG, "a saved ${lock.name} password could not be opened; forgetting it", error)
            forget(macId)
            null
        }
    }

    private fun key(lock: Lock): SecretKey {
        (keyStore.getKey(lock.alias, null) as? SecretKey)?.let { return it }
        // StrongBox first; a phone without it uses the Keystore's ordinary secure hardware.
        return try {
            generate(lock, strongBox = true)
        } catch (_: StrongBoxUnavailableException) {
            generate(lock, strongBox = false)
        }
    }

    private fun generate(lock: Lock, strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(lock.alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setIsStrongBoxBacked(strongBox)
            // A screen-sharing app has nothing to do while the phone is locked.
            .setUnlockedDeviceRequired(true)
        if (lock == Lock.USER) {
            spec.setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(spec.build())
        Log.i(TAG, "made the ${lock.name} key${if (strongBox) " in StrongBox" else ""}")
        return generator.generateKey()
    }

    private companion object {
        const val TAG = "CredentialVault"
        const val FILE = "vault"
        const val KEYSTORE = "AndroidKeyStore"
        const val OLD_ALIAS = "mac-passwords"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_BITS = 128
    }
}
