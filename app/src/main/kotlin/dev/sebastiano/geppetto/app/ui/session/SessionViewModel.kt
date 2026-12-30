// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sebastiano.geppetto.app.AppGraph
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.session.ConnectionRequest
import dev.sebastiano.geppetto.app.session.PointerShownWhileMoved
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.SessionState
import dev.sebastiano.geppetto.app.session.UnavailableSession
import dev.sebastiano.geppetto.app.ui.UiText
import dev.sebastiano.geppetto.app.video.HevcRenderer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import dev.sebastiano.geppetto.app.shortcuts.ShortcutSet
import dev.sebastiano.geppetto.app.helper.HelperCodeRequest
import dev.sebastiano.geppetto.app.helper.HelperLink
import dev.sebastiano.geppetto.app.helper.HelperSetup
import dev.sebastiano.geppetto.app.helper.HelperStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

/**
 * Owns one session for one Mac. It lives as long as the session screen's back-stack entry, so a
 * rotation or resize keeps the connection; leaving the screen closes it.
 */
class SessionViewModel(
    private val graph: AppGraph,
    val mac: SavedMac,
    private var display: DisplayRequest,
) : ViewModel() {
    // Taken once and kept for retries, so a password behind a fingerprint check is asked for once per visit.
    private var password: String? = null
    private var passwordTaken = false

    /** The address in use: the Mac's usual one, or another; see [MacRoute][dev.sebastiano.geppetto.app.helper.MacRoute]. */
    private var host = mac.host
    private var lookedForHelper = false
    private var opening: Job? = null

    /** The session was lost, and Geppetto tries to get it back. */
    private val _reconnecting = MutableStateFlow(false)
    val reconnecting: StateFlow<Boolean> = _reconnecting.asStateFlow()
    private val visible = MutableStateFlow(true)
    private var reconnectedAt: TimeSource.Monotonic.ValueTimeMark? = null

    // Opening a saved password can take a while in StrongBox, so it happens off the main thread;
    // the screen shows "Connecting…" meanwhile.
    private val _session = MutableStateFlow<RemoteSession>(StartingSession())
    val session: StateFlow<RemoteSession> = _session.asStateFlow()

    private val _shortcuts = MutableStateFlow<ShortcutSet?>(null)

    /** The link to Geppetto Helper on the Mac, started as soon as the Mac's address is known. */
    val helper = HelperLink(
        graph.helperStore, graph.helperDiscovery, viewModelScope, mac.name, { host }, mac.username.ifBlank { null }, graph.sessionLog::note,
        onAddresses = { helperId, addresses -> graph.macStore.learnAddresses(mac.id, helperId, addresses) },
        onModel = { graph.macStore.learnModel(mac.id, it) },
    )

    /** Installs the helper on the Mac, or updates it, when the user agrees. */
    val helperSetup = HelperSetup(
        link = helper,
        bundle = graph.helperBundle,
        scope = viewModelScope,
        mayOffer = { graph.settings.mayOfferHelper(mac.id) },
        stopOffering = { graph.settings.stopOfferingHelper(mac.id) },
        mayAskToPair = { graph.settings.mayAskToPair(mac.id) },
        stopAskingToPair = { graph.settings.stopAskingToPair(mac.id) },
        uploadApp = { app, progress ->
            _session.value.uploadFolder(app, "/Applications") { sent -> progress(sent.transferred.toFloat() / (sent.total ?: 1)) }
        },
        upload = { file, progress ->
            _session.value.uploadFile(file, "~/Downloads") { sent -> progress(sent.transferred.toFloat() / file.size) }
        },
        requestCode = {
            graph.sessionLog.note("helper: asking the Mac to show a code")
            try {
                _session.value.uploadFile(HelperCodeRequest, HelperCodeRequest.DIRECTORY) {}
            } catch (error: Exception) {
                graph.sessionLog.note("helper: the request was not copied: ${error.javaClass.simpleName}")
                throw error
            }
        },
    )

    /**
     * The Mac shortcuts the sheet offers; `null` until they have been read. The helper's reading
     * wins over SSH's, and arrives again when the Mac's settings change.
     */
    val shortcuts: StateFlow<ShortcutSet?> = combine(_shortcuts, helper.shortcuts) { ssh, fromHelper -> fromHelper ?: ssh }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        opening = viewModelScope.launch {
            password = withContext(Dispatchers.IO) { graph.takePassword(mac) }
            passwordTaken = true
            _session.value = open()
        }
        // A password the Mac turned down is wrong or out of date: do not offer it again next time.
        @OptIn(ExperimentalCoroutinesApi::class)
        _session.flatMapLatest { it.state }
            .filter { it is SessionState.Ended && it.credentialsRejected && password != null }
            .onEach { graph.vault.forget(mac.id) }
            .launchIn(viewModelScope)
        // A Mac that signed in with SRP and encrypts the session is held to that from now on.
        @OptIn(ExperimentalCoroutinesApi::class)
        _session.flatMapLatest { session -> session.state.filter { it is SessionState.Streaming && session.macProvedItself } }
            .onEach { graph.macStore.markProved(mac.id) }
            .launchIn(viewModelScope)
        // Before the service starts, so its first notification has the right words.
        @OptIn(ExperimentalCoroutinesApi::class)
        _session.flatMapLatest { it.state }
            .filter { it !is SessionState.Ended }
            .map { it is SessionState.Streaming }
            .distinctUntilChanged()
            .onEach { graph.sessionKeepAlive.setConnected(mac.name, connected = it) }
            .launchIn(viewModelScope)
        // A live connection survives the app going to the background only while the session service runs.
        @OptIn(ExperimentalCoroutinesApi::class)
        _session.flatMapLatest { it.state }
            .map { it !is SessionState.Ended }
            // The user can leave the app for a moment while Geppetto reconnects.
            .combine(_reconnecting) { live, reconnecting -> live || reconnecting }
            .distinctUntilChanged()
            .onEach { live -> if (live) graph.sessionKeepAlive.start(mac.name) else graph.sessionKeepAlive.stop() }
            .launchIn(viewModelScope)
        @OptIn(ExperimentalCoroutinesApi::class)
        _session.flatMapLatest { it.state }
            .filter { it is SessionState.Ended && it.connectionLost }
            .onEach { reconnect() }
            .launchIn(viewModelScope)
        // The Mac's own shortcut settings, read once a session is streaming; a new session reads them
        // again, so a change made on the Mac shows up.
        @OptIn(ExperimentalCoroutinesApi::class)
        _session.flatMapLatest { session -> session.state.filter { it is SessionState.Streaming }.take(1) }
            .onEach {
                // A Mac that was asleep may have turned the first try down.
                if (helper.status.value is HelperStatus.Failed) helper.retry()
                helperSetup.start()
                val password = password ?: return@onEach
                // SSH trusts a new address at first sight. Elsewhere the helper reads the shortcuts.
                if (host != mac.host) return@onEach
                _shortcuts.value = graph.shortcutReader.read(mac.host, mac.username, password)
            }
            .launchIn(viewModelScope)
        helperSetup.step
            .onEach { step -> if (step is HelperSetup.Step.Failed) graph.sessionLog.note("helper: ${UiText(step.title).inEnglish(graph.context)}. ${step.message.inEnglish(graph.context)}") }
            .launchIn(viewModelScope)
        graph.sessionKeepAlive.disconnects
            .onEach { disconnect() }
            .launchIn(viewModelScope)
    }

    /**
     * The user let the app show notifications. The session service started before that, and Android
     * dropped its notification then: start it again so it shows.
     */
    fun notificationsAllowed() {
        if (_session.value.state.value !is SessionState.Ended) graph.sessionKeepAlive.start(mac.name)
    }

    /** The user ended the session from its notification, maybe while the app was in the background. */
    private fun disconnect() {
        if (_session.value.state.value is SessionState.Ended && !_reconnecting.value) return
        stopOpening()
        _session.value.close()
        _session.value = EndedSession(SessionState.Ended(UiText(R.string.ended_you_disconnected, mac.name), canRetry = true))
    }

    private suspend fun open(): RemoteSession {
        val password = password
            ?: return EndedSession(SessionState.Ended(UiText(R.string.ended_sign_in), canRetry = false, credentialsRejected = true))
        if (!HevcRenderer.canDecode) {
            graph.sessionLog.note("this phone has no HEVC decoder")
            return EndedSession(SessionState.Ended(UiText(R.string.ended_no_decoder), canRetry = false, offerReport = true))
        }
        val saved = graph.macStore.find(mac.id) ?: mac
        val found = graph.macRoute.find(saved)
        if (found == null && _reconnecting.value) {
            // Every address had its time to answer. Opening a session would wait for the usual one much longer.
            graph.sessionLog.note("route: no address answered")
            return EndedSession(SessionState.Ended(UiText(R.string.ended_named_mac_no_answer, mac.name), canRetry = true))
        }
        host = found ?: mac.host
        graph.lastSession = AppGraph.LastSession(mac.id, host, mac.username)
        // Now, not when the picture arrives: the login takes a few seconds, and the helper does not need it.
        // A link from an earlier try can look alive long after the phone changed networks, so start again.
        if (lookedForHelper) helper.retry() else helper.start()
        lookedForHelper = true
        val opened = graph.sessionFactory.open(
            ConnectionRequest(
                host, mac.port, mac.username, password, display.widthPoints, display.heightPoints, display.scale,
                // At another address only the login that never gives the password away.
                requireProof = saved.provedItself || host != mac.host,
            ),
        )
        when {
            found == null -> graph.sessionLog.note("route: no address answered; trying the usual one")
            host != mac.host && host == saved.vpnHost -> graph.sessionLog.note("route: the usual address did not answer; the VPN address that the user gave did")
            host != mac.host -> graph.sessionLog.note("route: the usual address did not answer; the helper proved itself at another")
        }
        val session = PointerShownWhileMoved(opened, viewModelScope)
        val vpn = graph.vpn()
        val hint = when {
            saved.isAtTailnetAddress && vpn?.isTailscale != true -> R.string.ended_hint_tailscale
            found == null && saved.worksOverVpn && vpn == null -> R.string.ended_hint_vpn
            else -> return session
        }
        return HintedSession(session, UiText(hint), viewModelScope)
    }

    /** The window changed shape (a rotation, a fold, a resize): ask the Mac for a matching display. */
    fun displayChanged(request: DisplayRequest) {
        if (request == display) return
        display = request
        _session.value.requestDisplaySize(request.widthPoints, request.heightPoints, request.scale)
    }

    /** The session screen came into sight, or went out of it. */
    fun setVisible(isVisible: Boolean) {
        visible.value = isVisible
    }

    private fun reconnect() {
        if (_reconnecting.value) return
        if (reconnectedAt?.let { it.elapsedNow() < RECONNECT_AGAIN_AFTER } == true) {
            graph.sessionLog.note("reconnect: lost again too soon; not trying")
            return
        }
        stopOpening()
        _reconnecting.value = true
        graph.sessionLog.note("reconnect: the connection was lost; trying to get it back")
        opening = viewModelScope.launch {
            var network = graph.network()
            var macAnswers = false
            reconnect(
                visible,
                attempt = {
                    network = graph.network()
                    attemptOnThisNetwork(
                        isStuck = { _session.value.state.value.let { it is SessionState.Connecting || it is SessionState.Ended } },
                        otherNetwork = { graph.awaitOtherNetwork(network) },
                    ) {
                        _session.value.close()
                        val session = open()
                        // An attempt that found no address has ended already.
                        macAnswers = session !is EndedSession
                        _session.value = session
                        session.state.first { it is SessionState.Streaming || it is SessionState.SomeoneElseSignedIn || it is SessionState.Ended }
                    }
                },
                otherNetwork = { graph.awaitOtherNetwork(network) },
                macAnswers = { macAnswers },
            )
            val back = _session.value.state.value !is SessionState.Ended
            graph.sessionLog.note(if (back) "reconnect: the session is back" else "reconnect: gave up")
            if (back) reconnectedAt = TimeSource.Monotonic.markNow()
            _reconnecting.value = false
        }
    }

    private fun stopOpening() {
        opening?.cancel()
        _reconnecting.value = false
    }

    fun retry() {
        if (!passwordTaken) return
        stopOpening()
        _session.value.close()
        _session.value = StartingSession()
        // Again from the start: the phone may be on another network by now.
        opening = viewModelScope.launch { _session.value = open() }
    }

    override fun onCleared() {
        helper.close()
        _session.value.close()
        graph.sessionKeepAlive.stop()
    }
}

/** The size to ask the Mac for, in points, from the window this screen has. */
data class DisplayRequest(val widthPoints: Int, val heightPoints: Int, val scale: Int)

/** Stands in while the password is being opened and the Mac's address is found. */
private class StartingSession : RemoteSession by UnavailableSession() {
    override val state: StateFlow<SessionState> = MutableStateFlow(SessionState.Connecting)
}

/** Adds [hint] to the reason when [session] ends before the Mac answered. */
internal class HintedSession(session: RemoteSession, hint: UiText, scope: CoroutineScope) : RemoteSession by session {
    override val state: StateFlow<SessionState> = session.state
        .runningFold(false to session.state.value) { (answered, _), state ->
            (answered || state !is SessionState.Connecting && state !is SessionState.Ended) to state
        }
        .map { (answered, state) -> if (state is SessionState.Ended && !answered) state.copy(hint = hint) else state }
        .stateIn(scope, SharingStarted.Eagerly, session.state.value)
}

/** A session that ended before it began. */
private class EndedSession(ended: SessionState.Ended) : RemoteSession by UnavailableSession() {
    override val state: StateFlow<SessionState> = MutableStateFlow(ended)
}
