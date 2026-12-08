// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.maclist

import android.app.Activity
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.util.Log
import dev.sebastiano.geppetto.app.data.AppSettings
import javax.crypto.Cipher

/**
 * Asks the user to confirm with a fingerprint, face or screen lock, which unlocks [cipher] for one use.
 * Calls [onDone] with the unlocked cipher, or with null if the user cancelled or the check failed.
 */
fun Activity.confirmWithUser(title: String, cipher: Cipher, onDone: (Cipher?) -> Unit) {
    val prompt = BiometricPrompt.Builder(this)
        .setTitle(title)
        .setAllowedAuthenticators(AppSettings.USER_CHECKS)
        .build()
    prompt.authenticate(
        BiometricPrompt.CryptoObject(cipher),
        CancellationSignal(),
        mainExecutor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onDone(result.cryptoObject?.cipher)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                Log.i("ConfirmWithUser", "not confirmed: $errString ($errorCode)")
                onDone(null)
            }
        },
    )
}
