// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.marionette.app.ui.session

import androidx.lifecycle.ViewModel
import dev.sebastiano.marionette.app.AppGraph
import dev.sebastiano.marionette.app.data.SavedMac
import dev.sebastiano.marionette.app.session.ConnectionRequest
import dev.sebastiano.marionette.app.session.RemoteSession
import dev.sebastiano.marionette.app.session.SessionState
import dev.sebastiano.marionette.app.session.UnavailableSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns one session for one Mac. It lives as long as the session screen's back-stack entry, so a
 * rotation or resize keeps the connection; leaving the screen closes it.
 */
class SessionViewModel(
    private val graph: AppGraph,
    val mac: SavedMac,
    private val display: DisplayRequest,
) : ViewModel() {
    private val _session = MutableStateFlow(open())
    val session: StateFlow<RemoteSession> = _session.asStateFlow()

    private fun open(): RemoteSession {
        val password = graph.takePassword(mac.id)
            ?: return EndedSession(SessionState.Ended("Sign in to connect.", canRetry = false, credentialsRejected = true))
        return graph.sessionFactory.open(
            ConnectionRequest(mac.host, mac.port, mac.username, password, display.widthPoints, display.heightPoints, display.scale),
        )
    }

    fun retry() {
        _session.value.close()
        _session.value = open()
    }

    override fun onCleared() {
        _session.value.close()
    }
}

/** The size to ask the Mac for, in points, from the window this screen has. */
data class DisplayRequest(val widthPoints: Int, val heightPoints: Int, val scale: Int)

/** A session that ended before it began. */
private class EndedSession(ended: SessionState.Ended) : RemoteSession by UnavailableSession() {
    override val state: StateFlow<SessionState> = MutableStateFlow(ended)
}
