// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.AEADBadTagException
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
 *
 * The key for the tailnet ([tailnetKey]) is kept in the same way, always with [Lock.NONE].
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

    fun hasPassword(macId: String): Boolean = lockOf(macId) != null

    /** Which key sealed the saved password, or null when there is none (or it is in a format this version cannot read). */
    fun lockOf(macId: String): Lock? = entry(macId)?.lock

    /** Saves a password that opens without asking. Returns false (and saves nothing) if the Keystore failed. */
    fun storePassword(mac: SavedMac, password: String): Boolean = store(mac.id, binding(mac), password)

    private fun store(id: String, binding: ByteArray, secret: String): Boolean = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(Lock.NONE))
        seal(id, binding, Lock.NONE, cipher, secret)
        true
    } catch (error: Exception) {
        if (error is KeyPermanentlyInvalidatedException) dropKey(Lock.NONE)
        Log.w(TAG, "a secret could not be saved", error)
        false
    }

    /** A password that opens without asking, or null when there is none, it needs the user, or the Keystore failed. */
    fun password(mac: SavedMac): String? {
        val entry = entry(mac.id)?.takeIf { it.lock == Lock.NONE } ?: return null
        val password = open(mac.id, binding(mac), entry)
        // Passwords saved before they were bound to the Mac's address move to the bound format.
        if (password != null && !entry.bound) storePassword(mac, password)
        return password
    }

    /** A cipher to confirm with the user, then pass to [storePassword] with that cipher. */
    fun cipherToSeal(): Cipher? = try {
        Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key(Lock.USER)) }
    } catch (error: KeyPermanentlyInvalidatedException) {
        // A new fingerprint or a removed screen lock retires the key. Make a fresh one.
        dropKey(Lock.USER)
        runCatching { Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key(Lock.USER)) } }
            .onFailure { Log.w(TAG, "the user-confirmed key is not available", it) }
            .getOrNull()
    } catch (error: Exception) {
        Log.w(TAG, "the user-confirmed key is not available", error)
        null
    }

    /** Saves a password with a cipher the user confirmed (see [cipherToSeal]). Returns false if it failed. */
    fun storePassword(mac: SavedMac, password: String, confirmed: Cipher): Boolean = try {
        seal(mac.id, binding(mac), Lock.USER, confirmed, password)
        true
    } catch (error: Exception) {
        Log.w(TAG, "the password could not be saved", error)
        false
    }

    /** A cipher to confirm with the user before [password] with that cipher can open [mac]'s password. */
    fun cipherToOpen(mac: SavedMac): Cipher? {
        val entry = entry(mac.id)?.takeIf { it.lock == Lock.USER } ?: return null
        return try {
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key(Lock.USER), GCMParameterSpec(TAG_BITS, entry.sealed, 0, IV_LENGTH))
            }
        } catch (error: KeyPermanentlyInvalidatedException) {
            // The key was retired (a new fingerprint, or the screen lock was removed): every password it sealed is lost.
            Log.w(TAG, "the user-confirmed key was retired; its passwords can no longer be opened", error)
            dropKey(Lock.USER)
            null
        } catch (error: Exception) {
            // Anything else may pass (for example a busy Keystore): keep the password and let the user sign in this time.
            Log.w(TAG, "a saved password could not be opened this time", error)
            null
        }
    }

    /** Opens a [Lock.USER] password with the cipher the user confirmed. */
    fun password(mac: SavedMac, confirmed: Cipher): String? {
        val entry = entry(mac.id)?.takeIf { it.lock == Lock.USER } ?: return null
        return open(mac.id, binding(mac), entry, confirmed)
    }

    fun forget(macId: String) {
        preferences.edit().remove(macId).apply()
    }

    /** Forgets the passwords of all Macs. The key for the tailnet stays. */
    fun forgetAll() {
        val editor = preferences.edit()
        preferences.all.keys.filter { it != TAILNET }.forEach(editor::remove)
        editor.apply()
    }

    /** The key that reads the list of devices in the user's tailnet. It opens no Mac, so it needs no confirmation. */
    val tailnetKey = object : TailnetKeyStore {
        override fun hasKey(): Boolean = entry(TAILNET) != null

        override fun key(): String? = entry(TAILNET)?.let { open(TAILNET, TAILNET.toByteArray(), it) }

        override fun save(key: String): Boolean = store(TAILNET, TAILNET.toByteArray(), key)

        override fun forget() = this@CredentialVault.forget(TAILNET)
    }

    /** A saved value: `<tag>2:<base64 iv+ciphertext>` bound to the Mac's address, or `<tag>:<...>` from before that. */
    private class Entry(val lock: Lock, val bound: Boolean, val sealed: ByteArray)

    private fun entry(macId: String): Entry? {
        val value = preferences.getString(macId, null) ?: return null
        val prefix = value.substringBefore(':', missingDelimiterValue = "")
        val lock = Lock.entries.firstOrNull { prefix == it.tag || prefix == it.tag + BOUND } ?: return null
        val sealed = runCatching { Base64.decode(value.substringAfter(':'), Base64.NO_WRAP) }.getOrNull() ?: return null
        if (sealed.size <= IV_LENGTH) return null
        return Entry(lock, bound = prefix.endsWith(BOUND), sealed)
    }

    /**
     * The password is bound to where it may be sent. Editing a saved Mac's address or port makes the
     * saved password fail to open, so it is never sent to a different machine.
     */
    private fun binding(mac: SavedMac): ByteArray = "${mac.id}\n${mac.host.lowercase()}\n${mac.port}".toByteArray(Charsets.UTF_8)

    private fun seal(id: String, binding: ByteArray, lock: Lock, cipher: Cipher, password: String) {
        cipher.updateAAD(binding)
        val sealed = cipher.iv + cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        preferences.edit().putString(id, lock.tag + BOUND + ":" + Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    /** Opens [entry] with the cipher that the user [confirmed], or with the key that needs no confirmation. */
    private fun open(id: String, binding: ByteArray, entry: Entry, confirmed: Cipher? = null): String? = try {
        val cipher = confirmed ?: Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(Lock.NONE), GCMParameterSpec(TAG_BITS, entry.sealed, 0, IV_LENGTH))
        }
        if (entry.bound) cipher.updateAAD(binding)
        String(cipher.doFinal(entry.sealed, IV_LENGTH, entry.sealed.size - IV_LENGTH), Charsets.UTF_8)
    } catch (error: AEADBadTagException) {
        // The bytes do not match this Mac (its address changed) or this key: it can never open.
        Log.w(TAG, "a saved ${entry.lock.name} password does not match this Mac any more; forgetting it", error)
        forget(id)
        null
    } catch (error: KeyPermanentlyInvalidatedException) {
        Log.w(TAG, "the ${entry.lock.name} key was retired; its passwords can no longer be opened", error)
        dropKey(entry.lock)
        null
    } catch (error: Exception) {
        // Possibly temporary (a busy Keystore, a StrongBox hiccup): keep the password for next time.
        Log.w(TAG, "a saved ${entry.lock.name} password could not be opened this time", error)
        null
    }

    /** Deletes a retired key and every password it sealed; the next use makes a fresh key. */
    private fun dropKey(lock: Lock) {
        runCatching { keyStore.deleteEntry(lock.alias) }
        val editor = preferences.edit()
        preferences.all.keys.filter { lockOf(it) == lock }.forEach(editor::remove)
        editor.apply()
    }

    /** One at a time: a second new key would replace the first, and what that sealed. */
    @Synchronized
    private fun key(lock: Lock): SecretKey {
        (keyStore.getKey(lock.alias, null) as? SecretKey)?.let { return it }
        // StrongBox first; a phone without it uses the Keystore's ordinary secure hardware.
        return try {
            generate(lock, strongBox = true)
        } catch (error: Exception) {
            // StrongBoxUnavailableException, or a StrongBox chip that fails in other ways (ProviderException).
            if (error !is StrongBoxUnavailableException) Log.w(TAG, "StrongBox failed; using the ordinary Keystore", error)
            runCatching { keyStore.deleteEntry(lock.alias) }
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
        /** Marks values bound to the Mac's address (see [binding]). */
        const val BOUND = "2"
        /** Where the key for the tailnet is. The other entries have the ID of a Mac, which is a UUID. */
        const val TAILNET = "tailnet"
    }
}
