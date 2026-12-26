// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.session.SessionState
import dev.sebastiano.geppetto.app.ui.UiText
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReconnectTest {
    private val noAnswer = SessionState.Ended(UiText(R.string.ended_no_answer), canRetry = true)
    private val back = SessionState.Streaming(100, 100)
    private val visible = MutableStateFlow(true)
    private val tries = mutableListOf<Long>()

    private suspend fun TestScope.getBack(network: suspend () -> Unit = { awaitCancellation() }, takes: Duration = Duration.ZERO, attempt: (Int) -> SessionState) =
        reconnect(visible, { tries += currentTime; delay(takes); attempt(tries.size) }, network, clock = testTimeSource)

    @Test
    fun triesAgainWithLongerPausesUntilTheSessionIsBack() = runTest {
        getBack { if (it == 6) back else noAnswer }
        assertEquals(listOf(0L, 1_000L, 3_000L, 7_000L, 15_000L, 23_000L), tries)
    }

    @Test
    fun anotherNetworkIsTriedAtOnce() = runTest {
        getBack(network = { delay(200) }) { if (it == 3) back else noAnswer }
        assertEquals(listOf(0L, 200L, 400L), tries)
    }

    @Test
    fun thePausesAreShortAgainOnAnotherNetwork() = runTest {
        getBack(network = { if (tries.size == 4) delay(500) else awaitCancellation() }) { if (it == 7) back else noAnswer }
        assertEquals(listOf(0L, 1_000L, 3_000L, 7_000L, 7_500L, 8_500L, 10_500L), tries)
    }

    @Test
    fun aMacThatRefusesIsTriedAgainSoon() = runTest {
        // No network for three tries, and then the Mac answers but refuses.
        reconnect(visible, { tries += currentTime; if (tries.size == 7) back else noAnswer }, { awaitCancellation() }, { tries.size > 3 }, testTimeSource)
        assertEquals(listOf(0L, 1_000L, 3_000L, 7_000L, 15_000L, 17_000L, 19_000L), tries)
    }

    @Test
    fun stopsAfterAWhile() = runTest {
        getBack(takes = 5.seconds) { noAnswer }
        assertTrue("$currentTime", currentTime in RECONNECT_FOR.inWholeMilliseconds..(RECONNECT_FOR + 15.seconds).inWholeMilliseconds)
    }

    @Test
    fun aWrongPasswordIsNotTriedAgain() = runTest {
        getBack { SessionState.Ended(UiText(R.string.ended_bad_credentials), canRetry = false, credentialsRejected = true) }
        assertEquals(1, tries.size)
    }

    @Test
    fun waitsForTheUserToComeBack() = runTest {
        visible.value = false
        val job = launch { this@runTest.getBack { back } }
        advanceTimeBy(1.minutes)
        assertTrue(tries.isEmpty())
        visible.value = true
        job.join()
        assertEquals(1, tries.size)
    }

    @Test
    fun doesNotWaitForTheUserForEver() = runTest {
        visible.value = false
        getBack { back }
        assertTrue(tries.isEmpty())
        assertEquals(RECONNECT_WAIT_FOR_USER.inWholeMilliseconds, currentTime)
    }

    @Test
    fun anAttemptThatWaitsIsGivenUpOnAnotherNetwork() = runTest {
        var finished = false
        val result = attemptOnThisNetwork({ true }, { delay(300) }) { delay(30_000); finished = true; back }
        assertTrue("$result", result is SessionState.Ended && result.canRetry)
        assertEquals(300L, currentTime)
        assertEquals(false, finished)
    }

    @Test
    fun aLoginGoesOnWhenTheNetworkChanges() = runTest {
        assertEquals(back, attemptOnThisNetwork({ false }, { delay(300) }) { delay(3_000); back })
        assertEquals(back, attemptOnThisNetwork({ true }, { awaitCancellation() }) { back })
    }

    @Test
    fun theScreenSaysThatItReconnects() {
        val lost = SessionState.Ended(UiText(R.string.ended_connection_lost), canRetry = true, connectionLost = true)
        for (state in listOf(lost, SessionState.Connecting, SessionState.SigningIn, SessionState.StartingVideo)) {
            assertEquals(StageScene(UiText(R.string.stage_reconnecting)), stageSceneFor(state, reconnecting = true))
        }
        assertEquals(StageScene(lost.reason, lost), stageSceneFor(lost))
        assertEquals(null, stageSceneFor(back, reconnecting = true))
    }
}
