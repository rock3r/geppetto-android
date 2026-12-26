// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.session.engine

import dev.sebastiano.geppetto.session.transport.TransportException

/**
 * Why a session is over. The app chooses the words for the user. [log] is for the log, in English, and never
 * holds the name of a Mac or a person.
 */
sealed class EndReason(val log: String) {
    /** Nothing answered at the Mac's address in time. */
    data object NoAnswer : EndReason("the Mac did not answer")

    data object ClosedByMac : EndReason("the Mac closed the connection")
    data object TookTooLong : EndReason("the Mac took too long to answer")

    /** Whatever answered speaks plain VNC: not a Mac with Screen Sharing. */
    data object NotAMac : EndReason("the computer does not speak Apple's protocol")

    /** A login or an opening that current Macs do not have: an old macOS, or another program's server. */
    data class UnsupportedServer(val detail: String) : EndReason("unsupported server: $detail")

    /** The Mac offers no High Performance mode: it has an Intel processor, or a macOS before 14. */
    data object NoHighPerformance : EndReason("the Mac does not offer High Performance mode")

    data object BadCredentials : EndReason("the login was rejected")
    data object CredentialsTooLong : EndReason("the name or password is too long")

    /** The Mac turned the connection down before the login, in [words] of its own. */
    data class RefusedByMac(val words: String) : EndReason("the Mac refused the connection: $words")

    /** This Mac proved who it was before, and did not now. Nothing secret was sent. */
    data object LostProof : EndReason("the Mac did not prove who it is, as it did before")

    /** The login went through, but the computer does not hold the account's verifier. */
    data object NotProved : EndReason("the computer could not prove that it is the Mac")

    data class SomeoneElseAtTheMac(val consoleUser: String) :
        EndReason("someone else uses the Mac, and it offers no session of this account's own")

    data object OwnSessionDeclined : EndReason("the Mac declined a session of this account's own")

    /** The Mac's one High Performance session is in use. */
    data object HeldByAnotherViewer : EndReason("another viewer has the Mac's High Performance session")

    /** The Mac could not start sound and picture, often because another program there has the ports. */
    data object MacPortsTaken : EndReason("the Mac could not start sound and picture (no configuration)")

    data class MediaRefused(val detail: String) : EndReason("the Mac refused the media stream: $detail")
    data class UnusablePorts(val detail: String) : EndReason("the Mac named unusable media ports: $detail")

    /** Another session of this phone to the same Mac holds the ports here. */
    data object PortsInUseHere : EndReason("the media ports are in use on this device")

    data object StreamNotStarted : EndReason("the Mac did not start the picture stream")
    data object PicturesBlocked : EndReason("no media packet reached this device")
    data object NoPicture : EndReason("no picture arrived in time")
    data object PicturesStopped : EndReason("the pictures stopped")

    /** So many packets were lost that no whole picture could be shown. */
    data class HeavyLoss(val percent: Int) : EndReason("$percent% of picture packets were lost")

    data object StoppedResponding : EndReason("the Mac stopped responding")

    /** The way to the Mac broke. */
    data class ConnectionFailed(val error: TransportException) : EndReason("the connection failed: ${error.explanation}")

    /** Something went wrong that Geppetto did not expect. A bug report helps. */
    data class Unexpected(val detail: String) : EndReason("unexpected: $detail")

    data object Disconnected : EndReason("disconnected")
}
