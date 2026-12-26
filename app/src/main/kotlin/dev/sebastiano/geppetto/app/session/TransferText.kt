// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
import dev.sebastiano.geppetto.session.engine.FileTransferFailure

/** Why a file transfer failed, for the user. */
internal fun FileTransferFailure.text(): UiText = when (this) {
    is FileTransferFailure.NotFound -> UiText(R.string.transfer_not_found, path.substringAfterLast('/'))
    is FileTransferFailure.Refused -> UiText(R.string.transfer_refused, directory)
    is FileTransferFailure.NoAnswer -> UiText(R.string.transfer_no_answer)
    is FileTransferFailure.AbortedByMac -> UiText(R.string.transfer_aborted, status)
    is FileTransferFailure.SessionEnded -> UiText(R.string.transfer_session_ended)
    is FileTransferFailure.Malformed -> UiText(R.string.transfer_malformed, detail)
    is FileTransferFailure.SourceChanged -> UiText(R.string.transfer_source_changed, name)
}
