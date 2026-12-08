// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sebastiano.geppetto.app.AppGraph
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.session.ConnectionRequest
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.SessionState
import dev.sebastiano.geppetto.app.session.UnavailableSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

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

    // Opening a saved password can take a while in StrongBox, so it happens off the main thread;
    // the screen shows "Connecting…" meanwhile.
    private val _session = MutableStateFlow<RemoteSession>(StartingSession)
    val session: StateFlow<RemoteSession> = _session.asStateFlow()

    init {
        viewModelScope.launch {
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
    }

    private fun open(): RemoteSession {
        val password = password
            ?: return EndedSession(SessionState.Ended("Sign in to connect.", canRetry = false, credentialsRejected = true))
        return graph.sessionFactory.open(
            ConnectionRequest(
                mac.host, mac.port, mac.username, password, display.widthPoints, display.heightPoints, display.scale,
                requireProof = graph.macStore.find(mac.id)?.provedItself ?: mac.provedItself,
            ),
        )
    }

    /** The window changed shape (a rotation, a fold, a resize): ask the Mac for a matching display. */
    fun displayChanged(request: DisplayRequest) {
        if (request == display) return
        display = request
        _session.value.requestDisplaySize(request.widthPoints, request.heightPoints, request.scale)
    }

    fun retry() {
        if (!passwordTaken) return
        _session.value.close()
        _session.value = open()
    }

    override fun onCleared() {
        _session.value.close()
    }
}

/** The size to ask the Mac for, in points, from the window this screen has. */
data class DisplayRequest(val widthPoints: Int, val heightPoints: Int, val scale: Int)

/** Stands in while the password is being opened. */
private object StartingSession : RemoteSession by UnavailableSession() {
    override val state: StateFlow<SessionState> = MutableStateFlow(SessionState.Connecting)
}

/** A session that ended before it began. */
private class EndedSession(ended: SessionState.Ended) : RemoteSession by UnavailableSession() {
    override val state: StateFlow<SessionState> = MutableStateFlow(ended)
}
