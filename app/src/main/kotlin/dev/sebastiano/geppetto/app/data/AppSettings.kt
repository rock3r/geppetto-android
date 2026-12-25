// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import dev.sebastiano.geppetto.app.ui.session.DisplaySize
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

    private val _shareClipboard = MutableStateFlow(preferences.getBoolean(SHARE_CLIPBOARD, true))

    /** Whether the phone's and the Mac's clipboards are kept in step during a session. On by default. */
    val shareClipboard: StateFlow<Boolean> = _shareClipboard.asStateFlow()

    fun setShareClipboard(on: Boolean) {
        preferences.edit().putBoolean(SHARE_CLIPBOARD, on).apply()
        _shareClipboard.value = on
    }

    private val _playSound = MutableStateFlow(preferences.getBoolean(PLAY_SOUND, true))

    /** Whether the phone plays the Mac's sound during a session. On by default. */
    val playSound: StateFlow<Boolean> = _playSound.asStateFlow()

    fun setPlaySound(on: Boolean) {
        preferences.edit().putBoolean(PLAY_SOUND, on).apply()
        _playSound.value = on
    }

    private val _autocorrect = MutableStateFlow(preferences.getBoolean(AUTOCORRECT, true))

    /** Whether the phone's keyboard corrects and suggests words during a session. On by default. */
    val autocorrect: StateFlow<Boolean> = _autocorrect.asStateFlow()

    fun setAutocorrect(on: Boolean) {
        preferences.edit().putBoolean(AUTOCORRECT, on).apply()
        _autocorrect.value = on
    }

    private val _displaySize = MutableStateFlow(DisplaySize.parse(preferences.getString(DISPLAY_SIZE, null)))

    /** The size of the display Geppetto asks the Mac for. Matches the phone by default. */
    val displaySize: StateFlow<DisplaySize> = _displaySize.asStateFlow()

    fun setDisplaySize(size: DisplaySize) {
        preferences.edit().putString(DISPLAY_SIZE, DisplaySize.format(size)).apply()
        _displaySize.value = size
    }

    /** Whether to offer to install Geppetto Helper by itself in a session with this Mac. */
    fun mayOfferHelper(macId: String): Boolean = macId !in ids(NO_HELPER_OFFER)

    /** The user said no for good, or this Mac has the helper already. */
    fun stopOfferingHelper(macId: String) = add(NO_HELPER_OFFER, macId)

    /** Whether to ask by itself to pair with a helper that runs on this Mac. */
    fun mayAskToPair(macId: String): Boolean = macId !in ids(NO_PAIRING_QUESTION)

    /** The user said no for good. A Mac that was paired before may still ask. */
    fun stopAskingToPair(macId: String) = add(NO_PAIRING_QUESTION, macId)

    private fun ids(key: String): Set<String> = preferences.getStringSet(key, null).orEmpty()

    private fun add(key: String, macId: String) {
        if (macId !in ids(key)) preferences.edit().putStringSet(key, ids(key) + macId).apply()
    }

    /** Whether this phone has a fingerprint, face or screen lock to confirm with. */
    fun canConfirm(): Boolean = context.getSystemService(BiometricManager::class.java)
        ?.canAuthenticate(USER_CHECKS) == BiometricManager.BIOMETRIC_SUCCESS

    companion object {
        const val USER_CHECKS = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        private const val FILE = "settings"
        private const val CONFIRM_PASSWORDS = "confirm-passwords"
        private const val POINTER_MODE = "pointer-mode"
        private const val SHARE_CLIPBOARD = "share-clipboard"
        private const val PLAY_SOUND = "play-sound"
        private const val AUTOCORRECT = "autocorrect"
        private const val NO_HELPER_OFFER = "no-helper-offer"
        private const val NO_PAIRING_QUESTION = "no-pairing-question"
        private const val DISPLAY_SIZE = "display-size"
    }
}

/** How touch moves the Mac's pointer; see docs/INTERACTION.md. */
enum class PointerMode {
    /** The pointer jumps to the finger. */
    Direct,

    /** The phone's screen works like a Mac trackpad. */
    Trackpad,
}
