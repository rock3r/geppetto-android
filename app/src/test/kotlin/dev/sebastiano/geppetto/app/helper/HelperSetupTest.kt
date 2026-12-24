// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.helper.HelperSetup.Step
import dev.sebastiano.geppetto.session.engine.UploadSource
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HelperSetupTest {
    private class FakeLink : HelperConnection {
        override val status = MutableStateFlow<HelperStatus>(HelperStatus.NotFound)
        var received: ByteArray? = null
        var retries = 0
        var onUpdate: () -> Unit = {}
        var onRetry: (Int) -> Unit = {}

        override suspend fun update(zip: ByteArray, progress: (Float) -> Unit) {
            onUpdate()
            received = zip
        }

        override fun retry() = onRetry(++retries)
    }

    private val link = FakeLink()
    private var mayOffer = true
    private val uploads = mutableListOf<UploadSource>()
    private var uploadError: Exception? = null
    private val canPair = HelperStatus.CanPair(ResolvedHelper("192.168.1.73", 4000, "Coso", "seb", "id"))

    private fun connected(version: String?, updatesItself: Boolean = true) = HelperStatus.Connected("Coso", true, version, updatesItself)

    private fun TestScope.setup(bundle: HelperBundle? = HelperBundle("0.2.0") { byteArrayOf(1, 2, 3) }) = HelperSetup(
        link, bundle, backgroundScope,
        mayOffer = { mayOffer },
        stopOffering = { mayOffer = false },
        upload = { file, _ ->
            uploadError?.let { throw it }
            uploads += file
            file.name
        },
        io = EmptyCoroutineContext,
    ).also { it.start(); runCurrent() }

    @Test
    fun aMacWithoutTheHelperGetsTheOfferAndTheFileOnlyAfterAYes() = runTest {
        val setup = setup()
        assertNull("not before the helper had time to answer", setup.step.value)
        advanceTimeBy(9_000)
        assertEquals(Step.Offer, setup.step.value)
        assertTrue(uploads.isEmpty())
        setup.install()
        runCurrent()
        assertEquals(Step.OpenOnMac("Geppetto-Helper-0.2.0.zip"), setup.step.value)
        assertEquals(3L, uploads.single().size)
        link.status.value = canPair
        runCurrent()
        assertEquals(Step.Pair(canPair), setup.step.value)
        link.status.value = connected("0.2.0")
        runCurrent()
        assertTrue(setup.step.value is Step.Done)
        assertFalse("a Mac with the helper is not offered it again", mayOffer)
    }

    @Test
    fun aCodeOnTheMacAsksForItOncePerCode() = runTest {
        mayOffer = false
        val setup = setup()
        link.status.value = canPair
        runCurrent()
        assertNull("a helper that shows no code does not interrupt", setup.step.value)
        val withCode = canPair.copy(showsCode = true)
        link.status.value = withCode
        runCurrent()
        assertEquals(Step.Pair(withCode), setup.step.value)
        setup.dismiss()
        link.status.value = withCode.copy(helper = withCode.helper.copy(port = 4001))
        runCurrent()
        assertNull("the same code, after Not now", setup.step.value)
        link.status.value = canPair
        runCurrent()
        link.status.value = withCode
        runCurrent()
        assertEquals("a new code", Step.Pair(withCode), setup.step.value)
    }

    @Test
    fun noOfferWhenRuledOutOrAlreadyThereOrNothingToInstall() = runTest {
        mayOffer = false
        val ruledOut = setup()
        advanceTimeBy(20_000)
        assertNull(ruledOut.step.value)

        mayOffer = true
        val nothing = setup(bundle = null)
        advanceTimeBy(20_000)
        assertNull(nothing.step.value)

        link.status.value = canPair
        val there = setup()
        advanceTimeBy(20_000)
        assertNull("another phone's helper does not nag", there.step.value)
    }

    @Test
    fun notNowAndNever() = runTest {
        val setup = setup()
        advanceTimeBy(9_000)
        setup.dismiss()
        assertNull(setup.step.value)
        assertTrue("the next session may offer it", mayOffer)
        setup.neverOffer()
        assertFalse(mayOffer)
    }

    @Test
    fun anOlderHelperIsUpdatedAfterAYesAndComesBack() = runTest {
        link.status.value = connected("0.1.9")
        val setup = setup()
        assertEquals(Step.OfferUpdate("0.1.9", "0.2.0"), setup.step.value)
        assertNull(link.received)
        // The old one still answers the first time; the new one does the second time.
        link.onUpdate = { link.status.value = HelperStatus.Failed("The helper disconnected.") }
        link.onRetry = { link.status.value = connected(if (it == 1) "0.1.9" else "0.2.0") }
        setup.update()
        advanceTimeBy(30_000)
        assertEquals(listOf<Byte>(1, 2, 3), link.received?.toList())
        assertEquals(2, link.retries)
        assertEquals(Step.Done("Geppetto Helper is now version 0.2.0."), setup.step.value)
        assertTrue(uploads.isEmpty())
    }

    @Test
    fun anUpdateThatIsRefusedOrDoesNotComeBackSaysSo() = runTest {
        link.status.value = connected("0.1.9")
        val setup = setup()
        link.onUpdate = { throw HelperException.Remote("update-refused", "the new helper is not signed by the same developer") }
        setup.update()
        runCurrent()
        assertEquals("The helper was not updated: the new helper is not signed by the same developer.", (setup.step.value as Step.Failed).message)
        assertEquals("the old helper keeps its connection", 0, link.retries)

        link.onUpdate = {}
        link.onRetry = { link.status.value = HelperStatus.NotFound }
        setup.update()
        advanceTimeBy(120_000)
        assertTrue((setup.step.value as Step.Failed).message.contains("does not answer"))
    }

    @Test
    fun aHelperThatCannotUpdateItselfIsReplacedByHand() = runTest {
        link.status.value = connected(version = null, updatesItself = false)
        val setup = setup()
        assertEquals(Step.OfferUpdate(null, "0.2.0"), setup.step.value)
        setup.update()
        runCurrent()
        assertTrue(setup.step.value is Step.OpenOnMac)
        assertNull(link.received)
        // The user replaces it: the old one goes, and the new one is found.
        link.onRetry = { link.status.value = connected("0.2.0") }
        link.status.value = HelperStatus.Failed("The helper disconnected.")
        advanceUntilIdle()
        advanceTimeBy(5_000)
        assertTrue(setup.step.value is Step.Done)
    }

    @Test
    fun aNewerOrEqualHelperIsLeftAlone() = runTest {
        for (version in listOf("0.2.0", "0.2.1", "1.0.0")) {
            link.status.value = connected(version)
            assertNull(version, setup().step.value)
        }
    }

    @Test
    fun aFailedCopySaysWhy() = runTest {
        val setup = setup()
        uploadError = java.io.IOException("The Mac is full")
        setup.install()
        runCurrent()
        assertEquals("The helper could not be copied: The Mac is full.", (setup.step.value as Step.Failed).message)
    }

    @Test
    fun versionsCompareAsNumbers() {
        assertTrue(isNewerVersion("0.1.10", "0.1.9"))
        assertTrue(isNewerVersion("0.1.0", null))
        assertFalse(isNewerVersion("0.1.0", "0.1.0"))
        assertFalse(isNewerVersion("0.1.0", "0.1.0.0"))
        assertFalse(isNewerVersion("0.9.0", "0.10.0"))
        assertFalse(isNewerVersion("junk", "0.1.0"))
    }
}
