// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import android.content.Context
import android.hardware.biometrics.BiometricManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The user's settings. Unlike saved passwords, these are backed up and move to a new phone. */
class AppSettings(private val context: Context) {
    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val _confirmPasswords = MutableStateFlow(preferences.getBoolean(CONFIRM_PASSWORDS, false))

    /** Whether a saved password needs a fingerprint, face or screen-lock check each time it is used. Off by default. */
    val confirmPasswords: StateFlow<Boolean> = _confirmPasswords.asStateFlow()

    fun setConfirmPasswords(on: Boolean) {
        preferences.edit().putBoolean(CONFIRM_PASSWORDS, on).apply()
        _confirmPasswords.value = on
    }

    private val _pointerMode = MutableStateFlow(
        PointerMode.entries.firstOrNull { it.name == preferences.getString(POINTER_MODE, null) } ?: PointerMode.Direct,
    )

    /** How touch moves the Mac's pointer. Direct by default. */
    val pointerMode: StateFlow<PointerMode> = _pointerMode.asStateFlow()

    fun setPointerMode(mode: PointerMode) {
        preferences.edit().putString(POINTER_MODE, mode.name).apply()
        _pointerMode.value = mode
    }

    /** Whether this phone has a fingerprint, face or screen lock to confirm with. */
    fun canConfirm(): Boolean = context.getSystemService(BiometricManager::class.java)
        ?.canAuthenticate(USER_CHECKS) == BiometricManager.BIOMETRIC_SUCCESS

    companion object {
        const val USER_CHECKS = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        private const val FILE = "settings"
        private const val CONFIRM_PASSWORDS = "confirm-passwords"
        private const val POINTER_MODE = "pointer-mode"
    }
}

/** How touch moves the Mac's pointer; see docs/INTERACTION.md. */
enum class PointerMode {
    /** The pointer jumps to the finger. */
    Direct,

    /** The phone's screen works like a Mac trackpad. */
    Trackpad,
}
