// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.data.MacCode
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Waits for the QR code of the helper [helperId] in the Mac's picture, and returns its pairing code. Returns
 * `null` if it does not show within [limit]. [read] returns the text of the QR code in the picture now, if any.
 *
 * Anything on the Mac's screen can show a QR code, so one of another helper does not count. The pairing itself
 * still proves that both sides have the same code.
 */
internal suspend fun findPairingCode(
    helperId: String,
    limit: Duration = 6.seconds,
    pause: Duration = 300.milliseconds,
    read: suspend () -> String?,
): String? = withTimeoutOrNull(limit) {
    var found: String? = null
    while (found == null) {
        found = read()?.let(MacCode::parse)?.takeIf { it.helperId == helperId }?.pairingCode?.takeIf(PAIRING_CODE::matches)
        if (found == null) delay(pause)
    }
    found
}

private val PAIRING_CODE = Regex("[0-9]{6}")
