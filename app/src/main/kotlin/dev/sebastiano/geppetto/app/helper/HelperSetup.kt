// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.session.engine.FileTransferFailure
import dev.sebastiano.geppetto.session.engine.UploadFolder
import dev.sebastiano.geppetto.session.engine.UploadSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What [HelperSetup] needs from the session's link to the helper. [HelperLink] is the real one. */
interface HelperConnection {
    val status: StateFlow<HelperStatus>

    /** Sends [zip] to the connected helper, which installs it and starts again. Throws if it refuses. */
    suspend fun update(zip: ByteArray, progress: (Float) -> Unit)

    /** Drops the connection and looks for the helper again. */
    fun retry()

    /** Asks the Mac's address for the helper at once. Returns a message for the user if none answers. */
    suspend fun lookNow(): String?
}

/**
 * Gets Geppetto Helper onto the session's Mac and keeps it up to date (docs/HELPER.md, "Install and
 * first run" and "Updates"). Nothing is copied or installed before the user says so.
 */
class HelperSetup(
    private val link: HelperConnection,
    private val bundle: HelperBundle?,
    private val scope: CoroutineScope,
    /** Whether the user, or an earlier pairing, ruled out the offer to install for this Mac. */
    private val mayOffer: () -> Boolean,
    private val stopOffering: () -> Unit,
    /** Whether the user ruled out the question to pair for this Mac. Not the same: a paired Mac can lose its pairing. */
    private val mayAskToPair: () -> Boolean,
    private val stopAskingToPair: () -> Unit,
    /** Copies the app to the Mac's Applications folder and returns the name it got there. */
    private val uploadApp: suspend (UploadFolder, (Float) -> Unit) -> String,
    /** Copies a file to the Mac's Downloads folder and returns the name it got there. */
    private val upload: suspend (UploadSource, (Float) -> Unit) -> String,
    /** Copies a [HelperCodeRequest] to the Mac. Throws if it cannot. */
    private val requestCode: suspend () -> Unit = { throw UnsupportedOperationException() },
    private val io: kotlin.coroutines.CoroutineContext = Dispatchers.IO,
    private val offerAfter: Duration = OFFER_AFTER,
) {
    sealed interface Step {
        /** The Mac seems to have no helper: offer it. */
        data object Offer : Step

        /** [progress] is from 0 to 1, or `null` while it is unknown. */
        data class Working(val message: String, val progress: Float?) : Step

        /** The app is in the Mac's Applications folder, or its zip is in Downloads. Only the user can open it. */
        data class OpenOnMac(val fileName: String, val inApplications: Boolean) : Step

        /** The helper runs and is not paired. Its status says whether it shows a code. */
        data class Pair(val helper: HelperStatus.CanPair) : Step

        data class OfferUpdate(val from: String?, val to: String) : Step

        data class Done(val message: String) : Step

        data class Failed(val message: String) : Step
    }

    private val _step = MutableStateFlow<Step?>(null)

    /** What to show over the session; `null` for nothing. */
    val step: StateFlow<Step?> = _step.asStateFlow()

    /** The version this app can install, if any. */
    val bundledVersion: String? get() = bundle?.version

    private var watching: Job? = null
    private var work: Job? = null
    private var offered = false
    private var updateOffered = false
    private var codeShown = false
    private var askedToPair = false
    private var askedForCode = false
    private var asking: Job? = null
    private val _codeRequest = MutableStateFlow(CodeRequest())

    /** How asking the Mac to show a code goes. */
    val codeRequest: StateFlow<CodeRequest> = _codeRequest.asStateFlow()

    /** [problem] is why the last try showed no code, for the user. */
    data class CodeRequest(val running: Boolean = false, val problem: String? = null)

    /** Call once the Mac's screen shows. */
    fun start() {
        if (watching != null) return
        watching = scope.launch {
            launch {
                // A helper that is already there answers within a few seconds.
                delay(offerAfter)
                if (!offered && bundle != null && _step.value == null && link.status.value == HelperStatus.NotFound && mayOffer()) {
                    offered = true
                    _step.value = Step.Offer
                }
            }
            link.status.collect(::onStatus)
        }
    }

    private fun onStatus(status: HelperStatus) {
        val step = _step.value
        when (status) {
            is HelperStatus.CanPair -> {
                // A code on the Mac's screen means that someone wants to pair: ask for it, once for each code.
                val newCode = status.showsCode && !codeShown
                codeShown = status.showsCode
                // It can run without a code, and then nothing on the Mac says that it waits. Say so once.
                val firstTime = !askedToPair && mayAskToPair()
                when (step) {
                    // After "Not now", pairing waits in the helper's sheet.
                    Step.Offer, is Step.OpenOnMac, is Step.Pair -> _step.value = Step.Pair(status)
                    null -> if (newCode || firstTime) _step.value = Step.Pair(status)
                    else -> Unit
                }
                if (_step.value is Step.Pair) {
                    askedToPair = true
                    // Once by itself: a code that ran out, or that someone closed on the Mac, stays away.
                    if (!askedForCode && status.takesRequests && !status.showsCode && mayAskToPair()) showCode()
                }
            }
            is HelperStatus.Connected -> {
                // This Mac has the helper. If it is removed later, that was the user's choice.
                stopOffering()
                if (step is Step.Working) return // an update looks after its own end
                val newer = canUpdate(status)
                when {
                    newer && !updateOffered -> {
                        updateOffered = true
                        _step.value = Step.OfferUpdate(status.version, bundle!!.version)
                    }
                    // The session says by itself that the helper is connected.
                    step is Step.Pair || step is Step.OpenOnMac || step == Step.Offer -> _step.value = null
                }
            }
            // An old helper quits when the user replaces it. Look for the new one.
            is HelperStatus.Failed -> when (step) {
                is Step.OpenOnMac -> scope.launch {
                    delay(RESTART_PAUSE)
                    if (_step.value is Step.OpenOnMac && link.status.value is HelperStatus.Failed) link.retry()
                }
                // Paired, but not connected. The helper's sheet says why and can try again.
                is Step.Pair -> _step.value = null
                else -> Unit
            }
            HelperStatus.NotFound -> Unit
        }
    }

    /** Has the Mac show a pairing code. The code's field appears when the helper says that it does. */
    fun showCode() {
        if (asking?.isActive == true) return
        askedForCode = true
        _codeRequest.value = CodeRequest(running = true)
        asking = scope.launch {
            val problem = try {
                val shown = withTimeoutOrNull(CODE_TIMEOUT) {
                    requestCode()
                    while ((link.status.value as? HelperStatus.CanPair)?.showsCode == false) {
                        delay(CODE_LOOK)
                        link.lookNow()
                    }
                }
                if (shown == null) NO_CODE else null
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                NO_CODE
            }
            _codeRequest.value = CodeRequest(problem = problem)
        }
    }

    /** Whether this app has a newer helper than the connected one. */
    fun canUpdate(status: HelperStatus): Boolean =
        bundle != null && status is HelperStatus.Connected && isNewerVersion(bundle.version, status.version)

    /** Copies the helper to the Mac's Applications folder or, if this account may not write there, its zip to Downloads. */
    fun install() = work("The helper could not be copied") { bundle ->
        _step.value = Step.Working("Copying Geppetto Helper to the Mac…", null)
        val progress = { part: Float -> _step.value = Step.Working("Copying Geppetto Helper to the Mac…", part) }
        _step.value = try {
            Step.OpenOnMac(uploadApp(withContext(io) { bundle.asApp() }, progress), inApplications = true)
        } catch (_: FileTransferFailure.Refused) {
            Step.OpenOnMac(upload(withContext(io) { bundle.asUpload() }, progress), inApplications = false)
        }
        // A helper may have opened for pairing while the file was on its way.
        (link.status.value as? HelperStatus.CanPair)?.let(::onStatus)
    }

    /** Has the connected helper replace itself, or copies the new one if it is too old to do that. */
    fun update() {
        val status = link.status.value as? HelperStatus.Connected ?: return
        if (!status.updatesItself) return install()
        work("The helper was not updated") { bundle ->
            _step.value = Step.Working("Updating Geppetto Helper…", null)
            link.update(withContext(io) { bundle.bytes() }) { _step.value = Step.Working("Updating Geppetto Helper…", it) }
            _step.value = Step.Working("Geppetto Helper is starting again…", null)
            val back = withTimeoutOrNull(RESTART_TIMEOUT) {
                while (true) {
                    delay(RESTART_PAUSE)
                    link.retry()
                    val found = withTimeoutOrNull(RESTART_LOOK) {
                        link.status.first { it is HelperStatus.Connected && it.version == bundle.version }
                    }
                    if (found != null) break
                }
            }
            _step.value = if (back != null) {
                Step.Done("Geppetto Helper is now version ${bundle.version}.")
            } else {
                Step.Failed("The new version is installed, but it does not answer. Open Geppetto Helper from the Mac’s Applications folder.")
            }
        }
    }

    private fun work(failure: String, block: suspend (HelperBundle) -> Unit) {
        val bundle = bundle ?: return
        if (work?.isActive == true) return
        work = scope.launch {
            try {
                block(bundle)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val why = when (error) {
                    // Without the code, which is for logs.
                    is HelperException.Remote -> error.message?.removePrefix("${error.code}: ")
                    is FileTransferFailure, is HelperException -> error.message
                    is UnsupportedOperationException -> "This connection can’t transfer files."
                    else -> error.message ?: error.javaClass.simpleName
                }
                _step.value = Step.Failed("$failure: ${why?.trimEnd('.')}.")
            }
        }
    }

    /** "Not now", or the result was read. The offer comes back with the next session. */
    fun dismiss() {
        work?.cancel()
        _step.value = null
    }

    /** "Don't ask again", about what the card asks. */
    fun neverOffer() {
        if (_step.value is Step.Pair) stopAskingToPair() else stopOffering()
        dismiss()
    }

    private companion object {
        val OFFER_AFTER = 8.seconds
        val CODE_TIMEOUT = 12.seconds
        val CODE_LOOK = 500.milliseconds
        const val NO_CODE = "The Mac did not show a code."
        val RESTART_PAUSE = 2.seconds
        val RESTART_LOOK = 8.seconds
        val RESTART_TIMEOUT = 45.seconds
    }
}
