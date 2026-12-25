// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.helper

import dev.sebastiano.geppetto.app.helper.HelperSetup.Step
import dev.sebastiano.geppetto.session.engine.FileTransferFailure
import dev.sebastiano.geppetto.session.engine.UploadFolder
import dev.sebastiano.geppetto.session.engine.UploadSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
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
import org.junit.Assume.assumeTrue
import org.junit.Test

private val BUILT = Instant.parse("2026-12-25T08:00:00Z")

/** In the order that `ditto` writes: Info.plist comes after the folders. */
private fun zippedApp(): ByteArray = ByteArrayOutputStream().also { out ->
    ZipOutputStream(out).use { zip ->
        for ((name, content) in listOf(
            "" to null, "Contents/" to null, "Contents/MacOS/" to null, "Contents/MacOS/GeppettoHelper" to "program",
            "Contents/Resources/" to null, "Contents/Resources/icon" to "icon", "Contents/Info.plist" to "plist",
        )) {
            zip.putNextEntry(ZipEntry("Geppetto Helper.app/$name").setLastModifiedTime(FileTime.from(BUILT)))
            content?.let { zip.write(it.encodeToByteArray()) }
        }
    }
}.toByteArray()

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

        var onLook: () -> Unit = {}
        override suspend fun lookNow(): String? {
            onLook()
            return null
        }
    }

    private val link = FakeLink()
    private var mayOffer = true
    private var mayAsk = true
    private val uploads = mutableListOf<UploadSource>()
    private var uploadError: Exception? = null
    private val apps = mutableListOf<UploadFolder>()
    private var appError: Exception? = null
    private var savedAs = "Geppetto Helper.app"
    private var codeRequests = 0
    private var requestError: Exception? = null
    private val canPair = HelperStatus.CanPair(ResolvedHelper("192.168.1.73", 4000, "Coso", "seb", "id"))

    private fun connected(version: String?, updatesItself: Boolean = true) = HelperStatus.Connected("Coso", true, version, updatesItself)

    private fun TestScope.setup(bundle: HelperBundle? = HelperBundle("0.2.0", ::zippedApp)) = HelperSetup(
        link, bundle, backgroundScope,
        mayOffer = { mayOffer },
        stopOffering = { mayOffer = false },
        mayAskToPair = { mayAsk },
        stopAskingToPair = { mayAsk = false },
        uploadApp = { app, _ ->
            appError?.let { throw it }
            apps += app
            savedAs
        },
        upload = { file, _ ->
            uploadError?.let { throw it }
            uploads += file
            file.name
        },
        requestCode = {
            codeRequests++
            requestError?.let { throw it }
        },
        io = EmptyCoroutineContext,
    ).also { it.start(); runCurrent() }

    @Test
    fun aMacWithoutTheHelperGetsTheOfferAndTheFileOnlyAfterAYes() = runTest {
        val setup = setup()
        assertNull("not before the helper had time to answer", setup.step.value)
        advanceTimeBy(9_000)
        assertEquals(Step.Offer, setup.step.value)
        assertTrue(apps.isEmpty())
        setup.install()
        runCurrent()
        assertEquals(Step.OpenOnMac("Geppetto Helper.app", inApplications = true), setup.step.value)
        assertEquals("Geppetto Helper.app", apps.single().name)
        assertTrue("no zip as well", uploads.isEmpty())
        link.status.value = canPair
        runCurrent()
        assertEquals(Step.Pair(canPair), setup.step.value)
        link.status.value = connected("0.2.0")
        runCurrent()
        assertNull(setup.step.value)
        assertFalse("a Mac with the helper is not offered it again", mayOffer)
    }

    @Test
    fun aCodeOnTheMacAsksForItOncePerCode() = runTest {
        mayAsk = false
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
    fun aHelperWithoutACodeAsksOnceToPair() = runTest {
        // It was found while the session signed in.
        link.status.value = canPair
        val setup = setup()
        assertEquals(Step.Pair(canPair), setup.step.value)
        val withCode = canPair.copy(showsCode = true)
        link.status.value = withCode
        runCurrent()
        assertEquals("the card follows the Mac", Step.Pair(withCode), setup.step.value)
        link.status.value = canPair
        runCurrent()
        setup.dismiss()
        link.status.value = HelperStatus.NotFound
        runCurrent()
        link.status.value = canPair
        advanceTimeBy(20_000)
        assertNull("after Not now it does not nag", setup.step.value)
    }

    @Test
    fun theMacIsAskedForACodeOnce() = runTest {
        val asks = canPair.copy(takesRequests = true)
        // Bonjour finds it first. Only the helper itself says that it takes requests.
        link.status.value = canPair
        val setup = setup()
        assertEquals("an older helper is not asked", 0, codeRequests)
        link.onLook = { link.status.value = asks.copy(showsCode = true) }
        link.status.value = asks
        runCurrent()
        assertEquals(1, codeRequests)
        assertEquals(HelperSetup.CodeRequest(running = true), setup.codeRequest.value)
        advanceTimeBy(1_000)
        assertEquals(Step.Pair(asks.copy(showsCode = true)), setup.step.value)
        assertEquals(HelperSetup.CodeRequest(), setup.codeRequest.value)
        // The code ran out, or someone closed it on the Mac.
        link.status.value = asks
        advanceTimeBy(20_000)
        assertEquals(1, codeRequests)
        setup.showCode()
        advanceTimeBy(1_000)
        assertEquals("the user asked", 2, codeRequests)
    }

    @Test
    fun aRequestThatShowsNoCodeSaysSo() = runTest {
        link.status.value = canPair.copy(takesRequests = true)
        val setup = setup()
        advanceTimeBy(20_000)
        assertEquals(HelperSetup.CodeRequest(problem = "The Mac did not show a code."), setup.codeRequest.value)
        requestError = IllegalStateException()
        setup.showCode()
        runCurrent()
        assertEquals(HelperSetup.CodeRequest(problem = "The Mac did not show a code."), setup.codeRequest.value)
        assertEquals(2, codeRequests)
    }

    @Test
    fun aMacThatLostItsPairingIsAskedAgain() = runTest {
        // It had the helper before, so there is nothing to install.
        mayOffer = false
        link.status.value = canPair.copy(takesRequests = true)
        val setup = setup()
        assertEquals(1, codeRequests)
        setup.neverOffer()
        assertFalse(mayAsk)
        assertNull(setup.step.value)
    }

    @Test
    fun aMacThatTheUserRuledOutIsNotAsked() = runTest {
        mayAsk = false
        link.status.value = canPair.copy(takesRequests = true)
        setup()
        advanceTimeBy(20_000)
        assertEquals(0, codeRequests)
    }

    @Test
    fun theCardGoesAwayWhenThePairedHelperCannotBeReached() = runTest {
        link.status.value = canPair.copy(showsCode = true)
        val setup = setup()
        link.status.value = HelperStatus.Failed("Could not connect to the helper on Coso.")
        runCurrent()
        assertNull(setup.step.value)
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
        assertEquals(zippedApp().size, link.received?.size)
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
        assertNull(setup.step.value)
    }

    @Test
    fun aNewerOrEqualHelperIsLeftAlone() = runTest {
        for (version in listOf("0.2.0", "0.2.1", "1.0.0")) {
            link.status.value = connected(version)
            assertNull(version, setup().step.value)
        }
    }

    @Test
    fun anAccountThatMayNotWriteToApplicationsGetsTheZip() = runTest {
        val setup = setup()
        appError = FileTransferFailure.Refused("/Applications", 5)
        setup.install()
        runCurrent()
        assertEquals(Step.OpenOnMac("Geppetto-Helper-0.2.0.zip", inApplications = false), setup.step.value)
        assertEquals(zippedApp().size.toLong(), uploads.single().size)
    }

    @Test
    fun aSessionThatEndsDoesNotTryTheZip() = runTest {
        val setup = setup()
        appError = FileTransferFailure.SessionEnded()
        setup.install()
        runCurrent()
        assertTrue(setup.step.value is Step.Failed)
        assertTrue(uploads.isEmpty())
    }

    @Test
    fun theAppIsUnpackedWithItsProgramMarked() {
        val app = HelperBundle("0.2.0", ::zippedApp).asApp()
        assertEquals("Geppetto Helper.app", app.name)
        assertEquals(BUILT, app.modified)
        val contents = app.folders.single()
        assertEquals(BUILT, contents.files.single().source.modified)
        assertEquals(listOf("Info.plist"), contents.files.map { it.source.name })
        assertEquals(listOf("MacOS", "Resources"), contents.folders.map { it.name })
        val program = contents.folders.first().files.single()
        assertTrue(program.executable)
        assertEquals("program", program.source.open().readBytes().decodeToString())
        assertFalse(contents.files.single().executable)
        assertFalse(contents.folders.last().files.single().executable)
    }

    /** On a Mac with a signed helper in mac-helper/build: what the phone sends is still the app that Apple checked. */
    @Test
    fun theRealAppKeepsItsSignature() {
        val zip = File("../mac-helper/build/Geppetto-Helper.zip")
        assumeTrue(zip.isFile && File("/usr/bin/codesign").canExecute())
        val dir = Files.createTempDirectory("helper-app").toFile()
        try {
            fun write(folder: UploadFolder, parent: File): File = File(parent, folder.name).also { made ->
                made.mkdir()
                for (file in folder.files) {
                    val out = File(made, file.source.name)
                    file.source.open().use { input -> out.outputStream().use(input::copyTo) }
                    out.setExecutable(file.executable)
                }
                folder.folders.forEach { write(it, made) }
            }
            val app = write(HelperBundle("0.0.0", zip::readBytes).asApp(), dir)
            val check = ProcessBuilder("/usr/bin/codesign", "--verify", "--deep", "--strict", app.path).redirectErrorStream(true).start()
            val said = check.inputStream.readBytes().decodeToString()
            assertEquals(said, 0, check.waitFor())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aFailedCopySaysWhy() = runTest {
        val setup = setup()
        appError = java.io.IOException("The Mac is full")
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
