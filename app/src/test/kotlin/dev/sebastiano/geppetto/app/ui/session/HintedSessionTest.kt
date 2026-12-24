// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.SessionState
import dev.sebastiano.geppetto.app.session.UnavailableSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HintedSessionTest {
    private val inner = MutableStateFlow<SessionState>(SessionState.Connecting)
    private val session = object : RemoteSession by UnavailableSession() {
        override val state = inner
    }

    @Test
    fun aMacThatNeverAnsweredGetsTheHint() = runTest(UnconfinedTestDispatcher()) {
        val hinted = HintedSession(session, "Turn on the VPN.", backgroundScope)
        assertEquals(SessionState.Connecting, hinted.state.value)
        inner.value = SessionState.Ended("No answer.", canRetry = true)
        assertEquals(SessionState.Ended("No answer. Turn on the VPN.", canRetry = true), hinted.state.value)
    }

    @Test
    fun aMacThatAnsweredDoesNot() = runTest(UnconfinedTestDispatcher()) {
        val hinted = HintedSession(session, "Turn on the VPN.", backgroundScope)
        inner.value = SessionState.SigningIn
        val wrong = SessionState.Ended("Wrong password.", canRetry = false, credentialsRejected = true)
        inner.value = wrong
        assertEquals(wrong, hinted.state.value)
    }
}
