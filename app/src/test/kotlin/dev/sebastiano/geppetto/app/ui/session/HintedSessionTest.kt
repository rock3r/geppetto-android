// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.session.RemoteSession
import dev.sebastiano.geppetto.app.session.SessionState
import dev.sebastiano.geppetto.app.session.UnavailableSession
import dev.sebastiano.geppetto.app.ui.UiText
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HintedSessionTest {
    private val vpn = UiText(R.string.ended_hint_vpn)
    private val noAnswer = UiText(R.string.ended_no_answer)
    private val inner = MutableStateFlow<SessionState>(SessionState.Connecting)
    private val session = object : RemoteSession by UnavailableSession() {
        override val state = inner
    }

    @Test
    fun aMacThatNeverAnsweredGetsTheHint() = runTest(UnconfinedTestDispatcher()) {
        val hinted = HintedSession(session, vpn, backgroundScope)
        assertEquals(SessionState.Connecting, hinted.state.value)
        inner.value = SessionState.Ended(noAnswer, canRetry = true)
        assertEquals(SessionState.Ended(noAnswer, canRetry = true, hint = vpn), hinted.state.value)
    }

    @Test
    fun aMacThatAnsweredDoesNot() = runTest(UnconfinedTestDispatcher()) {
        val hinted = HintedSession(session, vpn, backgroundScope)
        inner.value = SessionState.SigningIn
        val wrong = SessionState.Ended(UiText(R.string.ended_bad_credentials), canRetry = false, credentialsRejected = true)
        inner.value = wrong
        assertEquals(wrong, hinted.state.value)
    }
}
