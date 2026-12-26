// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.session

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.UiText
import dev.sebastiano.geppetto.session.engine.EndReason
import dev.sebastiano.geppetto.session.transport.TransportException

/** What to tell the user about this ending: what happened and, where there is something, what to do. */
internal fun EndReason.text(): UiText = when (this) {
    EndReason.NoAnswer -> UiText(R.string.ended_no_answer)
    EndReason.ClosedByMac -> UiText(R.string.ended_closed_by_mac)
    EndReason.TookTooLong -> UiText(R.string.ended_took_too_long)
    EndReason.NotAMac -> UiText(R.string.ended_not_a_mac)
    is EndReason.UnsupportedServer -> UiText(R.string.ended_unsupported_server)
    EndReason.NoHighPerformance -> UiText(R.string.ended_no_high_performance)
    EndReason.BadCredentials -> UiText(R.string.ended_bad_credentials)
    EndReason.CredentialsTooLong -> UiText(R.string.ended_credentials_too_long)
    is EndReason.RefusedByMac -> UiText(R.string.ended_refused_by_mac, words)
    EndReason.LostProof -> UiText(R.string.ended_lost_proof)
    EndReason.NotProved -> UiText(R.string.ended_not_proved)
    is EndReason.SomeoneElseAtTheMac -> UiText(R.string.ended_someone_else, consoleUser)
    EndReason.OwnSessionDeclined -> UiText(R.string.ended_own_session_declined)
    EndReason.HeldByAnotherViewer -> UiText(R.string.ended_held_by_another_viewer)
    EndReason.MacPortsTaken -> UiText(R.string.ended_mac_ports_taken)
    is EndReason.MediaRefused -> UiText(R.string.ended_media_refused)
    is EndReason.UnusablePorts -> UiText(R.string.ended_media_refused)
    EndReason.PortsInUseHere -> UiText(R.string.ended_ports_in_use_here)
    EndReason.StreamNotStarted -> UiText(R.string.ended_stream_not_started)
    EndReason.PicturesBlocked -> UiText(R.string.ended_pictures_blocked)
    EndReason.NoPicture -> UiText(R.string.ended_no_picture)
    EndReason.PicturesStopped -> UiText(R.string.ended_pictures_stopped)
    is EndReason.HeavyLoss -> UiText(R.string.ended_heavy_loss, percent)
    EndReason.StoppedResponding -> UiText(R.string.ended_stopped_responding)
    is EndReason.ConnectionFailed -> when (error) {
        is TransportException.TimedOut -> UiText(R.string.ended_no_answer)
        is TransportException.Unreachable -> UiText(R.string.ended_unreachable)
        is TransportException.Closed, is TransportException.Broken -> UiText(R.string.ended_connection_lost)
        is TransportException.LocalNetworkDenied -> UiText(R.string.ended_local_network_denied)
        is TransportException.AddressInUse -> UiText(R.string.ended_ports_in_use_here)
        else -> UiText(R.string.ended_connection_failed)
    }
    is EndReason.Unexpected -> UiText(R.string.ended_unexpected)
    EndReason.Disconnected -> UiText(R.string.ended_disconnected)
}

/** Whether Geppetto itself, and not the network or the Mac's settings, probably has to change. Then ask for a report. */
internal val EndReason.wantsReport: Boolean
    get() = this is EndReason.Unexpected || this is EndReason.MediaRefused || this is EndReason.UnusablePorts || this is EndReason.StreamNotStarted
