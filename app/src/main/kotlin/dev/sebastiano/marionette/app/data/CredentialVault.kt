// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.marionette.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores Mac passwords only when the user asks to remember them. Each password is encrypted with
 * AES-GCM under a key that lives in the Android Keystore and never leaves it. The app's backups are
 * off (`allowBackup="false"`), and the encrypted values are useless without this device's key.
 */
class CredentialVault(context: Context) {
    private val preferences = context.getSharedPreferences("vault", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    fun hasPassword(macId: String): Boolean = preferences.contains(macId)

    fun storePassword(macId: String, password: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.iv + cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        preferences.edit().putString(macId, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    fun password(macId: String): String? {
        val encoded = preferences.getString(macId, null) ?: return null
        return try {
            val sealed = Base64.decode(encoded, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_LENGTH))
            String(cipher.doFinal(sealed, IV_LENGTH, sealed.size - IV_LENGTH), Charsets.UTF_8)
        } catch (_: Exception) {
            // The key was lost (for example, the screen lock was removed). Forget the value.
            forget(macId)
            null
        }
    }

    fun forget(macId: String) {
        preferences.edit().remove(macId).apply()
    }

    private companion object {
        const val KEY_ALIAS = "mac-passwords"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
    }
}
